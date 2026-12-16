package edu.home.core;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import static edu.home.core.Validation.require;
public class Layout {
    private static final double COORDINATE_LIMIT = 100_000;
    public static double number(JsonNode obj,String field,double min,double max){
        JsonNode v=obj.get(field);
        require(v!=null&&v.isNumber()&&Double.isFinite(v.asDouble())&&v.asDouble()>=min&&v.asDouble()<=max,"数值越界："+field);
        return v.asDouble();
    }
    public static void validateRobotCount(ObjectNode plan){
        require(Robot.items(plan).size()<=1,"每个户型只能放置一台扫地机器人，请保留一台后再保存");
    }
    public static void validate(ObjectNode plan,ObjectNode catalog){
        require(plan.path("rooms").isArray()&&plan.path("furniture").isArray(),"图纸缺少房间或家具清单");
        validateRobotCount(plan);
        Map<String,JsonNode> rooms=new HashMap<>();Set<String> ids=new HashSet<>();
        for(var room:plan.path("rooms")){
            String id=id(room,ids);require(!room.path("name").asText().isBlank(),"房间名称不能为空");
            double w=number(room,"width",1,2*COORDINATE_LIMIT),h=number(room,"height",1,2*COORDINATE_LIMIT);
            double x=number(room,"x",-COORDINATE_LIMIT,COORDINATE_LIMIT-w);
            double y=number(room,"y",-COORDINATE_LIMIT,COORDINATE_LIMIT-h);
            for(var other:rooms.values()){
                double a=other.get("x").asDouble(),b=other.get("y").asDouble();
                require(x+w<=a+1e-6||x+1e-6>=a+other.get("width").asDouble()
                    ||y+h<=b+1e-6||y+1e-6>=b+other.get("height").asDouble(),"房间重叠");
            }
            rooms.put(id,room);
        }
        for(var item:plan.path("furniture"))validateItem(item,catalog,rooms,ids);
        require(!plan.has("walls")||plan.path("walls").isArray(),"墙体清单无效");
        for(var wall:plan.path("walls")){
            for(String k:List.of("x1","x2","y1","y2"))number(wall,k,-COORDINATE_LIMIT,COORDINATE_LIMIT);
            if(wall.has("thickness"))number(wall,"thickness",1,20);
        }
        require(!plan.has("doors")||plan.path("doors").isArray(),"门清单无效");
        List<Doorways.Opening> openings=new ArrayList<>();
        for(var door:plan.path("doors")){
            id(door,ids);
            var opening=Doorways.opening(door,rooms);
            require(opening!=null,"门必须放在两个相邻房间的共用墙上");
            for(var other:openings)require(opening.edge().vertical()!=other.edge().vertical()
                ||!Doorways.same(opening.edge().fixed(),other.edge().fixed())
                ||Math.abs(opening.center()-other.center())>=(opening.width()+other.width())/2,"门口不能重叠");
            openings.add(opening);
        }
        if(plan.has("entrance")){
            var entrance=Doorways.entrance(plan.path("entrance"),rooms);
            require(entrance!=null,"入户门必须完整位于一个房间的外墙上");
            openings.add(entrance);
        }
        require(!plan.has("windows")||plan.path("windows").isArray(),"窗户清单无效");
        for(var window:plan.path("windows")){
            id(window,ids);
            var opening=Doorways.window(window,rooms);
            require(opening!=null,"窗户必须完整位于房间外墙上");
            for(var other:openings)require(!Doorways.overlaps(opening,other),"门窗不能重叠");
            openings.add(opening);
        }
    }
    public static void validateNewRooms(ObjectNode previous,ObjectNode plan){
        Set<String> known=new HashSet<>();
        for(var room:previous.path("rooms"))known.add(room.path("id").asText());
        List<JsonNode> anchored=new ArrayList<>(), pending=new ArrayList<>();
        for(var room:plan.path("rooms")){
            if(known.contains(room.path("id").asText()))anchored.add(room);
            else pending.add(room);
        }
        if(known.isEmpty()&&!pending.isEmpty())anchored.add(pending.remove(0));
        while(!pending.isEmpty()){
            int before=pending.size();
            for(var it=pending.iterator();it.hasNext();){
                var room=it.next();
                boolean touches=anchored.stream().anyMatch(other->Doorways.shareWall(room,other));
                if(!touches)for(var wall:previous.path("walls")){
                    if(Doorways.touchesWall(room,wall)){touches=true;break;}
                }
                if(touches){anchored.add(room);it.remove();}
            }
            require(pending.size()<before,"新房间至少有一条边需要贴合已有墙体");
        }
    }
    public static void validateRoomAdjustments(ObjectNode previous, ObjectNode plan) {
        Map<String, JsonNode> original = roomMap(previous.path("rooms"));
        Map<String, JsonNode> updated = roomMap(plan.path("rooms"));
        var changed = updated.entrySet().stream()
            .filter(entry -> original.containsKey(entry.getKey()) && !sameRoomGeometry(original.get(entry.getKey()),entry.getValue()))
            .map(Map.Entry::getValue).toList();
        if (changed.isEmpty() || updated.size() < 2) return;

        Map<String, Integer> groups = roomGroups(updated);
        Map<String, Integer> originalGroups = roomGroups(original);
        Map<Integer, Integer> survivingGroups = new HashMap<>();
        for (String id : updated.keySet()) {
            if (!original.containsKey(id)) continue;
            int current = groups.get(id);
            Integer existing = survivingGroups.putIfAbsent(originalGroups.get(id),current);
            require(existing == null || existing == current,"调整会分隔原本相连的房间，共用墙必须有一段重合");
        }
        for (var room : changed) {
            boolean attached = updated.values().stream().anyMatch(other -> other != room && Doorways.shareWall(room,other));
            if (!attached) for (var wall : plan.path("walls")) {
                if (Doorways.touchesWall(room,wall)) { attached = true; break; }
            }
            require(attached,"房间必须贴合已有墙体，共用墙必须有一段重合");
        }
    }
    private static Map<String, JsonNode> roomMap(JsonNode rooms) {
        Map<String, JsonNode> result = new LinkedHashMap<>();
        for (var room : rooms) result.put(room.path("id").asText(),room);
        return result;
    }
    private static boolean sameRoomGeometry(JsonNode a, JsonNode b) {
        for (String field : List.of("x","y","width","height"))
            if (!Doorways.same(a.path(field).asDouble(),b.path(field).asDouble())) return false;
        return true;
    }
    private static Map<String, Integer> roomGroups(Map<String, JsonNode> rooms) {
        Map<String, Integer> groups = new HashMap<>();
        for (String start : rooms.keySet()) {
            if (groups.containsKey(start)) continue;
            int group = groups.size();
            Deque<String> pending = new ArrayDeque<>();
            groups.put(start,group);
            pending.add(start);
            while (!pending.isEmpty()) {
                var room = rooms.get(pending.removeFirst());
                for (var next : rooms.entrySet()) {
                    String id = next.getKey();
                    if (groups.containsKey(id) || !Doorways.shareWall(room,next.getValue())) continue;
                    groups.put(id,group);
                    pending.addLast(id);
                }
            }
        }
        return groups;
    }
    public static void validateItem(JsonNode item,ObjectNode catalog,Map<String,JsonNode> rooms,Set<String> ids){
            id(item,ids);var room=rooms.get(item.path("roomId").asText());
            var type=catalog.get(item.path("type").asText());
            require(room!=null&&type!=null,"物品引用未知房间或类型");
            number(item,"x",0,room.path("width").asDouble());number(item,"y",0,room.path("height").asDouble());
            if(item.has("angle"))number(item,"angle",-360,360);
    }
    static String id(JsonNode obj,Set<String> ids){
        String id=obj.path("id").asText();require(id.matches("[a-zA-Z0-9_-]{1,64}")&&ids.add(id),"标识无效或重复");return id;
    }
}
