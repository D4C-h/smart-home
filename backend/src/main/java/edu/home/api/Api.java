package edu.home.api;
import edu.home.services.Workspace;
import edu.home.services.Timers;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import edu.home.services.Accounts;
import java.util.*;
@RestController @RequestMapping("/api")
class Api {
    final Workspace w;
    final Timers timers;
    final Accounts accounts;
    Api(Workspace w,Timers timers,Accounts accounts){this.w=w;this.timers=timers;this.accounts=accounts;}
    String user(HttpServletRequest req,boolean admin){
        var s=req.getSession(false);String name=s==null?null:(String)s.getAttribute("user");
        if(name==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");
        if(admin&&!accounts.isAdmin(name))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"需要管理员权限");
        return name;
    }
    @PostMapping("/session") Object login(@RequestBody ObjectNode in,HttpServletRequest req){
        return signIn(accounts.authenticate(in.path("username").asText(""),in.path("password").asText("")),req);
    }
    @GetMapping("/members") Object members(HttpServletRequest request){
        user(request,false);
        return accounts.members().stream().map(name->Map.of("username",name,"role",accounts.role(name))).toList();
    }
    @PostMapping("/members") @ResponseStatus(HttpStatus.CREATED)
    Object addMember(@RequestBody ObjectNode in,HttpServletRequest request){
        user(request,true);
        accounts.create(in.path("username").asText(""),in.path("password").asText(""),in.path("role").asText("member"));
        return members(request);
    }
    @PutMapping("/members/{name}/role")
    Object changeRole(@PathVariable String name,@RequestBody ObjectNode in,HttpServletRequest request){
        accounts.changeRole(user(request,true),name,in.path("role").asText(""));
        return members(request);
    }
    @GetMapping("/register") Object registration(){return Map.of("needsInvite",accounts.needsInvite());}
    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    Object register(@RequestBody ObjectNode in,HttpServletRequest req){
        return signIn(accounts.register(in.path("username").asText(""),in.path("password").asText(""),in.path("invite").asText("")),req);
    }
    private Object signIn(String name,HttpServletRequest req){
        var old=req.getSession(false);
        if(old!=null)old.invalidate();
        req.getSession().setAttribute("user",name);
        return session(req);
    }
    @GetMapping("/session") Object session(HttpServletRequest q){
        String name=user(q,false);
        return Map.of("username",name,"role",accounts.role(name));
    }
    @DeleteMapping("/session") @ResponseStatus(HttpStatus.NO_CONTENT) void logout(HttpServletRequest q){user(q,false);q.getSession().invalidate();}
    @GetMapping("/workspace") Object state(HttpServletRequest q){
        var user=user(q,false);
        var state=w.state();
        state.put("currentRole",accounts.role(user));
        var rows=state.putArray("timers");
        timers.list(user).forEach(rows::add);
        return state;
    }
    @GetMapping("/timers") Object timers(HttpServletRequest q){return timers.list(user(q,false));}
    @PostMapping("/timers") Object createTimer(@RequestBody ObjectNode input,HttpServletRequest q){return timers.create(user(q,false),input);}
    @PutMapping("/timers/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void toggleTimer(@PathVariable String id,@RequestBody ObjectNode input,HttpServletRequest q){
        var owner=user(q,false);
        edu.home.core.Validation.require(input.path("enabled").isBoolean(),"启停参数无效");
        timers.change(owner,id,input.get("enabled").asBoolean());
    }
    @DeleteMapping("/timers/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelTimer(@PathVariable String id,HttpServletRequest q){timers.change(user(q,false),id,null);}
    @GetMapping("/floorplan") Object plan(HttpServletRequest q){user(q,false);return w.layout();}
    @PutMapping("/floorplan") Object plan(@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.layout(in);}
    @GetMapping("/devices") Object devices(HttpServletRequest q){user(q,false);return w.devices();}
    @GetMapping("/devices/{id}/state") Object device(@PathVariable String id,HttpServletRequest q){user(q,false);return w.device(id);}
    @GetMapping("/devices/{id}/state-logs") Object logs(@PathVariable String id,HttpServletRequest q){user(q,false);return w.deviceLogs(id);}
    @GetMapping("/devices/{id}/temperature") Object temperature(@PathVariable String id,@RequestParam(defaultValue="60") int minutes,HttpServletRequest q){
        user(q,false);return w.temperatureHistory(id,minutes);
    }
    @PostMapping("/devices/{id}/commands") Object command(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){return w.command(user(q,false),id,in);}
    @GetMapping("/commands/{id}") Object lookup(@PathVariable String id,HttpServletRequest q){return w.commandResult(user(q,false),id);}
    @PutMapping("/devices/{id}/rating") @ResponseStatus(HttpStatus.NO_CONTENT)
    void rating(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){
        user(q,true);
        w.setRating(id,in.path("watts"));
    }
    @PutMapping("/devices/{id}/simulator") Object simulate(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.simulate(id,in);}
    @GetMapping("/env/rooms/{id}/history") Object roomHistory(@PathVariable String id,
        @RequestParam(defaultValue="10") int minutes,HttpServletRequest q){
        user(q,false);return w.roomHistory(id,minutes);
    }
    @PutMapping({"/windows","/windows/{id}"}) Object window(@PathVariable(required=false) String id,@RequestBody ObjectNode body,HttpServletRequest q){
        user(q,false);
        if(!body.path("open").isBoolean())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"窗户状态无效");
        w.window(id,body.get("open").asBoolean());
        return w.environment();
    }
    @GetMapping("/env/latest") Object env(HttpServletRequest q){user(q,false);return w.environment();}
    @PutMapping("/env/latest") Object env(@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.environment(in);}
    @GetMapping("/scenes") Object scenes(HttpServletRequest q){user(q,false);return w.scenes();}
    @PutMapping("/scenes/{id}") Object scene(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.scene(id,in);}
    @PostMapping("/scenes") Object run(@RequestBody ObjectNode in,HttpServletRequest q){return w.run(user(q,false),in,false);}
    @PostMapping("/scenes/preview") Object preview(@RequestBody ObjectNode in,HttpServletRequest q){return w.run(user(q,false),in,true);}
    @DeleteMapping("/scene-runs/{id}/active") @ResponseStatus(HttpStatus.NO_CONTENT)
    void releaseScene(@PathVariable String id,HttpServletRequest q){user(q,false);w.releaseScene(id);}
    @GetMapping("/scene-runs/{id}") Object run(@PathVariable String id,HttpServletRequest q){user(q,false);return w.sceneRun(id);}
    @PostMapping("/scene-runs/{id}/retry/{index}") Object retry(@PathVariable String id,@PathVariable int index,HttpServletRequest q){user(q,false);return w.retry(id,index);}
    @GetMapping("/rooms") Object rooms(HttpServletRequest q){user(q,false);return w.layout().get("rooms");}
    @GetMapping("/furniture-types") Object types(HttpServletRequest q){user(q,false);return w.catalog();}
    @PostMapping("/robot") Object robot(@RequestBody ObjectNode in,HttpServletRequest q){user(q,false);return w.robot(in);}
    @DeleteMapping("/robot/{id}/trail") Object clearTrail(@PathVariable String id,HttpServletRequest q){
        user(q,false);return w.clearRobotTrail(id);
    }
    @PostMapping("/robot/check") Object checkRobot(@RequestBody ObjectNode in,HttpServletRequest q){
        user(q,in.has("layout"));return w.checkRobot(in);
    }
    @PostMapping("/furniture-types/{id}") Object catalog(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.catalog(id,in,false);}
    @PutMapping("/furniture-types/{id}") Object editType(@PathVariable String id,@RequestBody ObjectNode in,HttpServletRequest q){user(q,true);return w.catalog(id,in,true);}
    @DeleteMapping("/furniture-types/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteType(@PathVariable String id,HttpServletRequest q){user(q,true);w.deleteType(id);}
}
