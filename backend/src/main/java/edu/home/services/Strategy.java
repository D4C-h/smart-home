package edu.home.services;
import edu.home.data.Records;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.stereotype.Service;
import java.util.*;
@Service
class Strategy {
    final Records r; final Control control;
    final Automation automation;
    Strategy(Records r,Control c,Automation automation){this.r=r;control=c;this.automation=automation;}
    ArrayNode preview(ObjectNode scene,ObjectNode global){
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
            var env=global.path("rooms").path(d.path("roomId").asText());
            if(scene.has("minIndoor")&&env.path("indoor").asDouble()<scene.get("minIndoor").asDouble()){skip(step,"未满足室温条件");continue;}
            if(a.path("smart").asBoolean()){
                describe(step,d,global,false);
                if(step.path("status").asText().equals("FAILED"))step.put("status","PENDING");
                continue;
            }
            if(!a.path("adaptive").asBoolean())continue;
            String season=global.path("season").asText();double inside=env.path("indoor").asDouble(),outside=global.path("outdoor").asDouble();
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
    private void describe(ObjectNode step,ObjectNode device,ObjectNode env,boolean execute){
        long time=Control.now();
        var template=r.get("catalog").path(device.path("type").asText());
        if(!Automation.supports(template)){
            skip(step,"设备不支持智能调节");
            return;
        }
        var decision=automation.decide(device,env,template,time);
        step.put("reason",decision.reason());
        if(!device.path("online").asBoolean()||!device.path("fault").asText().equals("正常")){
            step.put("status","FAILED");
            return;
        }
        if(!execute)return;
        if(automation.apply(device,decision,time))step.put("status","SUCCEEDED");
        else step.put("status","FAILED").put("reason","设备不支持当前参数或未确认命令");
    }

    void release(){
        var active=r.get("activeScene");
        if(active.isEmpty())return;
        var old=r.get("run:"+active.path("runId").asText());
        if(old.path("status").asText().equals("RUNNING")){
            for(var step:old.path("steps"))if(step.path("status").asText().equals("PENDING"))
                skip((ObjectNode)step,"场景已退出，取消延时动作");
            old.put("status","PARTIAL");
            r.put("run:"+old.path("id").asText(),old);
        }
        r.remove("activeScene");
    }

    void start(ObjectNode run,ObjectNode scene){
        boolean pending=false;
        for(var step:run.path("steps"))if(step.path("status").asText().equals("PENDING"))pending=true;
        if(pending){
            release();
            var active=r.object().put("runId",run.path("id").asText()).put("name",scene.path("name").asText())
                .put("sceneId",run.path("sceneId").asText());
            active.putObject("devices");
            r.put("activeScene",active);
        }
        advance(run);
    }

    void advance(ObjectNode run){
        boolean failed=false;
        var active=r.get("activeScene");
        boolean current=active.path("runId").equals(run.path("id"));
        for(var raw:run.path("steps")){
            var step=(ObjectNode)raw;
            if(step.path("status").asText().equals("PENDING")){
                if(!current){skip(step,"场景已退出");failed=true;continue;}
                String id=step.path("deviceId").asText();
                if(!step.has("due"))step.put("due",Control.now()+1000L*step.path("delay").asInt());
                if(Control.now()<step.get("due").asLong()){
                    r.put("activeScene",active);
                    r.put("run:"+run.path("id").asText(),run);
                    return;
                }
                var device=r.get("dev:"+id);
                if(device.isEmpty()){skip(step,"设备已移除");failed=true;continue;}
                boolean smart=step.path("smart").asBoolean();
                if(!smart && device.path("manualUntil").asLong()-300000>run.path("startedAt").asLong()){
                    skip(step,"执行期间用户已手动操作");failed=true;continue;
                }
                if(smart)describe(step,device,r.get("env"),true);
                else{
                    var input=r.object().put("capability",step.path("capability").asText()).put("requestId",UUID.randomUUID().toString());
                    input.set("value",step.get("value"));
                    try{var out=control.execute("scene",id,input,false);
                        step.set("status",out.get("status"));if(out.has("reason"))step.set("reason",out.get("reason"));
                    }catch(org.springframework.web.server.ResponseStatusException e){step.put("status","FAILED").put("reason",e.getReason());}
                }
                if(step.path("status").asText().equals("SUCCEEDED"))
                    active.withObject("/devices").put(id,smart?"smart":"fixed");
            }
            failed|=Set.of("FAILED","TIMEOUT").contains(step.path("status").asText());
        }
        if(current)r.put("activeScene",active);
        run.put("status",failed?"PARTIAL":"COMPLETED");r.put("run:"+run.path("id").asText(),run);
    }
}
