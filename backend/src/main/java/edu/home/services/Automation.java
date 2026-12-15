package edu.home.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import edu.home.core.Layout;
import edu.home.data.Records;
import org.springframework.stereotype.Service;
import java.util.*;
import static edu.home.core.Validation.require;

@Service
class Automation {
    private final Records records;
    private final Control control;
    Automation(Records records,Control control){
        this.records=records;
        this.control=control;
    }

    static ObjectNode defaults(){
        return JsonNodeFactory.instance.objectNode()
            .put("lighting",true).put("lightOn",100).put("lightOff",200)
            .put("cooling",true).put("coolOn",28).put("coolOff",26)
            .put("heating",true).put("heatOn",18).put("heatOff",20)
            .put("drying",true).put("dryOn",75).put("dryOff",60)
            .put("vacancy",true).put("delay",0);
    }

    static ObjectNode validate(JsonNode input){
        var rules=defaults();
        rules.fieldNames().forEachRemaining(key->{
            var value=input.path(key);
            if(rules.get(key).isBoolean())require(value.isBoolean(),"请设置各项自动化开关");
            else {
                double n=switch(key){
                    case "lightOn","lightOff" -> Layout.number(input,key,0,200000);
                    case "dryOn","dryOff" -> Layout.number(input,key,0,100);
                    case "heatOn","coolOn" -> Layout.number(input,key,-40,60);
                    case "delay" -> Layout.number(input,key,0,3600);
                    default -> Layout.number(input,key,16,30);
                };
                require(n==Math.rint(n)||((key.startsWith("cool")||key.startsWith("heat"))&&n*10==Math.rint(n*10)),
                    "温度最多一位小数，其余阈值请填写整数");
            }
        });
        double heat= input.get("heatOff").asDouble(),cool=input.get("coolOff").asDouble();
        require(input.get("lightOn").asDouble()<input.get("lightOff").asDouble(),"开灯照度需低于关灯照度");
        require(input.get("dryOff").asDouble()<input.get("dryOn").asDouble(),"停止除湿的湿度需低于启动湿度");
        require(input.get("heatOn").asDouble()<heat && heat<cool && cool<input.get("coolOn").asDouble(),
            "温度需依次升高：启动制热、停止制热、停止制冷、启动制冷");
        rules.fieldNames().forEachRemaining(key->rules.set(key,input.get(key)));
        return rules;
    }

    static boolean supports(JsonNode template){
        var caps=template.path("capabilities");
        String icon=template.path("icon").asText();
        return Control.allowed(caps.get("power"),BooleanNode.TRUE)
            &&Control.allowed(caps.get("power"),BooleanNode.FALSE)
            &&(icon.equals("light")||(icon.equals("cooling")&&caps.has("mode")&&caps.has("targetTemp")));
    }

    record Decision(String reason,ObjectNode commands,JsonNode prior) {}
    private Decision hold(String reason){return new Decision(reason,records.object(),null);}
    private Decision power(boolean on,String reason){
        return new Decision(reason,records.object().put("power",on),null);
    }

    void advance(long now){
        var env=records.get("env");
        var modes=records.get("activeScene").path("devices");
        var catalog=records.get("catalog");
        for(var device:records.list("dev:")){
            String mode=modes.path(device.path("id").asText()).asText();
            if(mode.equals("fixed")||(!env.path("auto").asBoolean()&&!mode.equals("smart")))continue;
            var template=catalog.path(device.path("type").asText());
            if(Temperature.refrigerator(template))continue;
            apply(device,decide(device,env,template,now),now);
        }
    }

