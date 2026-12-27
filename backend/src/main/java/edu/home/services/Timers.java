package edu.home.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.home.data.Records;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static edu.home.core.Validation.require;

@Service
@Transactional
public class Timers {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private static final String PREFIX="timer:";
    private final Records r;
    private final Control control;

    private final Accounts accounts;
    Timers(Records r,Control control,Accounts accounts){this.r=r;this.control=control;this.accounts=accounts;}

    static long parseTime(String value){
        try{return LocalDateTime.parse(value).atZone(ZONE).toInstant().toEpochMilli();}
        catch(DateTimeException e){throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"请使用北京时间，例如 2026-12-16T07:00");}
    }
    private static long nextDay(long due,long now){
        long day=86_400_000L;
        return due>now?due:due+((now-due)/day+1)*day;
    }
    private boolean accessible(String user,ObjectNode t){
        return !t.isEmpty()&&(accounts.isAdmin(user)||user.equals(t.path("owner").asText()));
    }
    public List<ObjectNode> list(String user){
        boolean admin=accounts.isAdmin(user);
        return r.list(PREFIX).stream().filter(t->!t.isEmpty()&&(admin||user.equals(t.path("owner").asText())))
            .sorted(Comparator.comparingLong(t->t.path("due").asLong())).toList();
    }
    private String validate(JsonNode action){
        String id=action.path("id").asText();
        require(!id.isBlank(),"请选择定时目标");
        if("scene".equals(action.path("kind").asText())){
            var scene=r.get("scene:"+id);
            require(action.size()==2&&scene.path("enabled").asBoolean(),"场景不存在或未启用");
            return scene.path("name").asText();
        }
        var device=r.get("dev:"+id);
        require("device".equals(action.path("kind").asText())&&action.size()==4&&
            Control.allowed(device.path("capabilities").get(action.path("capability").asText()),action.get("value")),"定时设备不存在或参数无效");
        return device.path("name").asText();
    }
    public ObjectNode create(String user,ObjectNode input){
        r.lockWrites();
        var action=input.path("action");
        String name=validate(action);
        long now=Control.now();
        require(input.has("at")!=input.has("delaySeconds"),"请选择指定时间或延时");
        long due;
        if(input.has("at"))due=parseTime(input.path("at").asText());
        else{
            JsonNode delay=input.get("delaySeconds");
            require(delay.isIntegralNumber()&&delay.canConvertToInt()&&delay.asInt()>=1&&delay.asInt()<=31536000,"延时应在 1 秒至 365 天之间");
            due=now+delay.asLong()*1000L;
        }
        require(due>now,"请选择未来时间");
        require(!input.has("daily")||input.get("daily").isBoolean(),"重复方式无效");
        String id=UUID.randomUUID().toString();
        var timer=r.object().put("id",id).put("name",name).put("owner",user).put("enabled",true)
            .put("due",due).put("daily",input.path("daily").asBoolean()).put("status","WAITING");
        timer.set("action",action);
        r.put(PREFIX+id,timer);
        return timer;
    }
    public void change(String user,String id,Boolean enabled){
        r.lockWrites();
        var timer=r.get(PREFIX+id);
        require(accessible(user,timer),"任务不存在或无权操作");
        if(enabled==null){r.remove(PREFIX+id);return;}
        if(enabled){
            validate(timer.path("action"));
            long due=timer.path("due").asLong(),now=Control.now();
            if(timer.path("daily").asBoolean())due=nextDay(due,now);
            require(due>now,"此单次任务已到期，请新建任务");
            timer.put("due",due);
        }
        r.put(PREFIX+id,timer.put("enabled",enabled));
    }

    private void sceneResult(ObjectNode timer,ObjectNode run){
        String state=run.path("status").asText();
        timer.put("runId",run.path("id").asText()).put("status",state);
        if("RUNNING".equals(state)){timer.put("result","场景执行中");return;}
        int done=0;
        for(var step:run.path("steps"))if(step.path("status").asText().equals("SUCCEEDED"))done++;
        int total=run.path("steps").size();
        timer.put("status",done==total&&total>0?"SUCCEEDED":"PARTIAL").put("result","场景成功 "+done+"/"+total+" 项");
    }

    // Called under the workspace mutex. The receipt and next due time commit together.
    void advance(Workspace workspace,long now){
        for(var timer:r.list(PREFIX)){
            String id=timer.path("id").asText();
            if("RUNNING".equals(timer.path("status").asText())){
                var run=r.get("run:"+timer.path("runId").asText());
                if(!"RUNNING".equals(run.path("status").asText())){
                    sceneResult(timer,run);
                    r.put(PREFIX+id,timer);
                }
                continue;
            }
            long due=timer.path("due").asLong();
            if(!timer.path("enabled").asBoolean()||due>now)continue;
            String owner=timer.path("owner").asText();
            var a=timer.path("action");
            String target=a.path("id").asText();
            var request=r.object().put("requestId","timer-"+id+"-"+due);
            timer.put("lastAt",now);
            try{
                require(now-due<=300000,"错过执行时间超过 5 分钟，已跳过");
                validate(a);
                if("scene".equals(a.path("kind").asText())){
                    sceneResult(timer,workspace.run(owner,request.put("sceneId",target),false));
                }else{
                    request.set("capability",a.get("capability"));
                    request.set("value",a.get("value"));
                    var out=control.execute(owner,target,request,true);
                    timer.put("status",out.path("status").asText()).put("result",out.path("reason").asText("设备已确认"));
                }
            }catch(ResponseStatusException e){
                timer.put("status","FAILED").put("result",e.getReason());
            }
            if(timer.path("daily").asBoolean())timer.put("due",nextDay(due,now));
            else timer.put("enabled",false);
            r.put(PREFIX+id,timer);
        }
    }
}
