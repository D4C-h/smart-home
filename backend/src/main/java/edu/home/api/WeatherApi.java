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
            if(!"200".equals(root.path("code").asText()))throw new IOException();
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
        String location=lon==null?"101210101":String.format(Locale.ROOT,"%.2f,%.2f",lon,lat);
        long now=System.currentTimeMillis();
        cache.values().removeIf(e->e.until<=now);
        if(cache.containsKey(location))return cache.get(location).data;
        try{
            String city="杭州",code=location;
            if(lon!=null){
                var geo=get("/geo/v2/city/lookup?location="+location+"&number=1").at("/location/0");
                code=geo.path("id").asText();
                if(!code.matches("[A-Za-z0-9_-]+"))throw new IOException();
                city=geo.path("name").asText();
                String parent=geo.path("adm2").asText();
                if(!city.equals(parent))city=parent+" "+city;
            }
            var weather=get("/v7/weather/now?location="+code).path("now");
            var out=new LinkedHashMap<String,String>();
            out.put("city",city);
            for(String field:List.of("obsTime","temp","feelsLike","text","windDir","windScale","humidity","precip"))
                out.put(field,weather.path(field).asText("—"));
            if(!weather.hasNonNull("temp"))throw new IOException();
            if(cache.size()>=64)cache.remove(cache.keySet().iterator().next());
            cache.put(location,new Entry(now+600000,out));
            return out;
        }catch(IOException|InterruptedException e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
            throw new ResponseStatusException(BAD_GATEWAY,"天气暂不可用，请稍后刷新");
        }
    }
}
