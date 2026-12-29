package edu.home.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.home.core.Layout;
import edu.home.data.Records;
import edu.home.data.RoomSampleMapper;
import edu.home.models.RoomSample;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;
import static edu.home.core.Validation.require;

@Service
class RoomEnvironment {
    private final Records records;
    private final RoomSampleMapper samples;
    private long nextCleanup;
    RoomEnvironment(Records records,RoomSampleMapper samples){
        this.records=records;
        this.samples=samples;
    }

    // Room identity survives renames, moves and changes to furniture.
    void sync(ObjectNode layout){
        var env=records.get("env");
        syncSeason(env);
        var previous=env.path("openWindows");
        var open=env.putArray("openWindows");
        var ids=new edu.home.core.CurtainBindings(layout).windowIds();
        for(var id:previous)if(ids.contains(id.asText()))open.add(id.asText());
        var old=env.path("rooms");
        var rooms=env.putObject("rooms");
        for(var room:layout.path("rooms")){
            String id=room.path("id").asText();
            if(old.has(id))rooms.set(id,old.get(id));
            else rooms.putObject(id).put("indoor",env.path("indoor").asDouble())
                .put("humidity",env.path("humidity").asDouble()).put("daylight",env.path("lux").asInt())
                .put("occupied",env.path("occupied").asBoolean()).put("time",env.path("time").asLong());
            ObjectNode state=(ObjectNode)rooms.get(id);
            if(!state.has("automation"))state.set("automation",Automation.defaults());
            if(!state.path("occupied").asBoolean()&&!state.has("vacantSince"))state.put("vacantSince",Control.now());
        }
        old.fieldNames().forEachRemaining(id->{if(!rooms.has(id))samples.remove(id);});
        updateLight(env);
        records.put("env",env);
    }

    static String season(int month){
        return List.of("冬","春","夏","秋","冬").get(month/3);
    }

