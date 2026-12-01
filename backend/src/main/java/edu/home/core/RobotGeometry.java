package edu.home.core;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

public final class RobotGeometry {
    public static boolean matches(JsonNode previous, JsonNode next, JsonNode catalog) {
        return fields(previous.path("rooms"), "id", "x", "y", "width", "height")
                .equals(fields(next.path("rooms"), "id", "x", "y", "width", "height"))
            && fields(previous.path("walls"), "x1", "y1", "x2", "y2", "thickness")
                .equals(fields(next.path("walls"), "x1", "y1", "x2", "y2", "thickness"))
            && fields(previous.path("doors"), "roomA", "roomB", "x", "y")
                .equals(fields(next.path("doors"), "roomA", "roomB", "x", "y"))
            && previous.path("entrance").equals(next.path("entrance"))
            && furniture(previous, catalog).equals(furniture(next, catalog));
    }

    private static Set<List<Object>> furniture(JsonNode plan, JsonNode catalog) {
        Set<List<Object>> result = new HashSet<>();
        for (var item : plan.path("furniture")) {
            if(Robot.isRobot(item))continue;
            String type = item.path("type").asText();
            if (!catalog.path(type).path("category").asText().equals("家具")) continue;
            result.add(List.of(type, item.path("roomId").asText(), item.path("x").asDouble(),
                item.path("y").asDouble(), item.path("angle").asDouble()));
        }
        return result;
    }

    private static Set<List<Object>> fields(JsonNode rows, String... names) {
        Set<List<Object>> result = new HashSet<>();
        for (var row : rows) {
            List<Object> values = new ArrayList<>(names.length);
            for (String name : names) {
                var value = row.path(name);
                values.add(name.equals("thickness") ? value.asDouble(4) : value.isNumber() ? value.asDouble() : value.asText());
            }
            result.add(values);
        }
        return result;
    }
}
