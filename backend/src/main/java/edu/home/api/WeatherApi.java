package edu.home.api;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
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
    @GetMapping("/api/weather")
    synchronized Map<String,String> weather(HttpServletRequest request,@RequestParam(required=false) Double lon,
                                          @RequestParam(required=false) Double lat){
        auth.user(request,false);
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
