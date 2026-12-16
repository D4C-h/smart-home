package edu.home.core;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.geom.Line2D;
import java.util.*;

final class Doorways {
    static final double WIDTH = 30;
    private static final double ENTRANCE_WIDTH = 50;
    private static final double EPSILON = 1e-6;

    record Edge(boolean vertical, double fixed, double start, double end) {}
    record Opening(String roomA, String roomB, Edge edge, double center, double width) {}
    record WallSegment(Line2D.Double line, double halfThickness) {}

    static Edge sharedEdge(JsonNode a, JsonNode b) {
        double ax = a.path("x").asDouble(), ay = a.path("y").asDouble();
        double bx = b.path("x").asDouble(), by = b.path("y").asDouble();
        double rightA = ax + a.path("width").asDouble(), bottomA = ay + a.path("height").asDouble();
        double rightB = bx + b.path("width").asDouble(), bottomB = by + b.path("height").asDouble();
        if (same(rightA, bx) || same(rightB, ax)) {
            return new Edge(true, Math.max(ax, bx), Math.max(ay, by), Math.min(bottomA, bottomB));
        }
        if (same(bottomA, by) || same(bottomB, ay)) {
            return new Edge(false, Math.max(ay, by), Math.max(ax, bx), Math.min(rightA, rightB));
        }
        return null;
    }

    static boolean same(double a, double b) {
        return Math.abs(a - b) < EPSILON;
    }

    static boolean shareWall(JsonNode a, JsonNode b) {
        Edge edge = sharedEdge(a, b);
        return edge != null && edge.end - edge.start > EPSILON;
    }

    static boolean touchesWall(JsonNode room, JsonNode wall) {
        double x = room.path("x").asDouble(), y = room.path("y").asDouble();
        double right = x + room.path("width").asDouble(), bottom = y + room.path("height").asDouble();
        double x1 = wall.path("x1").asDouble(), x2 = wall.path("x2").asDouble();
        double y1 = wall.path("y1").asDouble(), y2 = wall.path("y2").asDouble();
        if (same(x1,x2) && (same(x,x1) || same(right,x1)))
            return Math.min(bottom,Math.max(y1,y2))-Math.max(y,Math.min(y1,y2)) > EPSILON;
        return same(y1,y2) && (same(y,y1) || same(bottom,y1))
            && Math.min(right,Math.max(x1,x2))-Math.max(x,Math.min(x1,x2)) > EPSILON;
    }

    static Opening opening(JsonNode door, Map<String, JsonNode> rooms) {
        String roomA = door.path("roomA").asText(), roomB = door.path("roomB").asText();
        if (roomA.equals(roomB) || !rooms.containsKey(roomA) || !rooms.containsKey(roomB)) return null;
        Edge edge = sharedEdge(rooms.get(roomA), rooms.get(roomB));
        if (edge == null || !door.path("x").isNumber() || !door.path("y").isNumber()) return null;
        double x = door.path("x").asDouble(), y = door.path("y").asDouble();
        double center = edge.vertical ? y : x;
        double fixed = edge.vertical ? x : y;
        double width=door.has("width")?Layout.number(door,"width",WIDTH,45):WIDTH;
        if (!same(edge.fixed, fixed) || center - width/2 < edge.start - EPSILON
            || center + width/2 > edge.end + EPSILON || !Double.isFinite(center)) return null;
        return new Opening(roomA, roomB, edge, center,width);
    }

    static Opening entrance(JsonNode value, Map<String, JsonNode> rooms) {
        return exteriorOpening(value,rooms,ENTRANCE_WIDTH);
    }

    static Opening window(JsonNode value, Map<String, JsonNode> rooms) {
        return exteriorOpening(value,rooms,Layout.number(value,"width",20,180));
    }

    static boolean overlaps(Opening a,Opening b) {
        return a.edge.vertical==b.edge.vertical && same(a.edge.fixed,b.edge.fixed)
            && Math.abs(a.center-b.center)<(a.width+b.width)/2-EPSILON;
    }

    private static Opening exteriorOpening(JsonNode value,Map<String,JsonNode> rooms,double width) {
        String roomId = value.path("roomId").asText();
        JsonNode room = rooms.get(roomId);
        if (room == null || !value.path("offset").isNumber()) return null;
        double x = room.path("x").asDouble(), y = room.path("y").asDouble();
        double right = x+room.path("width").asDouble(), bottom=y+room.path("height").asDouble();
        Edge edge = switch (value.path("side").asText()) {
            case "north" -> new Edge(false,y,x,right);
            case "south" -> new Edge(false,bottom,x,right);
            case "west" -> new Edge(true,x,y,bottom);
            case "east" -> new Edge(true,right,y,bottom);
            default -> null;
        };
        if (edge == null) return null;
        double center = edge.start+value.path("offset").asDouble();
        double start=center-width/2, end=center+width/2;
        if (!Double.isFinite(center) || start<edge.start-EPSILON || end>edge.end+EPSILON) return null;
        for (var entry : rooms.entrySet()) {
            if (entry.getKey().equals(roomId)) continue;
            Edge shared = sharedEdge(room,entry.getValue());
            if (shared!=null && shared.vertical==edge.vertical && same(shared.fixed,edge.fixed)
                && Math.min(end,shared.end)-Math.max(start,shared.start)>EPSILON) return null;
        }
        return new Opening(roomId,null,edge,center,width);
    }

    static List<WallSegment> wallSegments(JsonNode walls, List<Opening> openings) {
        List<WallSegment> result = new ArrayList<>();
        for (var wall : walls) {
            double x1 = wall.path("x1").asDouble(), y1 = wall.path("y1").asDouble();
            double x2 = wall.path("x2").asDouble(), y2 = wall.path("y2").asDouble();
            double half = wall.path("thickness").asDouble(4) / 2;
            boolean vertical = same(x1, x2);
            if (!vertical && !same(y1, y2)) {
                result.add(new WallSegment(new Line2D.Double(x1, y1, x2, y2),half));
                continue;
            }
            double fixed = vertical ? x1 : y1;
            double first = vertical ? y1 : x1, second = vertical ? y2 : x2;
            double start = Math.min(first, second), end = Math.max(first, second);
            var cuts = openings.stream().filter(o -> o.edge.vertical == vertical && same(o.edge.fixed, fixed))
                .sorted(Comparator.comparingDouble(Opening::center)).toList();
            for (Opening cut : cuts) {
                double left = cut.center - cut.width/2, right = cut.center + cut.width/2;
                if (right <= start || left >= end) continue;
                if (left > start) result.add(new WallSegment(segment(vertical, fixed, start, left),half));
                start = Math.max(start, right);
            }
            if (start < end) result.add(new WallSegment(segment(vertical, fixed, start, end),half));
        }
        return result;
    }

    private static Line2D.Double segment(boolean vertical, double fixed, double start, double end) {
        return vertical ? new Line2D.Double(fixed, start, fixed, end) : new Line2D.Double(start, fixed, end, fixed);
    }
}
