package edu.home.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.*;

public final class Robot {
    public static final String TYPE = "cleaningRobot";
    private static final int STEP = 10, RADIUS = 4;
    private static final int MAX_GRID_CELLS = 15_000;
    public record Cell(double x, double y) {}
    public record Route(List<Cell> points, Set<String> reachedRooms) {}

    private record Obstacle(double x, double y, double cosine, double sine, Rectangle2D footprint) {
        boolean blocks(Cell a, Cell b) {
            double ax = a.x - x, ay = a.y - y, bx = b.x - x, by = b.y - y;
            return footprint.intersectsLine(
                ax * cosine + ay * sine, -ax * sine + ay * cosine,
                bx * cosine + by * sine, -bx * sine + by * cosine);
        }
    }

    // Retrace the visited path without loops. Keep the fractional last segment
    // so that reversing direction never snaps the robot to a grid point.
    public static void prepareReturn(ObjectNode job) {
        var route=job.withArray("route");
        int index=job.path("index").asInt();
        double fraction=job.path("cursor").asDouble(index)-index;
        // Keep the cleaned prefix before replacing the route with the shorter return path.
        var trail=job.putArray("cleanedTrail");
        for(int i=0;i<=index;i++)trail.add(route.get(i));
        if(fraction>0 && index+1<route.size()){
            var tip=trail.addObject();
            for(String axis:List.of("x","y")){
                double a=route.get(index).path(axis).asDouble();
                tip.put(axis,a+fraction*(route.get(index+1).path(axis).asDouble()-a));
            }
        }
        Map<JsonNode,Integer> lastVisit=new HashMap<>();
        for(int i=0;i<=index;i++)lastVisit.put(route.get(i),i);
        var path=route.arrayNode();
        for(int i=0;i<=index;i=lastVisit.get(route.get(i))+1)path.add(route.get(i));
        int end=path.size()-1;
        if(fraction>0 && index+1<route.size())path.add(route.get(index+1));
        job.set("route",path);
        job.put("index",end).put("cursor",end+fraction);
    }

    public static List<JsonNode> items(JsonNode plan) {
        List<JsonNode> result=new ArrayList<>();
        for(var item:plan.path("furniture"))if(isRobot(item))result.add(item);
        return result;
    }

    public static JsonNode item(JsonNode plan,String id) {
        var points=items(plan);
        if(id.isEmpty()){
            Validation.require(points.size()<=1,"请先选中要操作的扫地机器人");
            return points.isEmpty()?null:points.get(0);
        }
        return points.stream().filter(point->id.equals(point.path("id").asText())).findFirst().orElse(null);
    }

    public static boolean sameOrigin(JsonNode a,JsonNode b) {
        return a.path("roomId").equals(b.path("roomId"))&&a.path("x").asDouble()==b.path("x").asDouble()
            &&a.path("y").asDouble()==b.path("y").asDouble();
    }

    static boolean isRobot(JsonNode item) { return TYPE.equals(item.path("type").asText()); }

