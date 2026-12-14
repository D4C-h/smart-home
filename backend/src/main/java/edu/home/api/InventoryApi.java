package edu.home.api;
import edu.home.core.CurtainBindings;
import edu.home.core.Layout;
import edu.home.core.Robot;
import edu.home.services.Workspace;
import com.fasterxml.jackson.databind.ObjectMapper;
import static edu.home.core.Validation.require;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.fasterxml.jackson.dataformat.csv.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api")
class InventoryApi {
    final Api auth;final ObjectMapper json;final Workspace work;
    final CsvMapper csv=new CsvMapper();
    final CsvSchema schema;
    InventoryApi(Api auth,ObjectMapper json,Workspace work){
        this.auth=auth;this.json=json;this.work=work;
        var builder=CsvSchema.builder();for(String key:List.of("id","name","type","roomId","x","y","angle","windowId"))builder.addColumn(key);
        schema=builder.setUseHeader(true).build();
    }
    @GetMapping("/furniture") List<JsonNode> list(@RequestParam(defaultValue="") String roomId,@RequestParam(defaultValue="") String category,@RequestParam(defaultValue="") String keyword,HttpServletRequest q){
        auth.user(q,false);return matchingItems(work.layout(),roomId,category,keyword);
    }
    private List<JsonNode> matchingItems(ObjectNode plan,String roomId,String category,String keyword){
        var catalog=work.catalog();List<JsonNode> result=new ArrayList<>();
        for(var item:plan.path("furniture")){
            var t=catalog.path(item.path("type").asText());
            if((roomId.isEmpty()||roomId.equals(item.path("roomId").asText()))&&(category.isEmpty()||category.equals(t.path("category").asText()))&&item.path("name").asText(t.path("name").asText()).contains(keyword))result.add(item);
        }
        return result;
    }
    @GetMapping("/furniture/{id}") JsonNode detail(@PathVariable String id,HttpServletRequest q){
        auth.user(q,false);for(var item:work.layout().path("furniture"))if(id.equals(item.path("id").asText()))return item;
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,"物品不存在");
    }
    @PostMapping("/rooms") Object room(@RequestBody ObjectNode room,HttpServletRequest q){
        auth.user(q,true);var p=work.layout();room.putIfAbsent("id",TextNode.valueOf(UUID.randomUUID().toString()));p.withArray("rooms").add(room);work.layout(p);return room;
    }
    @PostMapping("/furniture") Object add(@RequestBody ObjectNode item,HttpServletRequest q){
        auth.user(q,true);var p=work.layout();item.putIfAbsent("id",TextNode.valueOf(UUID.randomUUID().toString()));p.withArray("furniture").add(item);work.layout(p);return item;
    }
    @PutMapping("/furniture/{id}") Object update(@PathVariable String id,@RequestBody ObjectNode patch,HttpServletRequest q){
        auth.user(q,true);var plan=work.layout();
        for(var item:plan.path("furniture"))if(id.equals(item.path("id").asText())){
            ObjectNode stored=(ObjectNode)item;
            stored.setAll(patch);
            stored.put("id",id);
            work.layout(plan);
            return stored;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,"物品不存在");
    }
    @DeleteMapping("/furniture/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable String id,HttpServletRequest q){
        auth.user(q,true);var p=work.layout();var items=p.withArray("furniture");
        for(int i=0;i<items.size();i++)if(id.equals(items.get(i).path("id").asText())){items.remove(i);work.layout(p);return;}
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,"物品不存在");
    }
    @GetMapping("/furniture/export") ResponseEntity<?> export(@RequestParam(defaultValue="JSON") String format,@RequestParam(defaultValue="") String roomId,@RequestParam(defaultValue="") String category,@RequestParam(defaultValue="") String keyword,HttpServletRequest q) throws Exception{
        auth.user(q,false);
        var plan=work.layout();
        var rows=matchingItems(plan,roomId,category,keyword);
        var bindings=new CurtainBindings(plan);
        for(var item:rows)if(item.path("type").asText().equals("curtain"))
            ((ObjectNode)item).put("windowId",bindings.windowId(item));
        if(format.equalsIgnoreCase("JSON"))return ResponseEntity.ok(rows);
        require(format.equalsIgnoreCase("CSV"),"格式必须为 JSON 或 CSV");
        List<ObjectNode> records=new ArrayList<>();
        for(var item:rows){
            var record=json.createObjectNode();
            for(var column:schema)record.set(column.getName(),item.path(column.getName()));
            records.add(record);
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8")).body(csv.writer(schema).writeValueAsString(records));
    }
    @PostMapping("/furniture/import") Object upload(@RequestParam MultipartFile file,@RequestParam(defaultValue="true") boolean dryRun,@RequestParam(required=false) Integer version,HttpServletRequest q){
        auth.user(q,true);var p=work.layout();var catalog=work.catalog();int count=0;
        if(version!=null && version!=p.path("version").asInt())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"布局已更新，请重新选择文件预检");
        try{
            var rows=json.createArrayNode();
            String filename=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
            require(filename.endsWith(".csv")||filename.endsWith(".json"),"仅支持 CSV 或 JSON 文件");
            if(filename.endsWith(".csv")){
                try(var reader=csv.readerFor(ObjectNode.class).with(CsvSchema.emptySchema().withHeader()).readValues(file.getInputStream())){
                    while(reader.hasNextValue()){
                        count=rows.size()+1;
                        ObjectNode row=(ObjectNode)reader.nextValue();
                        if(row.path("name").asText().isBlank())row.remove("name");
                        if(row.path("windowId").asText().isBlank())row.remove("windowId");
                        for(String k:List.of("x","y","angle"))if(!row.path(k).asText().isBlank())row.put(k,Double.parseDouble(row.get(k).asText()));else row.remove(k);
                        rows.add(row);
                    }
                }
            }else{var data=json.readTree(file.getInputStream());require(data.isArray(),"需要 JSON 数组");rows.addAll((ArrayNode)data);}
            require(!rows.isEmpty(),"文件没有物品");
            count=0;
            Set<String> ids=new HashSet<>();
            Map<String,JsonNode> rooms=new HashMap<>();
            for(var room:p.path("rooms")){String id=room.path("id").asText();rooms.put(id,room);ids.add(id);}
            for(var item:p.path("furniture"))ids.add(item.path("id").asText());
            var bindings=new CurtainBindings(p);
            for(var item:rows){
                count++;
                Layout.validateItem(item,catalog,rooms,ids);
                bindings.addImportedItem((ObjectNode)item);
                p.withArray("furniture").add(item);
                if(Robot.TYPE.equals(item.path("type").asText()))Layout.validateRobotCount(p);
            }
        }catch(Exception e){
            String reason=e instanceof ResponseStatusException status?status.getReason():e.getMessage();
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"导入第 "+Math.max(1,count)+" 行失败："+reason);
        }
        if(!dryRun)work.layout(p);return Map.of("count",count,"dryRun",dryRun,"version",p.path("version").asInt());
    }
}
