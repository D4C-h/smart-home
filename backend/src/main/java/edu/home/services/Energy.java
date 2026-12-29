package edu.home.services;

import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.home.data.Records;
import java.time.Instant;
import java.util.Map;

/** Estimated only. Never bill downtime or extrapolate across a restart. */
final class Energy {
    private static final Map<String,Integer> POWER=Map.of("light",12,"airConditioner",1000,
        "refrigerator",90,"smartTV",110,"smartFan",45,"airPurifier",50,"humidifier",30,"smartSocket",100,
        "curtain",30,"cleaningRobot",35);

    static double rating(ObjectNode settings,String id,String type){
        return settings.path(id).asDouble(POWER.getOrDefault(type,10));
    }
    private long previous;

    void sample(Records r,long now){
        long elapsed=now-previous;
        if(elapsed>=0 && elapsed<5000)return;
        long ms=previous==0||elapsed<0?0:Math.min(6000,elapsed);
        previous=now;
        var day=Instant.ofEpochMilli(now).atZone(Timers.ZONE).toLocalDate();
        var report=r.get("energy");
        if(!day.toString().equals(report.path("date").asText())){
            if(report.has("date")){
                var past=report.withArray("history");
                past.addObject().put("date",report.path("date").asText()).put("wh",report.path("wh").asDouble());
                if(past.size()>7)past.remove(0);
            }
            report.put("date",day.toString()).put("wh",0);
            report.putObject("devices");
            ms=Math.min(ms,now-day.atStartOfDay(Timers.ZONE).toInstant().toEpochMilli());
        }
        var rows=(ObjectNode)report.get("devices");
        for(var row:rows)((ObjectNode)row).put("watts",0);
        var settings=r.get("ratedWatts");
        double total=0;
        for(var d:r.list("dev:")){
            double power=rating(settings,d.path("id").asText(),d.path("type").asText());
            var state=d.path("state");
            boolean running=state.has("power")?state.path("power").asBoolean():
                state.has("opening")?d.path("movingUntil").asLong()>now:d.path("online").asBoolean();
            double watts=running?power:0;
            add(rows,d.path("id").asText(),d.path("name").asText(),watts,ms);
            total+=watts;
        }
        for(var job:r.list("robot:")){
            double watts=switch(job.path("status").asText()){case "清扫中","归位中"->rating(settings,job.path("furnitureId").asText(),"cleaningRobot");default->0;};
            add(rows,job.path("furnitureId").asText(),"扫地机器人",watts,ms);
            total+=watts;
        }
        report.put("watts",Math.round(total*10)/10.0).put("wh",report.path("wh").asDouble()+total*ms/3600000.0);
        r.put("energy",report);
    }

    private void add(ObjectNode rows,String id,String name,double watts,long ms){
        var row=rows.has(id)?(ObjectNode)rows.get(id):rows.putObject(id);
        row.put("name",name).put("watts",watts).put("wh",row.path("wh").asDouble()+watts*ms/3600000.0);
    }
}
