package edu.home.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.geom.Line2D;
import java.util.*;
import static edu.home.core.Validation.require;

public final class CurtainBindings {
    private static final String CURTAIN = "curtain";
    private final Map<String, Window> windows = new LinkedHashMap<>();
    private final Map<String, String> bindings = new HashMap<>();
    private final Set<String> occupied = new HashSet<>();

    private record Window(String roomId, Line2D.Double span) {}

    public Set<String> windowIds() { return Collections.unmodifiableSet(windows.keySet()); }

    public CurtainBindings(ObjectNode plan) {
        Map<String, JsonNode> rooms = new LinkedHashMap<>();
        for (var room : plan.path("rooms")) rooms.put(room.path("id").asText(), room);
        if (plan.has("windows")) {
            for (var window : plan.path("windows")) {
                var opening = Doorways.window(window, rooms);
                if (opening != null) windows.put(window.path("id").asText(), asWindow(opening));
            }
        } else {
            addExampleWindows(plan, rooms);
        }
        for (var item : plan.path("furniture")) {
            if (!CURTAIN.equals(item.path("type").asText())) continue;
            String id = item.path("windowId").asText();
            if (inRoom(windows.get(id), item)) remember(item, id);
        }
        for (var item : plan.path("furniture")) {
            if (!CURTAIN.equals(item.path("type").asText()) || item.has("windowId")) continue;
            var room = rooms.get(item.path("roomId").asText());
            if (room == null) continue;
            double x = room.path("x").asDouble() + item.path("x").asDouble();
            double y = room.path("y").asDouble() + item.path("y").asDouble();
            windows.entrySet().stream()
                .filter(entry -> inRoom(entry.getValue(), item) && !occupied.contains(entry.getKey()))
                .min(Comparator.comparingDouble(entry -> entry.getValue().span().ptSegDist(x, y)))
                .ifPresent(entry -> remember(item, entry.getKey()));
        }
    }

    public String windowId(JsonNode item) {
        return bindings.get(item.path("id").asText());
    }

    public void addImportedItem(ObjectNode item) {
        var binding = item.path("windowId");
        boolean curtain = CURTAIN.equals(item.path("type").asText());
        if (binding.isMissingNode() || binding.isNull()) {
            if (curtain) item.putNull("windowId");
            else item.remove("windowId");
            return;
        }
        require(curtain && binding.isTextual(), "只有窗帘可以绑定窗户，窗户标识必须是文本");
        String id = binding.asText();
        var window = windows.get(id);
        require(window != null, "窗帘绑定的窗户不存在：" + id);
        require(inRoom(window, item), "窗帘和绑定的窗户必须在同一房间");
        require(!occupied.contains(id), "该窗户已绑定其他窗帘：" + id);
        remember(item, id);
    }

    private void remember(JsonNode item, String id) {
        bindings.put(item.path("id").asText(), id);
        occupied.add(id);
    }

    private static boolean inRoom(Window window, JsonNode item) {
        return window != null && window.roomId().equals(item.path("roomId").asText());
    }

    private static Window asWindow(Doorways.Opening opening) {
        var edge = opening.edge();
        double start = opening.center() - opening.width() / 2, end = opening.center() + opening.width() / 2;
        var span = edge.vertical() ? new Line2D.Double(edge.fixed(), start, edge.fixed(), end)
            : new Line2D.Double(start, edge.fixed(), end, edge.fixed());
        return new Window(opening.roomA(), span);
    }

    // Older layouts omit window records and display example windows on the exposed north walls.
    private void addExampleWindows(ObjectNode plan, Map<String, JsonNode> rooms) {
        var entrance = Doorways.entrance(plan.path("entrance"), rooms);
        var json = JsonNodeFactory.instance;
        for (String roomId : List.of("living", "bedroom", "study")) {
            var room = rooms.get(roomId);
            if (room == null) continue;
            double x = room.path("x").asDouble(), y = room.path("y").asDouble();
            double width = room.path("width").asDouble(), span = Math.max(20, Math.min(70, width * .4));
            List<Doorways.Opening> cuts = new ArrayList<>();
            if (entrance != null) cuts.add(entrance);
            for (var other : rooms.values()) {
                if (other == room) continue;
                var edge = Doorways.sharedEdge(room, other);
                if (edge != null && !edge.vertical() && Doorways.same(edge.fixed(), y) && edge.end() > edge.start()) {
                    cuts.add(new Doorways.Opening(roomId, null, edge, (edge.start()+edge.end())/2, edge.end()-edge.start()));
                }
            }
            var wall = json.arrayNode().add(json.objectNode().put("x1", x).put("x2", x+width).put("y1", y).put("y2", y));
            for (var segment : Doorways.wallSegments(wall, cuts)) {
                var line = segment.line();
                if (line.x2 - line.x1 < span + 12) continue;
                double center = (line.x1 + line.x2) / 2;
                windows.put("sample-window-" + roomId,
                    new Window(roomId, new Line2D.Double(center-span/2, y, center+span/2, y)));
                break;
            }
        }
    }
}