    public static Route route(ObjectNode plan, boolean allRooms, ObjectNode catalog, JsonNode point, Set<String> targets) {
        Validation.require(point!=null,"请先在户型中放置并保存扫地机器人");
        String startRoom=point.path("roomId").asText();
        Map<String, JsonNode> rooms = new LinkedHashMap<>();
        for (var room : plan.path("rooms")) rooms.put(room.path("id").asText(), room);
        Validation.require(rooms.containsKey(startRoom), "请选择房间");
        Validation.require(rooms.keySet().containsAll(targets),"清扫房间不存在");
        if(targets.size()==1&&targets.contains(startRoom))allRooms=false;
        double cellBudget = 0;
        for (var entry : rooms.entrySet()) if (allRooms || entry.getKey().equals(startRoom)) {
            var room = entry.getValue();
            cellBudget += Math.ceil(room.path("width").asDouble()/STEP)*Math.ceil(room.path("height").asDouble()/STEP);
        }
        Validation.require(cellBudget<=MAX_GRID_CELLS,"目标区域超出模拟清扫范围，请改为单房间清扫或缩小该房间");

        List<Doorways.Opening> doors = new ArrayList<>();
        for (var door : plan.path("doors")) {
            var opening = Doorways.opening(door, rooms);
            if (opening != null) doors.add(opening);
        }
        var openings = new ArrayList<>(doors);
        var entrance = Doorways.entrance(plan.path("entrance"),rooms);
        if (entrance!=null) openings.add(entrance);
        var walls = Doorways.wallSegments(plan.path("walls"), openings);
        Map<String, List<Obstacle>> obstacles = new HashMap<>();
        for (var item : plan.path("furniture")) {
            if (isRobot(item)) continue;
            var type = catalog.path(item.path("type").asText());
            if (!RobotGeometry.obstacle(item.path("type").asText(),type)) continue;
            String roomId = item.path("roomId").asText();
            var room = rooms.get(roomId);
            double x = room.path("x").asDouble() + item.path("x").asDouble();
            double y = room.path("y").asDouble() + item.path("y").asDouble();
            double halfW = type.path("width").asDouble() / 2 + RADIUS;
            double halfH = type.path("height").asDouble() / 2 + RADIUS;
            double angle = Math.toRadians(item.path("angle").asDouble());
            obstacles.computeIfAbsent(roomId, key -> new ArrayList<>()).add(new Obstacle(
                x, y, Math.cos(angle), Math.sin(angle), new Rectangle2D.Double(-halfW, -halfH, 2 * halfW, 2 * halfH)));
        }

        Map<Cell, List<Cell>> graph = new LinkedHashMap<>();
        Map<Cell, String> owner = new HashMap<>();
        Map<String, List<Cell>> grids = new HashMap<>();
        for (var entry : rooms.entrySet()) {
            String id = entry.getKey();
            if (!allRooms && !id.equals(startRoom)) continue;
            var room = entry.getValue();
            var blockers = obstacles.getOrDefault(id, List.of());
            double right = room.path("x").asDouble() + room.path("width").asDouble() - RADIUS;
            double bottom = room.path("y").asDouble() + room.path("height").asDouble() - RADIUS;
            List<Cell> cells = new ArrayList<>();
            grids.put(id, cells);
            for (double y = firstGridCoordinate(room.path("y").asDouble()); y <= bottom; y += STEP) {
                for (double x = firstGridCoordinate(room.path("x").asDouble()); x <= right; x += STEP) {
                    var cell = new Cell(x, y);
                    if (!clear(cell, cell, blockers, walls)) continue;
                    cells.add(cell);
                    owner.put(cell, id);
                    graph.put(cell, new ArrayList<>());
                    for (var neighbor : List.of(new Cell(x - STEP, y), new Cell(x, y - STEP))) {
                        if (id.equals(owner.get(neighbor)) && clear(cell, neighbor, blockers, walls)) link(graph, cell, neighbor);
                    }
                }
            }
        }

        if (allRooms) for (var door : doors) {
            var edge = door.edge();
            var a = rooms.get(door.roomA());
            boolean firstOnLowSide = (edge.vertical() ? a.path("x").asDouble() : a.path("y").asDouble()) < edge.fixed();
            double offset = (firstOnLowSide ? -1 : 1) * (RADIUS + 2);
            Cell first = gate(door, offset), second = gate(door, -offset);
            var firstBlockers = obstacles.getOrDefault(door.roomA(), List.of());
            var secondBlockers = obstacles.getOrDefault(door.roomB(), List.of());
            if (!inside(first, a) || !inside(second, rooms.get(door.roomB()))
                || !clear(first, second, firstBlockers, walls) || !clear(first, second, secondBlockers, walls)) continue;
            var firstLinks = nearby(first, grids.get(door.roomA()), firstBlockers, walls);
            var secondLinks = nearby(second, grids.get(door.roomB()), secondBlockers, walls);
            if (firstLinks.isEmpty() || secondLinks.isEmpty()) continue;
            attach(graph, owner, first, door.roomA(), firstLinks);
            attach(graph, owner, second, door.roomB(), secondLinks);
            link(graph, first, second);
        }

        var starts = grids.get(startRoom);
        Validation.require(!starts.isEmpty(), "起始房间没有可清扫区域");
        var room=rooms.get(startRoom);
        double x=Layout.number(point,"x",0,room.path("width").asDouble());
        double y=Layout.number(point,"y",0,room.path("height").asDouble());
        var first=new Cell(room.path("x").asDouble()+x,room.path("y").asDouble()+y);
        var blockers=obstacles.getOrDefault(startRoom,List.of());
        Validation.require(inside(first,room)&&clear(first,first,blockers,walls),"请把扫地机器人移到房间内的空地，远离墙壁和家具");
        if (!graph.containsKey(first)) {
            var links=nearby(first,starts,blockers,walls);
            Validation.require(!links.isEmpty(),"扫地机器人的位置与周围地面不连通，请移到更开阔的位置");
            attach(graph,owner,first,startRoom,links);
        }
        // Retain shortest transit paths to target cells, then cover only those branches.
        if(!targets.isEmpty()){
            Map<Cell,Cell> parent=new HashMap<>();
            Deque<Cell> queue=new ArrayDeque<>();
            queue.add(first);
            parent.put(first,first);
            while(!queue.isEmpty()){
                var cell=queue.remove();
                for(var next:graph.get(cell))if(parent.putIfAbsent(next,cell)==null)queue.add(next);
            }
            Set<Cell> needed=new HashSet<>();
            for(var cell:parent.keySet())if(targets.contains(owner.get(cell))){
                for(var cursor=cell;needed.add(cursor);cursor=parent.get(cursor)){}
            }
            for(var entry:graph.entrySet())
                entry.getValue().removeIf(next->!needed.contains(next)||!entry.getKey().equals(parent.get(next)));
        }
        List<Cell> path = new ArrayList<>();
        Set<Cell> visited = new HashSet<>();
        Set<String> reached = new LinkedHashSet<>();
        Deque<Cell> stack = new ArrayDeque<>();
        stack.push(first);
        visited.add(first);
        reached.add(startRoom);
        path.add(first);
        while (!stack.isEmpty()) {
            var here = stack.peek();
            var next = graph.get(here).stream().filter(cell -> !visited.contains(cell)).findFirst().orElse(null);
            if (next == null) {
                stack.pop();
                if (!stack.isEmpty()) path.add(stack.peek());
                continue;
            }
            stack.push(next);
            path.add(next);
            reached.add(owner.get(next));
            visited.add(next);
        }
        return new Route(path, reached);
    }