    private boolean syncSeason(ObjectNode env){
        String value=season(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).getMonthValue());
        if(value.equals(env.path("season").asText()))return false;
        env.put("season",value);
        return true;
    }

    void weather(ObjectNode report){
        var env=records.get("env");
        syncSeason(env);
        boolean wasRaining=env.path("weather").path("raining").asBoolean();
        env.set("weather",report);
        env.put("outdoor",report.path("temp").asDouble());
        env.remove("weatherError");
        if(!wasRaining && report.path("raining").asBoolean()){
            int count=env.path("openWindows").size();
            if(count>0){
                env.putObject("rainClosure").put("count",count).put("time",Control.now());
                env.putArray("openWindows");
            }
        }
        records.put("env",env);
    }

    void window(String id,boolean open){
        var env=records.get("env");
        var ids=new edu.home.core.CurtainBindings(records.get("layout")).windowIds();
        require(id==null || ids.contains(id),"窗户不存在");
        var previous=env.path("openWindows");
        var next=env.putArray("openWindows");
        if(id==null){
            if(open)ids.forEach(next::add);
        }else{
            for(var item:previous)if(!item.asText().equals(id))next.add(item);
            if(open)next.add(id);
        }
        records.put("env",env);
    }

    ObjectNode configure(ObjectNode input){
        var env=records.get("env");
        syncSeason(env);
        if(input.has("outdoor")&&!env.has("weather"))env.put("outdoor",Layout.number(input,"outdoor",-60,70));
        for(String key:List.of("auto","sampling","occupied"))
            if(input.has(key))require(input.get(key).isBoolean(),"环境开关无效");
        for(String key:List.of("auto","sampling"))if(input.has(key))env.set(key,input.get(key));
        boolean single=input.has("roomId");
        String id=input.path("roomId").asText();
        require(!single||env.path("rooms").has(id),"房间不存在，请重新选择");
        if(input.has("automation")){
            require(single&&input.get("automation").isObject(),"请选择房间并提供自动化配置");
            var rules=Automation.validate(input.get("automation"));
            ((ObjectNode)env.path("rooms").get(id)).set("automation",rules);
        }
        var changes=records.object();
        if(input.has("indoor"))changes.put("indoor",Layout.number(input,"indoor",-40,60));
        if(input.has("humidity"))changes.put("humidity",Layout.number(input,"humidity",0,100));
        if(input.has("occupied"))changes.set("occupied",input.get("occupied"));
        if(input.has("lux"))changes.put("daylight",(int)Layout.number(input,"lux",0,200000));
        if(changes.isEmpty()){
            records.put("env",env);
            return env;
        }
        long time=Control.now();
        // Legacy unscoped writes set every room and the defaults for new rooms.
        if(!single){
            for(String key:List.of("indoor","humidity","occupied","lux"))if(input.has(key))env.set(key,input.get(key));
        }
        env.path("rooms").fields().forEachRemaining(e->{
            if(!single||id.equals(e.getKey())){
                var room=(ObjectNode)e.getValue();
                if(changes.has("occupied")){
                    if(changes.get("occupied").asBoolean())room.remove("vacantSince");
                    else if(room.path("occupied").asBoolean())room.put("vacantSince",time);
                }
                room.setAll(changes);
                room.put("time",time);
            }
        });
        updateLight(env);
        env.put("time",time);
        records.put("env",env);
        return env;
    }

    private Map<String,List<ObjectNode>> byRoom(){
        return records.list("dev:").stream().collect(Collectors.groupingBy(d->d.path("roomId").asText()));
    }

    private void updateLight(ObjectNode env){
        var groups=byRoom();
        var catalog=records.get("catalog");
        env.path("rooms").fields().forEachRemaining(e->simulate((ObjectNode)e.getValue(),
            groups.getOrDefault(e.getKey(),List.of()),catalog,env.path("outdoor").asDouble(),false));
    }

    private static double approach(double from,double to,double rate){
        double next=Math.round((from+(to-from)*rate)*100)/100.0;
        return next==from?Math.round(to*100)/100.0:next;
    }

    private void simulate(ObjectNode room,List<ObjectNode> devices,JsonNode catalog,double outdoor,boolean advance){
        double indoor=room.path("indoor").asDouble(), humidity=room.path("humidity").asDouble();
        double targets=0,opening=0,artificial=0,moisture=0,airflow=0;
        int conditioners=0,curtains=0;
        boolean drying=false;
        for(var d:devices){
            if(!d.path("online").asBoolean())continue;
            var state=d.path("state");
            String icon=catalog.path(d.path("type").asText()).path("icon").asText();
            if(icon.equals("curtain")&&state.has("opening")){
                opening+=state.get("opening").asDouble()/100;
                curtains++;
            }
            if(!state.path("power").asBoolean())continue;
            if(icon.equals("light"))artificial+=120+3*state.path("brightness").asDouble();
            if(icon.equals("humidifier"))moisture=Math.max(moisture,state.path("targetHumidity").asDouble());
            if(!icon.equals("cooling")||!state.has("targetTemp"))continue;
            String mode=state.path("mode").asText();
            double target=state.get("targetTemp").asDouble();
            drying|=mode.equals("除湿");
            if(mode.equals("制冷")||mode.equals("除湿"))target=Math.min(indoor,target);
            else if(mode.equals("制热"))target=Math.max(indoor,target);
            else continue;
            airflow+=switch(state.path("fan").asText()){case "低"->.09;case "高"->.2;default->.14;};
            targets+=target;
            conditioners++;
        }
        double transmission=curtains==0?1:0.1+0.9*opening/curtains;
        int daylight=(int)Math.round(room.path("daylight").asDouble()*transmission);
        room.put("naturalLux",daylight).put("lux",Math.round(daylight+artificial));
        if(!advance)return;
        double next=conditioners>0?approach(indoor,targets/conditioners,airflow/conditioners):approach(indoor,outdoor,.025);
        room.put("indoor",Math.max(-40,Math.min(60,next)));
        double floor=Math.min(50,room.path("automation").path("dryOff").asDouble(60));
        if(!drying&&moisture>humidity)room.put("humidity",approach(humidity,moisture,.12));
        if(drying&&humidity>floor)room.put("humidity",approach(humidity,floor,.12));
    }

    boolean tick(long time){
        var env=records.get("env");
        if(syncSeason(env))records.put("env",env);
        if(!env.path("sampling").asBoolean()||time-env.path("time").asLong()<5000)return false;
        var groups=byRoom();
        var catalog=records.get("catalog");
        env.path("rooms").fields().forEachRemaining(e->{
            var room=(ObjectNode)e.getValue();
            simulate(room,groups.getOrDefault(e.getKey(),List.of()),catalog,env.path("outdoor").asDouble(),true);
            room.put("time",time);
            samples.insert(e.getKey(),new RoomSample(time,room.get("indoor").asDouble(),room.get("humidity").asDouble(),
                room.get("lux").asInt(),room.get("occupied").asBoolean()));
        });
        env.put("time",time);
        records.put("env",env);
        if(time>=nextCleanup){
            samples.expire(time-86_400_000);
            nextCleanup=time+60_000;
        }
        return true;
    }

    List<RoomSample> history(String id,int minutes){
        require(minutes>=1&&minutes<=1440,"时间范围为 1 分钟至 24 小时");
        require(records.get("env").path("rooms").has(id),"房间不存在");
        var all=samples.history(id,Control.now()-60_000L*minutes);
        if(all.size()<=240)return all;
        var result=new ArrayList<RoomSample>(240);
        for(int i=0;i<240;i++)result.add(all.get(i*(all.size()-1)/239));
        return result;
    }
}
