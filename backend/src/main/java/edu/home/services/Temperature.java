package edu.home.services;
import edu.home.data.Records;
import edu.home.data.TemperatureSampleMapper;
import edu.home.models.TemperatureSample;
import static edu.home.core.Validation.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class Temperature {
    private static final long INTERVAL = 5_000, RETENTION = 86_400_000;
    private final Records records;
    private final TemperatureSampleMapper samples;
    private long nextSample, nextCleanup;

    Temperature(Records records,TemperatureSampleMapper samples){this.records=records;this.samples=samples;}

    static boolean refrigerator(JsonNode template){
        return "refrigerator".equals(template.path("icon").asText());
    }

    void sample(long time){
        if(time<nextSample)return;
        var catalog=records.get("catalog");
        double ambient=records.get("env").path("indoor").asDouble(25);
        for(var device:records.list("dev:")){
            var state=device.path("state");
            if(!state.path("targetTemp").isNumber()||!device.path("online").asBoolean())continue;
            boolean fridge=refrigerator(catalog.path(device.path("type").asText()));
            double target=state.path("targetTemp").asDouble();
            double measured=device.path("temperature").asDouble(ambient);
            double equilibrium=ambient;
            double response=.045;
            if(state.path("power").asBoolean()){
                String mode=state.path("mode").asText();
                if(fridge||mode.equals("制冷")||mode.equals("除湿"))equilibrium=Math.min(ambient,target);
                else if(mode.equals("制热"))equilibrium=Math.max(ambient,target);
                else if(!mode.equals("送风"))equilibrium=target;
                response=fridge?.11:.14;
            }
            double updated=Math.round((measured+(equilibrium-measured)*response)*100.0)/100.0;
            String id=device.path("id").asText();
            samples.insert(id,time,updated,target);
            device.put("temperature",updated).put("temperatureSampledAt",time);
            records.put("dev:"+id,device);
        }
        nextSample=time+INTERVAL;
        if(time>=nextCleanup){
            samples.deleteBefore(time-RETENTION);
            nextCleanup=time+60_000;
        }
    }

    List<TemperatureSample> history(String id,int minutes){
        require(minutes>=1&&minutes<=1440,"温度查询范围须在 1 分钟至 24 小时内");
        var device=records.get("dev:"+id);
        require(device.path("state").path("targetTemp").isNumber(),"该设备未提供温度监测");
        List<TemperatureSample> history=samples.history(id,Control.now()-60_000L*minutes);
        if(history.size()<=240)return history;
        List<TemperatureSample> output=new ArrayList<>(240);
        for(int i=0;i<240;i++)output.add(history.get(i*(history.size()-1)/239));
        return output;
    }

    void clearHistory(String deviceId){
        samples.deleteByDevice(deviceId);
    }
}