    private static double firstGridCoordinate(double edge) {
        return Math.ceil((edge + RADIUS) / STEP) * STEP;
    }

    private static boolean inside(Cell cell, JsonNode room) {
        double x = room.path("x").asDouble(), y = room.path("y").asDouble();
        return cell.x >= x + RADIUS && cell.y >= y + RADIUS
            && cell.x <= x + room.path("width").asDouble() - RADIUS
            && cell.y <= y + room.path("height").asDouble() - RADIUS;
    }

    private static Cell gate(Doorways.Opening door, double offset) {
        double normal = door.edge().fixed() + offset;
        return door.edge().vertical() ? new Cell(normal, door.center()) : new Cell(door.center(), normal);
    }

    private static List<Cell> nearby(Cell gate, List<Cell> grid, List<Obstacle> blockers, List<Doorways.WallSegment> walls) {
        return grid.stream().filter(cell -> Math.hypot(cell.x - gate.x, cell.y - gate.y) <= 2 * STEP
            && clear(gate, cell, blockers, walls)).toList();
    }

    private static void attach(Map<Cell, List<Cell>> graph, Map<Cell, String> owner, Cell gate, String room, List<Cell> links) {
        graph.computeIfAbsent(gate, key -> new ArrayList<>());
        owner.put(gate, room);
        for (var cell : links) if (!gate.equals(cell)) link(graph, gate, cell);
    }

    private static void link(Map<Cell, List<Cell>> graph, Cell a, Cell b) {
        graph.get(a).add(b);
        graph.get(b).add(a);
    }

    private static boolean clear(Cell a, Cell b, List<Obstacle> blockers, List<Doorways.WallSegment> walls) {
        for (var obstacle : blockers) if (obstacle.blocks(a, b)) return false;
        for (var segment : walls) {
            var wall=segment.line();
            double clearance=RADIUS+segment.halfThickness();
            if (wall.intersectsLine(a.x, a.y, b.x, b.y)
                || wall.ptSegDist(a.x, a.y) < clearance || wall.ptSegDist(b.x, b.y) < clearance
                || Line2D.ptSegDist(a.x, a.y, b.x, b.y, wall.x1, wall.y1) < clearance
                || Line2D.ptSegDist(a.x, a.y, b.x, b.y, wall.x2, wall.y2) < clearance) return false;
        }
        return true;
    }
}
