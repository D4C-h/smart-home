package edu.home.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import edu.home.services.AssistantActions;
import jakarta.servlet.http.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static edu.home.core.Validation.require;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/ai")
class AssistantApi {
    private final Api auth;
    private final AiModelClient model;
    private final AssistantActions actions;
    private final AiVoiceClient voice;
    private final Semaphore slots=new Semaphore(4);
    private record Pending(String token,long expires,JsonNode actions,String prompt,String question){}
    AssistantApi(Api auth,AiModelClient model,AssistantActions actions,AiVoiceClient voice){
        this.auth=auth;this.model=model;this.actions=actions;this.voice=voice;
    }
    private void reserve(){
        if(!slots.tryAcquire())throw new ResponseStatusException(TOO_MANY_REQUESTS,"管家忙，请稍后再试");
    }
    @PostMapping("/drill")
    Map<String,String> drill(@RequestBody JsonNode input,HttpServletRequest request){
        auth.user(request,false);
        String kind=input.path("kind").asText(),route=input.path("route").asText();
        int count=input.path("count").asInt(-1),offline=input.path("offline").asInt(-1);
        require(Set.of("火情","燃气泄漏","漏水","入侵").contains(kind)&&
            Set.of("无入户门","不可达","可达","未设置起点").contains(route)&&count>=0&&offline>=0&&offline<=count,"演练数据无效");
        reserve();
        try{return Map.of("summary",model.drill(kind,count,offline,route));}
        finally{slots.release();}
    }

    @PostMapping("/floorplan")
    JsonNode floorplan(@RequestParam("image") MultipartFile image,HttpServletRequest request) throws java.io.IOException {
        auth.user(request,true);
        require(image.getSize()>4&&image.getSize()<=950000&&"image/jpeg".equals(image.getContentType()),"请上传压缩后的 JPEG 户型图");
        byte[] data=image.getBytes();
        require(data[0]==-1&&data[1]==-40&&data[2]==-1,"图片格式无效");
        reserve();
        try{
            var result=model.floorplan(data);
            auth.user(request,true);
            return result;
        }finally{slots.release();}
    }

    @PostMapping(value="/speak",produces="audio/mpeg")
    byte[] speak(@RequestBody ObjectNode input,HttpServletRequest request){
        auth.user(request,false);
        String text=input.path("text").asText("").strip();
        require(!text.isEmpty()&&text.length()<=500,"朗读内容需为 1～500 字");
        if(!voice.canTranscribe())throw new ResponseStatusException(SERVICE_UNAVAILABLE,"未配置语音服务");
        reserve();
        try{return voice.synthesize(text);}
        catch(AiVoiceClient.Failure e){throw new ResponseStatusException(BAD_GATEWAY,e.getMessage());}
        finally{slots.release();}
    }

    @PostMapping("/transcribe")
    Map<String,String> transcribe(@RequestParam("audio") MultipartFile audio,HttpServletRequest request) throws java.io.IOException {
        auth.user(request,false);
        require(!audio.isEmpty()&&audio.getSize()<=AiVoiceClient.MAX_RECORDING_BYTES&&audio.getSize()%2==0
            &&"application/octet-stream".equals(audio.getContentType()),"请录制 30 秒以内的有效语音");
        if(!voice.canTranscribe())throw new ResponseStatusException(SERVICE_UNAVAILABLE,"未配置语音识别，请使用文字");
        reserve();
        try{
            String text=voice.transcribe(audio.getBytes());
            auth.user(request,false);
            require(!text.isBlank(),"没有识别到语音，请重新录制");
            return Map.of("text",text);
        }catch(AiVoiceClient.Failure e){throw new ResponseStatusException(BAD_GATEWAY,e.getMessage());}
        finally{slots.release();}
    }

    @PostMapping("/chat")
    ObjectNode chat(@RequestBody ObjectNode body,HttpServletRequest request){
        String user=auth.user(request,false);
        var session=request.getSession(false);
        reserve();
        try{
            synchronized(session){
                if(session.getAttribute("aiBusy")!=null)throw new ResponseStatusException(CONFLICT,"上一条请求处理中");
                session.setAttribute("aiBusy",true);
            }
            try{return reply(request,session,user,body);}
            finally{try{session.removeAttribute("aiBusy");}catch(IllegalStateException ignored){}}
        }finally{slots.release();}
    }
    private ObjectNode reply(HttpServletRequest request,HttpSession session,String user,ObjectNode body){
        var pending=(Pending)session.getAttribute("aiPending");
        session.removeAttribute("aiPending");
        var history=(ArrayNode)session.getAttribute("aiHistory");
        if(history==null)history=JsonNodeFactory.instance.arrayNode();
        var out=JsonNodeFactory.instance.objectNode();
        String question=body.path("text").asText("").strip();
        boolean confirm=body.has("token");
        JsonNode plan;
        if(confirm){
            require(pending!=null&&pending.expires()>System.currentTimeMillis()&&pending.token().equals(body.path("token").asText()),"确认已失效，请重新发送");
            question=pending.question();
            plan=JsonNodeFactory.instance.objectNode().set("actions",pending.actions());
        }else{
            require(!question.isBlank()&&question.length()<=500,"请输入 1 至 500 字");
            var snapshot=actions.context();
            snapshot.put("question",question).set("history",history);
            plan=model.plan(snapshot);
        }
        auth.user(request,false);
        var steps=actions.validate(plan.path("actions"),actions.context());
        if(steps.isEmpty()){
            String answer=plan.path("answer").asText("").strip();
            require(!answer.isBlank()&&answer.length()<=2000,"模型答复无效，请重试");
            out.put("answer",answer);
        }else{
            String prompt=steps.stream().map(AssistantActions.Step::label).collect(Collectors.joining("\n"));
            if(confirm){
                require(prompt.equals(pending.prompt()),"设备已变化，请重新发送");
                if(body.has("indices")){
                    var indices=body.path("indices");
                    require(indices.isArray()&&!indices.isEmpty()&&indices.size()<=steps.size(),"请选择有效操作");
                    var chosen=new java.util.TreeSet<Integer>();
                    for(var index:indices)require(index.isInt()&&index.intValue()>=0&&index.intValue()<steps.size()
                        &&chosen.add(index.intValue()),"操作编号无效或重复");
                    var subset=JsonNodeFactory.instance.arrayNode();
                    for(var index:chosen)subset.add(pending.actions().get(index));
                    steps=actions.validate(subset,actions.context());
                    plan=JsonNodeFactory.instance.objectNode().set("actions",subset);
                }
            }
            else if(!BooleanNode.FALSE.equals(plan.get("confirm"))||steps.size()>1||steps.get(0).review()){
                String token=UUID.randomUUID().toString();
                session.setAttribute("aiPending",new Pending(token,System.currentTimeMillis()+90000,plan.get("actions"),prompt,question));
                var options=out.putArray("options");
                for(var step:steps)options.add(step.label());
                return out.put("token",token).put("answer","请确认以下操作（90 秒内有效）\n"+prompt);
            }
            out=actions.execute(user,steps);
        }
        var turn=history.addObject().put("question",question).put("answer",out.path("answer").asText());
        if(!steps.isEmpty())turn.set("actions",plan.get("actions"));
        while(history.size()>4)history.remove(0);
        session.setAttribute("aiHistory",history);
        return out;
    }
}
