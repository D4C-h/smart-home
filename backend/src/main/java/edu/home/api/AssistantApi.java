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
            if(confirm)require(prompt.equals(pending.prompt()),"设备已变化，请重新发送");
            else if(!BooleanNode.FALSE.equals(plan.get("confirm"))||steps.size()>1||steps.get(0).review()){
                String token=UUID.randomUUID().toString();
                session.setAttribute("aiPending",new Pending(token,System.currentTimeMillis()+90000,plan.get("actions"),prompt,question));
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