    Decision decide(ObjectNode device,JsonNode env,JsonNode template,long now){
        var room=env.path("rooms").path(device.path("roomId").asText());
        if(!env.path("sampling").asBoolean())return hold("持续采样已暂停，恢复后按房间规则运行");
        if(room.isMissingNode())return hold("房间不存在");
        if(!device.path("online").asBoolean()||!device.path("fault").asText().equals("正常"))return hold("设备离线或故障");
        if(device.path("manualUntil").asLong()>now)return hold("手动接管结束后自动调节");
        var rules=room.path("automation");
        var state=device.path("state");
        boolean on=state.path("power").asBoolean();
        if(!room.path("occupied").asBoolean()){
            if(!rules.path("vacancy").asBoolean())return hold("房间无人，未启用无人节能");
            if(now-room.path("vacantSince").asLong()<1000L*rules.path("delay").asInt())return hold("等待无人节能延时结束");
            return on?power(false,"无人节能，关闭电源"):hold("房间无人，设备已关闭");
        }
        String icon=template.path("icon").asText();
        if(icon.equals("light")){
            if(!rules.path("lighting").asBoolean())return hold("该房间未启用智能照明");
            int lux=room.path("naturalLux").asInt();
            if(!on&&lux<rules.path("lightOn").asInt())return power(true,"自然光 "+lux+" lx，开灯");
            if(on&&lux>=rules.path("lightOff").asInt())return power(false,"自然光 "+lux+" lx，关灯");
            return hold("自然光 "+lux+" lx，保持当前灯光");
        }
        if(!icon.equals("cooling"))return hold("没有适用的调节规则");
        String mode=state.path("mode").asText();
        double humidity=room.path("humidity").asDouble(),temp=room.path("indoor").asDouble();
        boolean dry=rules.path("drying").asBoolean();
        var previous=device.get("autoDry");
        if(dry && (humidity>rules.path("dryOn").asDouble() ||
            (previous!=null && humidity>rules.path("dryOff").asDouble()))){
            if(previous!=null)return hold("继续除湿");
            return new Decision("湿度偏高，开始除湿",records.object().put("mode","除湿").put("power",true),state);
        }
        boolean cooling=rules.path("cooling").asBoolean(), heating=rules.path("heating").asBoolean();
        double cool=rules.path("coolOff").asDouble(),heat=rules.path("heatOff").asDouble();
        boolean wasOn=previous==null?on:previous.path("power").asBoolean();
        String before=previous==null?mode:previous.path("mode").asText();
        boolean wasCooling=wasOn && before.equals("制冷"),wasHeating=wasOn && before.equals("制热");
        if(cooling && (temp>rules.path("coolOn").asDouble() || (wasCooling&&temp>cool)))
            return regulate(device,"制冷",cool);
        if(heating && (temp<rules.path("heatOn").asDouble() || (wasHeating&&temp<heat)))
            return regulate(device,"制热",heat);
        if((cooling&&wasCooling)||(heating&&wasHeating))return power(false,"室温达标，关闭空调");
        if(previous!=null){
            if(wasOn&&!before.equals("除湿"))
                return new Decision("退出除湿，恢复原模式",records.object().put("mode",before).put("power",true),null);
            return power(false,"退出除湿，关闭空调");
        }
        if(dry&&on&&mode.equals("除湿")&&humidity<=rules.path("dryOff").asDouble())
            return power(false,"湿度达标，关闭空调");
        return hold("室温 "+temp+"℃，湿度 "+humidity+"%，保持当前状态");
    }

    private Decision regulate(ObjectNode device,String mode,double target){
        var state=device.path("state");
        if(state.path("power").asBoolean() && state.path("mode").asText().equals(mode)
            && state.path("targetTemp").asDouble()==target && !device.has("autoDry"))return hold("继续"+mode+"，目标 "+target+"℃");
        return new Decision("自动"+mode+"，目标 "+target+"℃",
            records.object().put("targetTemp",target).put("mode",mode).put("power",true),null);
    }

    boolean apply(ObjectNode device,Decision decision,long now){
        if(decision.commands().isEmpty())return true;
        var entries=decision.commands().fields();
        while(entries.hasNext()){
            var e=entries.next();
            if(!Control.allowed(device.path("capabilities").get(e.getKey()),e.getValue()))return false;
        }
        entries=decision.commands().fields();
        while(entries.hasNext()){
            var e=entries.next();
            if(!set(device,e.getKey(),e.getValue()))return false;
        }
        note(device,decision.reason(),now,decision.prior());
        return true;
    }

    private boolean set(ObjectNode device,String cap,JsonNode value){
        var old=device.path("state").path(cap);
        if(old.equals(value)||(old.isNumber()&&value.isNumber()&&old.asDouble()==value.asDouble()))return true;
        if(!Control.allowed(device.path("capabilities").get(cap),value))return false;
        var cmd=records.object().put("requestId",UUID.randomUUID().toString()).put("capability",cap);
        cmd.set("value",value);
        return control.execute("auto",device.get("id").asText(),cmd,false).path("status").asText().equals("SUCCEEDED");
    }

    private void note(ObjectNode device,String reason,long now,JsonNode prior){
        String key="dev:"+device.get("id").asText();
        var latest=records.get(key);
        latest.putObject("automationNote").put("reason",reason).put("time",now);
        if(prior==null)latest.remove("autoDry");else latest.set("autoDry",prior);
        records.put(key,latest);
    }
}
