package edu.home.device;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

public interface DeviceGateway {
    enum Result { SUCCEEDED, FAILED, TIMEOUT }
    Result send(ObjectNode device, String capability, JsonNode value);
}

@Component
class SimulatedDeviceGateway implements DeviceGateway {
    @Override
    public Result send(ObjectNode device, String capability, JsonNode value) {
        if (!device.path("online").asBoolean()) return Result.FAILED;
        return switch (device.path("fault").asText()) {
            case "超时" -> Result.TIMEOUT;
            case "失败" -> Result.FAILED;
            default -> Result.SUCCEEDED;
        };
    }
}
