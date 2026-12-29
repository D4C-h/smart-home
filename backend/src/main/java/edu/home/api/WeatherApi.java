package edu.home.api;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import static edu.home.core.Validation.require;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class WeatherApi {
    private final Api auth;
    private final ObjectMapper json;
    private final String host,key;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private record Entry(long until,Map<String,String> data){}
    private final Map<String,Entry> cache=new LinkedHashMap<>();
    WeatherApi(Api auth,ObjectMapper json,@Value("${QWEATHER_HOST:}") String host,@Value("${QWEATHER_KEY:}") String key){
        this.auth=auth;this.json=json;this.host=host.strip();this.key=key.strip();
    }
    private JsonNode get(String path)throws IOException,InterruptedException{
        var req=HttpRequest.newBuilder(URI.create("https://"+host+path))
            .header("X-QW-Api-Key",key).header("Accept-Encoding","gzip").timeout(Duration.ofSeconds(7)).build();
        var res=http.send(req,HttpResponse.BodyHandlers.ofByteArray());
        if(res.statusCode()!=200)throw new ResponseStatusException(BAD_GATEWAY,"和风天气请求失败 "+res.statusCode());
        var bytes=new ByteArrayInputStream(res.body());
        try(InputStream input=res.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")?new GZIPInputStream(bytes):bytes){
            var root=json.readTree(input);
            if(root.has("code") && !"200".equals(root.path("code").asText()))throw new IOException();
            return root;
        }
    }
    // Keep network waits outside the transaction and off the simulation scheduler.
    private final java.util.concurrent.ScheduledExecutorService worker=
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor();

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void start(){
        worker.scheduleWithFixedDelay(this::update,0,60,java.util.concurrent.TimeUnit.SECONDS);
    }
    @jakarta.annotation.PreDestroy void shutdown(){worker.shutdownNow();}

    private synchronized void update(){
        try{
            var source=auth.w.weatherSource();
            if(source.path("custom").asBoolean()||key.isBlank())return;
            if(source.path("next").asLong()>System.currentTimeMillis())return;
            live(source);
        }catch(RuntimeException failure){
            try{auth.w.weatherFailure();}
            catch(RuntimeException persistence){org.slf4j.LoggerFactory.getLogger(getClass()).warn("天气更新状态保存失败");}
        }
    }

    @PutMapping("/api/weather")
    synchronized ObjectNode change(HttpServletRequest request,@RequestBody ObjectNode body){
        auth.user(request,true);
        var source=body.path("refresh").asBoolean()||body.path("custom").asBoolean()
            ?auth.w.weatherSource():json.createObjectNode();
        if(body.path("custom").asBoolean()){
            var report=json.createObjectNode().put("custom",true);
            for(String field:List.of("text","windDir")){
                String value=body.path(field).asText("").strip();
                require(!value.isBlank()&&value.length()<=8,"天气或风向无效");
                report.put(field,value);
            }
            for(String field:List.of("temp","feelsLike","humidity","precip","windScale")){
                double limit=switch(field){case "windScale"->17;case "precip"->5000;default->100;};
                double min=field.equals("temp")||field.equals("feelsLike")?-100:0;
                report.put(field,edu.home.core.Layout.number(body,field,min,limit));
            }
            report.put("updatedAt",java.time.Instant.now().toString());
            apply(source.put("custom",true),report);
        }else{
            if(body.has("lon")||body.has("lat")){
                source.put("lon",edu.home.core.Layout.number(body,"lon",-180,180));
                source.put("lat",edu.home.core.Layout.number(body,"lat",-90,90));
            }
            source.remove("custom");
            live(source);
        }
        return auth.w.environment();
    }

    private void live(ObjectNode source){
        Double lon=source.has("lon")?source.get("lon").asDouble():null;
        Double lat=source.has("lat")?source.get("lat").asDouble():null;
        ObjectNode report=json.valueToTree(fetch(lon,lat));
        report.put("located",lon!=null);
        long updated=java.time.Instant.parse(report.get("updatedAt").asText()).toEpochMilli();
        apply(source.put("next",updated+600000),report);
    }

    private void apply(ObjectNode source,ObjectNode report){
        String text=report.path("text").asText();
        boolean rain=text.contains("雨")||(!text.contains("雪")&&report.path("precip").asDouble()>0);
        auth.w.applyWeather(source,report.put("raining",rain));
    }

    @GetMapping("/api/weather")
    synchronized Map<String,String> weather(HttpServletRequest request,@RequestParam(required=false) Double lon,
                                          @RequestParam(required=false) Double lat){
        auth.user(request,false);
        return fetch(lon,lat);
    }
    private Map<String,String> fetch(Double lon,Double lat){
        if(key.isEmpty()||!host.matches("[a-z0-9.-]+[.]qweatherapi[.]com"))
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"未配置和风天气");
        if((lon==null)!=(lat==null)||lon!=null&&!(Math.abs(lon)<=180&&Math.abs(lat)<=90))
            throw new ResponseStatusException(BAD_REQUEST,"定位坐标无效");
        String location=lon==null?"30.28/120.15":String.format(Locale.ROOT,"%.2f/%.2f",lat,lon);
        long now=System.currentTimeMillis();
        cache.values().removeIf(e->e.until<=now);
        String cacheKey=lon==null?"hangzhou":location;
        if(cache.containsKey(cacheKey))return cache.get(cacheKey).data;
        try{
            var weather=get("/weather/v1/current/"+location+"?lang=zh");
            if(!weather.at("/temperature/value").isNumber())throw new IOException();
            String city="杭州";
            if(lon!=null){
                city="当前位置";
                try {
                    String coords=String.format(Locale.ROOT,"%.2f,%.2f",lon,lat);
                    var geo=get("/geo/v2/city/lookup?location="+coords+"&number=1").at("/location/0");
                    String name=geo.path("name").asText(),parent=geo.path("adm2").asText();
                    if(!name.isBlank())city=parent.isBlank()||name.equals(parent)?name:parent+" "+name;
                } catch(IOException | ResponseStatusException ignored) {
                    // City labels are optional when the credential only allows weather requests.
                }
            }
            var out=new LinkedHashMap<String,String>();
            out.put("city",city);
            out.put("obsTime",java.time.OffsetDateTime.parse(weather.path("validTime").asText())
                .atZoneSameInstant(java.time.ZoneId.of("Asia/Shanghai")).toOffsetDateTime().toString());
            out.put("text",weather.at("/condition/text").asText("—"));
            out.put("temp",weather.at("/temperature/value").asText());
            out.put("feelsLike",weather.at("/feelsLike/value").asText("—"));
            var humidity=weather.path("humidity");
            out.put("humidity",humidity.isNumber()?String.valueOf(Math.round(humidity.asDouble()*100)):"—");
            var degree=weather.at("/wind/direction/degree");
            String[] directions={"北","东北","东","东南","南","西南","西","西北"};
            out.put("windDir",degree.isNumber()?directions[Math.floorMod(Math.round(degree.asDouble()/45),8)]+"风":"—");
            out.put("windScale",weather.at("/wind/scale").asText("—"));
            out.put("precip",weather.at("/precipitation/amount/value").asText("—"));
            if(cache.size()>=64)cache.remove(cache.keySet().iterator().next());
            var fetchedAt=java.time.Instant.now();
            out.put("updatedAt",fetchedAt.toString());
            cache.put(cacheKey,new Entry(fetchedAt.toEpochMilli()+600000,out));
            return out;
        }catch(IOException|InterruptedException|java.time.DateTimeException e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
            throw new ResponseStatusException(BAD_GATEWAY,"天气暂不可用，请稍后刷新");
        }
    }
}
