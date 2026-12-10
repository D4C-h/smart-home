package edu.home.services;
import edu.home.data.Records;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.stereotype.Service;
import java.util.*;
@Service
class Strategy {
    final Records r; final Control control;
    Strategy(Records r,Control c){this.r=r;control=c;}
    ArrayNode preview(ObjectNode scene,ObjectNode env){
        var result=JsonNodeFactory.instance.arrayNode();
        var actions=((ArrayNode)scene.path("actions")).deepCopy();
        if(scene.path("allLightsAndAirConditionersOff").asBoolean()){
            var catalog=r.get("catalog");
            for(var device:r.list("dev:")){
                var capabilities=device.path("capabilities");
                if(!Control.allowed(capabilities.get("power"),BooleanNode.FALSE))continue;
                String type=device.path("type").asText(), icon=catalog.path(type).path("icon").asText();
                if(type.equals("light")||type.equals("airConditioner")
                    ||(icon.equals("light")&&capabilities.has("brightness"))
                    ||(icon.equals("cooling")&&capabilities.has("targetTemp")))
                    actions.addObject().put("deviceId",device.path("id").asText()).put("capability","power").put("value",false);
            }
        }
        for(var a:actions){
            var step=((ObjectNode)a).deepCopy();result.add(step);step.put("status","PENDING");
            String device=a.path("deviceId").asText();
            var d=r.get("dev:"+device);
            if(d.isEmpty()){skip(step,"设备已移除");continue;}
            if(scene.has("minIndoor")&&env.path("indoor").asDouble()<scene.get("minIndoor").asDouble()){skip(step,"未满足室温条件");continue;}
            if(!a.path("adaptive").asBoolean())continue;
            String season=env.path("season").asText();double inside=env.path("indoor").asDouble(),outside=env.path("outdoor").asDouble();
            if(Control.now()-env.path("time").asLong()>60000){skip(step,"环境读数超过60秒");continue;}
            if(!season.equals("夏")&&!season.equals("冬")){skip(step,"过渡季优先自然通风");continue;}
            boolean summer=season.equals("夏");
            double target=summer?27-(inside>=31?.5:0)+(outside>=34?.5:0)-(env.path("humidity").asDouble()>=70?.5:0):20+(inside<=15?.5:0)+(outside<=5?.5:0);
            boolean running=d.path("state").path("power").asBoolean();
            boolean power=summer?(running?inside>target:inside>=target+1):(running?inside<target:inside<=target-1);
            step.put("reason",season+"季，室内 "+inside+"°C，室外 "+outside+"°C，湿度 "+env.path("humidity").asInt()+"%，目标 "+target+"°C，启停温差 1°C");
            step.put("capability","targetTemp").put("value",target);
            result.add(step.deepCopy().put("capability","mode").put("value",summer?"制冷":"制热").put("delay",0));
            result.add(step.deepCopy().put("capability","power").put("value",power).put("delay",0));
        }
        return result;
    }
    void skip(ObjectNode step,String why){step.put("status","SKIPPED").put("reason",why);}
    void advance(ObjectNode run){
        boolean failed=false;
        for(var raw:run.path("steps")){
            var step=(ObjectNode)raw;
            if(step.path("status").asText().equals("PENDING")){
                if(!step.has("due"))step.put("due",Control.now()+1000L*step.path("delay").asInt());
                if(Control.now()<step.get("due").asLong()){r.put("run:"+run.path("id").asText(),run);return;}
                var input=r.object().put("capability",step.path("capability").asText()).put("requestId",UUID.randomUUID().toString());input.set("value",step.get("value"));
                try{var out=control.execute("scene",step.path("deviceId").asText(),input,false);
                    step.set("status",out.get("status"));if(out.has("reason"))step.set("reason",out.get("reason"));
                }catch(org.springframework.web.server.ResponseStatusException e){step.put("status","FAILED").put("reason",e.getReason());}
            }
            failed|=Set.of("FAILED","TIMEOUT").contains(step.path("status").asText());
        }
        run.put("status",failed?"PARTIAL":"COMPLETED");r.put("run:"+run.path("id").asText(),run);
    }

    void advanceEnvironment(){
        var env=r.get("env");if(!env.path("sampling").asBoolean()||Control.now()-env.path("time").asLong()<5000)return;
        env.put("time",Control.now());r.put("env",env);if(!env.path("auto").asBoolean())return;
        var catalog=r.get("catalog");
        for(var d:r.list("dev:")){
            if(Temperature.refrigerator(catalog.path(d.path("type").asText())))continue;
            if(d.path("manualUntil").asLong()>Control.now()||!d.path("online").asBoolean()||!d.path("fault").asText().equals("正常"))continue;
            String cap="power";JsonNode value;
            if(!env.path("occupied").asBoolean())value=BooleanNode.FALSE;
            else if(d.path("type").asText().equals("light")&&env.path("lux").asInt()<100)value=BooleanNode.TRUE;
            else if(d.path("type").asText().equals("airConditioner")&&env.path("humidity").asInt()>75){
                if(!d.path("state").path("power").asBoolean())value=BooleanNode.TRUE;
                else{cap="mode";value=TextNode.valueOf("除湿");}
            }else continue;
            if(!Control.allowed(d.path("capabilities").get(cap),value)||d.path("state").path(cap).equals(value))continue;
            var cmd=r.object().put("requestId",UUID.randomUUID().toString()).put("capability",cap);cmd.set("value",value);control.execute("auto",d.get("id").asText(),cmd,false);
        }
    }
}
