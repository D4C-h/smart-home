package edu.home.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import edu.home.core.Robot;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static edu.home.core.Validation.require;

@Service
public class AssistantActions {
    private final Workspace workspace;
    public AssistantActions(Workspace workspace){this.workspace=workspace;}
    private final Map<String,String> labels=Map.of("power","电源","mode","运行模式","targetTemp","目标温度",
        "brightness","亮度","colorTemp","色温","opening","开合度","fan","风速");
    private static ObjectNode object(){return JsonNodeFactory.instance.objectNode();}
    public ObjectNode context(){
        var s=workspace.state();
        var out=object();
        var rooms=out.putArray("rooms");
        for(var r:s.path("layout").path("rooms")){
            var id=r.path("id").asText();
            rooms.addObject().put("id",id).put("name",r.path("name").asText()).set("environment",
                s.path("env").path("rooms").path(id) instanceof ObjectNode env?env.retain("indoor","lux","humidity","occupied"):object());
        }
        var robots=out.putArray("robots");
        for(var item:s.path("layout").path("furniture"))if(Robot.TYPE.equals(item.path("type").asText())){
            String id=item.path("id").asText();
            robots.addObject().put("id",id).put("roomId",item.path("roomId").asText())
                .put("name",item.path("name").asText("扫地机器人")).put("status",s.path("robots").path(id).path("status").asText("待机"));
        }
        var devices=out.putArray("devices");
        for(var d:s.path("devices"))devices.add(((ObjectNode)d).retain("id","roomId","name","type","capabilities","state","online","temperature"));
        var scenes=out.putArray("scenes");
        for(var sc:s.path("scenes"))if(sc.path("enabled").asBoolean())scenes.add(((ObjectNode)sc).retain("id","name"));
        return out;
    }
    private JsonNode find(JsonNode list,String id){
        for(var item:list)if(!id.isBlank()&&item.path("id").asText().equals(id))return item;
        throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"目标不存在或未启用，未执行");
    }
    public record Step(String label,ObjectNode input,boolean review){}
    public List<Step> validate(JsonNode actions,ObjectNode context){
        require(actions.isArray()&&actions.size()<=40,"单次最多执行 40 项操作");
        var steps=new ArrayList<Step>();
        var seen=new HashSet<String>();
        for(var a:actions){
            String id=a.path("id").asText(),kind=a.path("kind").asText();
            var target=find(context.path(switch(kind){
                case "scene"->"scenes";case "robot"->"robots";case "device"->"devices";default->"invalid";
            }),id);
            String name=target.path("name").asText();
            boolean duplicate=false;
            if(kind.equals("device"))for(var other:context.path("devices")){
                if(other!=target&&target.path("name").equals(other.path("name"))&&target.path("roomId").equals(other.path("roomId"))){
                    duplicate=true;
                    name+=" ["+id+"]";
                    break;
                }
            }
            if(target.has("roomId"))name=find(context.path("rooms"),target.path("roomId").asText()).path("name").asText()+" · "+name;
            var input=object().put("kind",kind).put("id",id);
            boolean review=true;
            switch(kind){
                case "device" -> {
                    String cap=a.path("capability").asText();
                    var v=a.get("value");
                    require(a.size()==4&&Control.allowed(target.path("capabilities").get(cap),v),"不支持该能力或值超出范围，未执行");
                    require(seen.add(id+":"+cap),"同一属性有多条指令，请明确目标值");
                    input.put("capability",cap).set("value",v);
                    name+=" "+labels.getOrDefault(cap,cap)+" "+(v.isBoolean()?(v.asBoolean()?"开":"关"):v.asText());
                    review=duplicate||!Set.of("light","airConditioner","curtain").contains(target.path("type").asText())||!labels.containsKey(cap);
                    if(cap.equals("targetTemp")&&(v.asDouble()<18||v.asDouble()>28))review=true;
                }
                case "scene" -> {
                    require(actions.size()==1&&a.size()==2,"请单独执行场景");
                    name="执行场景 · "+name;
                }
                case "robot" -> {
                    var verbs=Map.of("start","全屋清扫或续扫","stop","暂停","dock","归位");
                    String action=a.path("action").asText();
                    require(a.size()==3&&verbs.containsKey(action)&&seen.add(id),"机器人仅支持全屋清扫、暂停和归位");
                    input.put("action",action);
                    name+=" "+verbs.get(action);
                }
            }
            steps.add(new Step(name,input,review));
        }
        return steps;
    }
    public ObjectNode execute(String user,List<Step> steps){
        var result=object();
        var lines=new StringJoiner("\n");
        boolean warning=false;
        for(var step:steps){
            var a=step.input();
            String id=a.path("id").asText();
            var request=object().put("requestId",UUID.randomUUID().toString());
            String receipt;
            try{
                switch(a.path("kind").asText()){
                    case "device" -> {
                        request.set("capability",a.get("capability"));request.set("value",a.get("value"));
                        var out=workspace.command(user,id,request);
                        boolean ok=out.path("status").asText().equals("SUCCEEDED");
                        warning|=!ok;
                        receipt=ok?"已确认":out.path("reason").asText("未确认");
                    }
                    case "scene" -> {
                        var run=workspace.run(user,request.put("sceneId",id),false);
                        result.set("run",run);
                        receipt=switch(run.path("status").asText()){
                            case "COMPLETED"->"已完成";case "RUNNING"->"执行中";default->"部分动作未完成";
                        };
                        warning|=run.path("status").asText().equals("PARTIAL");
                    }
                    case "robot" -> {
                        String verb=a.path("action").asText();
                        var out=workspace.robot(object().put("furnitureId",id).put("allRooms",true)
                            .put("stop",verb.equals("stop")).put("dock",verb.equals("dock")));
                        receipt=out.path("status").asText("无任务");
                        warning|=verb.equals("stop")&&!receipt.equals("已暂停")||verb.equals("start")&&!receipt.equals("清扫中");
                    }
                    default -> throw new IllegalStateException();
                }
            }catch(ResponseStatusException ex){receipt=ex.getReason();warning=true;}
            catch(RuntimeException ex){receipt="回执异常，请核对状态";warning=true;}
            lines.add(step.label()+" · "+receipt);
        }
        return result.put("answer",lines.toString()).put("warning",warning);
    }
}
