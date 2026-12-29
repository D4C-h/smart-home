package edu.home.services;
import edu.home.data.Records;
import edu.home.device.DeviceGateway;
import static edu.home.core.Validation.require;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
@Service
class Control {
    final Records r;
    final DeviceGateway gateway;
    private final Temperature temperature;
    Control(Records r,DeviceGateway gateway,Temperature temperature){this.r=r;this.gateway=gateway;this.temperature=temperature;}
    static long now(){return System.currentTimeMillis();}
    static boolean allowed(JsonNode range,JsonNode value){
        if(range==null||!range.isArray()||range.isEmpty()||value==null)return false;
        if(range.get(0).isNumber())return range.size()==2&&value.isNumber()&&value.asDouble()>=range.get(0).asDouble()&&value.asDouble()<=range.get(1).asDouble();
        for(var option:range)if(option.equals(value))return true;
        return false;
    }
    static boolean restoreLight(ObjectNode d){
        if(!"light".equals(d.path("type").asText())||d.path("state").path("brightness").asDouble(-1)!=0
            ||!allowed(d.path("capabilities").get("brightness"),IntNode.valueOf(80)))return false;
        ((ObjectNode)d.get("state")).put("brightness",80);
        return true;
    }
    void sync(ObjectNode layout){
        Set<String> ids=new HashSet<>();
        for(var item:layout.path("furniture")){
            String type=item.path("type").asText(), id=item.path("id").asText();
            var template=r.get("catalog").path(type);
            if(template.path("capabilities").isEmpty())continue;
            ids.add(id);
            var d=r.get("dev:"+id);
            if(d.isEmpty()||!type.equals(d.path("type").asText())){
                if(!d.isEmpty())temperature.clearHistory(id);
                d.put("id",id).put("online",true).put("fault","正常").put("statusVersion",1).put("updatedAt",now());
                d.remove(List.of("temperature","temperatureSampledAt","freezerActual","doorOpenedAt"));
                var values=d.putObject("state");
                template.path("capabilities").fields().forEachRemaining(e->values.set(e.getKey(),e.getValue().get(0)));
                if("light".equals(type)&&allowed(template.path("capabilities").get("brightness"),IntNode.valueOf(80)))values.put("brightness",80);
                if(Temperature.refrigerator(template)){
                    if(allowed(template.path("capabilities").get("freezerTemp"),IntNode.valueOf(-18)))values.put("freezerTemp",-18);
                    if(allowed(template.path("capabilities").get("targetTemp"),IntNode.valueOf(4)))values.put("targetTemp",4);
                    if(allowed(template.path("capabilities").get("power"),BooleanNode.TRUE))values.put("power",true);
                }
            }
            if(!item.path("roomId").equals(d.path("roomId"))||!type.equals(d.path("type").asText()))
                d.remove(List.of("autoDry","automationNote"));
            d.put("type",type).put("name",item.path("name").asText(template.path("name").asText())).put("roomId",item.path("roomId").asText());
            d.set("capabilities",template.path("capabilities"));r.put("dev:"+id,d);
        }
        for(var d:r.list("dev:")){
            String id=d.path("id").asText();
            if(ids.contains(id))continue;
            r.remove("dev:"+id);
            temperature.clearHistory(id);
        }
    }
    ObjectNode execute(String user,String device,ObjectNode input,boolean manual){
        String request=input.path("requestId").asText();
        require(request.matches("[a-zA-Z0-9_-]{1,80}"),"请求编号无效");
        String key="cmd:"+user+":"+request;
        var existing=r.get(key);
        if(!existing.isEmpty()){
            if(!existing.path("deviceId").asText().equals(device)||!existing.path("input").equals(input))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"请求编号已用于其他操作");
            return existing;
        }
        var d=r.get("dev:"+device);
        String cap=input.path("capability").asText();
        require(!d.isEmpty()&&allowed(d.path("capabilities").get(cap),input.get("value")),"设备或参数无效");
        String status=gateway.send(d,cap,input.get("value")).name();
        var out=r.object().put("requestId",request).put("commandId",UUID.randomUUID().toString()).put("deviceId",device).put("status",status).put("time",now());
        out.set("input",input);
        if(status.equals("SUCCEEDED")){
            if("doorOpen".equals(cap)&&!input.get("value").equals(d.path("state").get(cap))){
                if(input.get("value").asBoolean())d.put("doorOpenedAt",now());
                else d.remove("doorOpenedAt");
            }
            if("opening".equals(cap) && d.path("state").path(cap).asDouble()!=input.path("value").asDouble())
                d.put("movingUntil",now()+5000);
            ((ObjectNode)d.get("state")).set(cap,input.get("value"));
            if("power".equals(cap)&&input.path("value").asBoolean())restoreLight(d);
            d.put("statusVersion",d.path("statusVersion").asLong()+1).put("updatedAt",now());
            if(manual)d.put("manualUntil",now()+300000);
            if(!user.equals("auto"))d.remove(List.of("autoDry","automationNote"));
            r.put("dev:"+device,d);
            var snapshot=d.deepCopy();snapshot.put("time",now());r.put("log:"+device+":"+now()+":"+request,snapshot);
            out.set("snapshot",d);
        }else out.put("reason",status.equals("TIMEOUT")?"回执超时，保留末次确认状态":"设备离线或模拟器拒绝执行");
        r.put(key,out);return out;
    }
}
