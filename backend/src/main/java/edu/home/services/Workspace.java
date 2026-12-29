package edu.home.services;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.home.core.Layout;
import edu.home.core.Robot;
import edu.home.core.RobotGeometry;
import edu.home.data.Records;
import edu.home.models.TemperatureSample;
import static edu.home.core.Validation.require;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
import static edu.home.services.Control.*;
@Service
@Transactional
public class Workspace {
    private final Timers timers;
    private final Records r;final Control c;final Strategy strategy;final Temperature temperature;
    private final ObjectMapper json;
    private final RoomEnvironment rooms;
    private final Automation automation;
    Workspace(Timers timers,Records r,Control c,Strategy s,Temperature temperature,ObjectMapper json,RoomEnvironment rooms,Automation automation){
        this.timers=timers;
        this.automation=automation;
        this.rooms=rooms;
        this.r=r;this.c=c;strategy=s;this.temperature=temperature;this.json=json;
    }
    @PostConstruct void init() throws Exception {
        if(!r.get("mutex").isEmpty()){initializeFurnitureCatalog();initializeRobotFurniture();upgradeDefaultAwayScene();rooms.sync(r.get("layout"));return;}
        try(var in=new ClassPathResource("demo.json").getInputStream()){
            var demo=json.readTree(in);
            r.put("catalog",(ObjectNode)demo.get("catalog"));var layout=(ObjectNode)demo.get("layout");
            if("empty".equals(System.getenv("SMART_HOME_SEED"))){layout.putArray("rooms");layout.putArray("furniture");}
            r.put("layout",layout);c.sync(layout);
        }
        r.put("env",r.object().put("season","夏").put("indoor",32).put("outdoor",33).put("humidity",75).put("lux",120).put("occupied",true).put("sampling",true).put("auto",false).put("time",now()));
        for(String id:List.of("home","away","sleep")){
            var scene=r.object().put("id",id).put("name",Map.of("home","回家","away","离家","sleep","睡眠").get(id)).put("enabled",true);
            var actions=scene.putArray("actions");
            if(id.equals("away"))scene.put("allLightsAndAirConditionersOff",true);
            else{
                actions.addObject().put("deviceId","light-living").put("capability","power").put("value",id.equals("home"));
                actions.addObject().put("deviceId","ac-living").put("capability","power").put("value",false).put("adaptive",true);
            }
            if(id.equals("sleep"))actions.addObject().put("deviceId","curtain-bedroom").put("capability","opening").put("value",0).put("delay",5);
            if(!r.get("dev:light-living").isEmpty())r.put("scene:"+id,scene);
        }
        r.put("mutex",r.object().put("initialized",true));
        initializeFurnitureCatalog();
        initializeRobotFurniture();
        rooms.sync(r.get("layout"));
    }
    private void upgradeDefaultAwayScene(){
        var scene=r.get("scene:away");
        if(scene.size()!=4||!scene.path("name").asText().equals("离家"))return;
        var original=JsonNodeFactory.instance.arrayNode();
        for(String id:List.of("light-living","ac-living"))
            original.addObject().put("deviceId",id).put("capability","power").put("value",false);
        if(!original.equals(scene.path("actions")))return;
        scene.putArray("actions");
        scene.put("allLightsAndAirConditionersOff",true);
        r.put("scene:away",scene);
    }
    private void initializeFurnitureCatalog() throws java.io.IOException {
        var catalog=r.get("catalog");
        boolean expanded=r.get("furnitureCatalogDefaults").isEmpty();
        int version=r.get("furnitureCatalogDefaults").path("version").asInt();
        if(version>=3)return;
        var added=Set.of("smartTV","smartFan","airPurifier","humidifier","smartSocket","refrigerator");
        try(var in=new ClassPathResource("furniture-catalog.json").getInputStream()){
            json.readTree(in).fields().forEachRemaining(entry -> {
                if(version<2&&(expanded||added.contains(entry.getKey()))&&!catalog.has(entry.getKey()))catalog.set(entry.getKey(),entry.getValue());
            });
        }
        var fridge=catalog.path("refrigerator");
        if(Temperature.refrigerator(fridge)&&fridge.path("capabilities") instanceof ObjectNode caps
            &&caps.has("targetTemp")){
            if(!caps.has("doorOpen"))caps.putArray("doorOpen").add(false).add(true);
            if(!caps.has("freezerTemp"))caps.putArray("freezerTemp").add(-24).add(-12);
            for(var d:r.list("dev:"))if("refrigerator".equals(d.path("type").asText())){
                d.set("capabilities",caps);
                var values=(ObjectNode)d.get("state");
                if(!values.has("freezerTemp"))values.put("freezerTemp",-18);
                if(!values.has("doorOpen"))values.put("doorOpen",false);
                r.put("dev:"+d.path("id").asText(),d);
            }
        }
        r.put("catalog",catalog);
        if(version<2)for(var item:r.get("layout").path("furniture"))if(added.contains(item.path("type").asText())){
            invalidateRobotRoutes();
            break;
        }
        r.put("furnitureCatalogDefaults",r.object().put("version",3));
    }
    private void initializeRobotFurniture(){
        var catalog=r.get("catalog");
        if(!catalog.has(Robot.TYPE)){
            catalog.putObject(Robot.TYPE).put("name","扫地机器人").put("category","设备").put("icon","vacuum")
                .put("detail","放置位置即清扫起点").put("width",20).put("height",20).putObject("capabilities");
            r.put("catalog",catalog);
        }
        if(!"设备".equals(catalog.path(Robot.TYPE).path("category").asText())){
            ((ObjectNode)catalog.get(Robot.TYPE)).put("category","设备");
            r.put("catalog",catalog);
        }
        if(r.get("lightDefaults").isEmpty()){
            for(var d:r.list("dev:"))if(Control.restoreLight(d))r.put("dev:"+d.path("id").asText(),d);
            r.put("lightDefaults",r.object().put("version",1));
        }
        var legacy=r.get("robotStart");
        var plan=r.get("layout");
        if(!legacy.isEmpty()&&Robot.items(plan).isEmpty()){
            for(var room:plan.path("rooms"))if(room.path("id").equals(legacy.path("roomId"))){
                var placed=legacy.deepCopy().put("id",UUID.randomUUID().toString()).put("type",Robot.TYPE);
                Map<String,JsonNode> rooms=Map.of(room.path("id").asText(),room);
                try {
                    Layout.validateItem(placed,catalog,rooms,new HashSet<>());
                    plan.withArray("furniture").add(placed);
                    plan.put("version",plan.path("version").asInt()+1);
                    r.put("layout",plan);
                } catch(ResponseStatusException ignored) {
                    // Out-of-date start coordinates do not create a furniture item.
                }
                break;
            }
        }
        if(!legacy.isEmpty())r.remove("robotStart");
        var robot=r.get("robot");
        if(!robot.isEmpty()){
            String id=robot.path("furnitureId").asText();
            if(!id.isEmpty()&&Robot.item(plan,id)!=null&&r.get("robot:"+id).isEmpty())r.put("robot:"+id,robot);
            r.remove("robot");
        }
    }
    private void lock(){r.lockWrites();}

    @Transactional(readOnly=true)
    public ObjectNode layout(){return r.get("layout");}
    @Transactional(readOnly=true)
    public ObjectNode catalog(){return r.get("catalog");}
    @Transactional(readOnly=true)
    public List<ObjectNode> devices(){return r.list("dev:");}
    @Transactional(readOnly=true)
    public ObjectNode device(String id){return r.get("dev:"+id);}
    @Transactional(readOnly=true)
    public List<ObjectNode> deviceLogs(String id){return r.list("log:"+id+":");}
    @Transactional(readOnly=true)
    public ObjectNode commandResult(String user,String id){return r.get("cmd:"+user+":"+id);}
    @Transactional(readOnly=true)
    public ObjectNode weatherSource(){return r.get("weatherSource");}
    public void applyWeather(ObjectNode source,ObjectNode report){
        lock();
        r.put("weatherSource",source);
        rooms.weather(report);
    }
    public void weatherFailure(){
        lock();
        var env=r.get("env");
        env.put("weatherError","实时天气更新失败，请检查网络和和风天气配置");
        r.put("env",env);
    }
    public void window(String id,boolean open){lock();rooms.window(id,open);}
    public ObjectNode environment(){return r.get("env");}
    @Transactional(readOnly=true)
    public List<ObjectNode> scenes(){return r.list("scene:");}
    @Transactional(readOnly=true)
    public ObjectNode sceneRun(String id){return r.get("run:"+id);}
    public ObjectNode state(){
        var s=r.object();for(String key:List.of("layout","catalog","env"))s.set(key,r.get(key));
        var active=r.get("activeScene");
        s.set("activeScene",active);
        if(active.has("runId"))s.set("activeRun",r.get("run:"+active.path("runId").asText()));
        var robots=s.putObject("robots");
        for(var robot:r.list("robot:"))robots.set(robot.path("furnitureId").asText(),robot);
        var placed=Robot.items(s.path("layout"));
        var single=placed.size()==1?robots.get(placed.get(0).path("id").asText()):null;
        s.set("robot",single!=null?single:r.object());
        s.set("energy",r.get("energy"));
        var settings=r.get("ratedWatts");
        var ratings=s.putObject("ratedWatts");
        var devices=r.list("dev:");
        for(var item:devices){
            String id=item.path("id").asText();
            ratings.put(id,Energy.rating(settings,id,item.path("type").asText()));
        }
        for(var item:placed){
            String id=item.path("id").asText();
            ratings.put(id,Energy.rating(settings,id,Robot.TYPE));
        }
        s.put("serverTime",now());s.set("devices",json.valueToTree(devices));s.set("scenes",json.valueToTree(r.list("scene:")));return s;
    }
    @Transactional(readOnly=true)
    public List<TemperatureSample> temperatureHistory(String id,int minutes){return temperature.history(id,minutes);}
    public void setRating(String id,JsonNode watts){
        lock();
        require(!r.get("dev:"+id).isEmpty() || Robot.items(r.get("layout")).stream()
            .anyMatch(item->id.equals(item.path("id").asText())),"设备不存在");
        double value=watts.asDouble();
        require(watts.isNumber() && value>=0 && value<=100000 && value*10==Math.rint(value*10),
            "参考功率应为 0～100000 W，最多一位小数");
        r.put("ratedWatts",r.get("ratedWatts").put(id,value));
    }
    public ObjectNode layout(ObjectNode plan){
        lock();var old=r.get("layout");int v=old.path("version").asInt();
        if(plan.path("version").asInt()!=v)throw new ResponseStatusException(HttpStatus.CONFLICT,"图纸已被修改，请重新加载");
        var catalog=r.get("catalog");
        Layout.validate(plan,catalog);
        Layout.validateNewRooms(old,plan);
        Layout.validateRoomAdjustments(old,plan);
        Map<String,JsonNode> furniture=new HashMap<>();
        for(var item:plan.path("furniture"))furniture.put(item.path("id").asText(),item);
        for(var scene:r.list("scene:"))for(var action:scene.path("actions")){
            var item=furniture.get(action.path("deviceId").asText());
            require(item!=null,"请先移除场景「"+scene.path("name").asText()+"」中的设备引用");
            String type=item.path("type").asText();
            require(action.path("smart").asBoolean()?Automation.supports(catalog.path(type)):
                action.path("adaptive").asBoolean()?type.equals("airConditioner"):
                allowed(catalog.path(type).path("capabilities").get(action.path("capability").asText()),action.get("value")),
                "物品的新类型不支持场景「"+scene.path("name").asText()+"」的动作");
        }
        boolean geometryChanged=!RobotGeometry.matches(old,plan,catalog);
        var settings=r.get("ratedWatts");
        for(var item:old.path("furniture")){
            String id=item.path("id").asText();
            if(!furniture.containsKey(id)||!item.path("type").equals(furniture.get(id).path("type")))settings.remove(id);
        }
        r.put("ratedWatts",settings);
        reconcileRobots(old,plan,geometryChanged);
        plan.put("version",v+1);r.put("layout",plan);c.sync(plan);rooms.sync(plan);return plan;
    }
    private void reconcileRobots(ObjectNode before,ObjectNode after,boolean geometryChanged){
        Map<String,JsonNode> positions=new HashMap<>();
        for(var item:Robot.items(after))positions.put(item.path("id").asText(),item);
        for(var old:Robot.items(before)){
            String id=old.path("id").asText();
            var next=positions.get(id);
            if(next==null)r.remove("robot:"+id);
            else if(geometryChanged||!Robot.sameOrigin(old,next))invalidateRobotRoute(r.get("robot:"+id));
        }
    }
    private void invalidateRobotRoutes(){
        for(var robot:r.list("robot:"))invalidateRobotRoute(robot);
    }
    private void invalidateRobotRoute(ObjectNode robot){
        if(!robot.has("route")||robot.path("routeStale").asBoolean())return;
        robot.put("routeStale",true);
        if(isMoving(robot)){
            robot.put("status","已暂停").put("reason","户型、门或障碍物位置已改变，请按新布局重新规划清扫路线。");
        }
        r.put("robot:"+robot.path("furnitureId").asText(),robot);
    }
    public ObjectNode command(String user,String id,ObjectNode in){lock();return c.execute(user,id,in,true);}
    public ObjectNode simulate(String id,ObjectNode input){
        lock();var d=r.get("dev:"+id);require(!d.isEmpty(),"设备不存在");
        require(Set.of("正常","失败","超时").contains(input.path("fault").asText())&&input.path("online").isBoolean(),"模拟参数无效");
        d.set("fault",input.get("fault"));d.set("online",input.get("online"));r.put("dev:"+id,d);return d;
    }
    public ObjectNode environment(ObjectNode env){
        lock();return rooms.configure(env);
    }
    @Transactional(readOnly=true)
    public List<edu.home.models.RoomSample> roomHistory(String id,int minutes){
        return rooms.history(id,minutes);
    }
    public ObjectNode scene(String id,ObjectNode scene){
        lock();
        var wholeHome=scene.path("allLightsAndAirConditionersOff");
        require(wholeHome.isMissingNode()||wholeHome.isBoolean(),"全屋关闭设置无效");
        require(id.matches("[a-zA-Z0-9_-]{1,64}")&&!scene.path("name").asText().isBlank()&&scene.path("actions").isArray()
            &&(!scene.path("actions").isEmpty()||wholeHome.asBoolean()),"场景配置不完整");
        if(id.equals("away")&&wholeHome.isMissingNode())scene.put("allLightsAndAirConditionersOff",false);
        if(scene.has("minIndoor"))Layout.number(scene,"minIndoor",-40,60);
        Set<String> seen=new HashSet<>(),smart=new HashSet<>();
        var catalog=r.get("catalog");
        for(var a:scene.get("actions")){
            var d=r.get("dev:"+a.path("deviceId").asText());require(!d.isEmpty(),"场景引用未知设备");
            String device=d.path("id").asText();
            require(!a.has("smart")||a.get("smart").isBoolean(),"智能调节选项无效");
            require(!smart.contains(device),"同一设备不能同时使用智能调节和其他动作");
            if(a.path("smart").asBoolean()){
                require(!seen.contains(device)&&!a.path("adaptive").asBoolean()&&!wholeHome.asBoolean(),
                    "同一设备不能同时使用智能调节和其他动作或全屋关闭");
                require(Automation.supports(catalog.path(d.path("type").asText())),"该设备不支持智能调节");
                smart.add(device);
            }else if(a.path("adaptive").asBoolean())require(d.path("type").asText().equals("airConditioner"),"调温需要空调");
            else require(allowed(d.path("capabilities").get(a.path("capability").asText()),a.get("value")),"动作参数无效");
            seen.add(device);
            if(a.has("delay"))Layout.number(a,"delay",0,300);
        }
        scene.put("id",id);r.put("scene:"+id,scene);return scene;
    }
    public ObjectNode run(String user,ObjectNode input,boolean preview){
        lock();String sceneId=input.path("sceneId").asText();var scene=r.get("scene:"+sceneId);
        require(scene.path("enabled").asBoolean(),"场景未启用");
        String request=input.path("requestId").asText();require(request.matches("[a-zA-Z0-9_-]{1,64}"),"请求编号无效");
        String id=user+"-"+request;var existing=r.get("run:"+id);
        if(!preview&&!existing.isEmpty()){require(existing.path("sceneId").asText().equals(sceneId),"请求编号冲突");return existing;}
        var run=r.object().put("id",id).put("sceneId",sceneId).put("status","RUNNING");run.set("steps",strategy.preview(scene,r.get("env")));
        if(!preview)strategy.start(run.put("startedAt",now()),scene);
        return run;
    }
    public void releaseScene(String runId){
        lock();
        require(r.get("activeScene").path("runId").asText().equals(runId),"场景已切换，请刷新");
        strategy.release();
    }
    public ObjectNode retry(String id,int index){
        lock();var run=r.get("run:"+id);var steps=run.path("steps");
        require(r.get("activeScene").path("runId").asText().equals(id),"场景已退出，请重新执行");
        require(index>=0&&index<steps.size(),"动作不存在");var step=(ObjectNode)steps.get(index);
        require(Set.of("FAILED","TIMEOUT").contains(step.path("status").asText()),"只有失败或超时动作可重试");
        step.put("status","PENDING").put("due",now());step.remove("reason");run.put("status","RUNNING");strategy.advance(run);return run;
    }
    public ObjectNode clearRobotTrail(String id){
        lock();
        require(!id.isBlank()&&Robot.item(r.get("layout"),id)!=null,"扫地机器人不存在");
        String key="robot:"+id;
        var current=r.get(key);
        require(Set.of("已完成","已归位").contains(current.path("status").asText())&&!current.path("routeStale").asBoolean(),
            "请在清扫完成或归位后清除轨迹");
        current.remove("cleanedTrail");
        current.put("trailCleared",true);
        r.put(key,current);
        return current;
    }
    private Set<String> targetRooms(ObjectNode in){
        Set<String> ids=new LinkedHashSet<>();
        if(in.has("roomIds")){
            require(in.path("roomIds").isArray()&&!in.path("roomIds").isEmpty()&&!in.path("allRooms").asBoolean(),"请选择清扫房间或全屋");
            for(var id:in.path("roomIds"))require(id.isTextual()&&ids.add(id.asText()),"清扫房间无效或重复");
        }
        return ids;
    }
    public ObjectNode robot(ObjectNode in){
        lock();var layout=r.get("layout");
        var point=Robot.item(layout,in.path("furnitureId").asText());
        require(point!=null,"请先放置并保存要操作的扫地机器人");
        String key="robot:"+point.path("id").asText();
        var current=r.get(key);
        long time=now();
        if(isMoving(current)){
            updatePosition(current,time);
            r.put(key,current);
        }
        String status=current.path("status").asText();
        boolean paused=Set.of("已暂停","已停止").contains(status)&&!current.path("routeStale").asBoolean();
        if(in.path("dock").asBoolean()){
            if(status.equals("归位中")||status.equals("已归位"))return current;
            require(paused||status.equals("清扫中"),"当前没有需要归位的清扫任务");
            Robot.prepareReturn(current);
            current.put("status","归位中").put("motionAt",time).put("speed",-4);
            updatePosition(current,time);
            r.put(key,current);
            return current;
        }
        if(in.path("stop").asBoolean()){
            if(status.equals("清扫中")){
                current.put("status","已暂停").put("speed",0);
                r.put(key,current);
            }
            return current;
        }
        var targets=targetRooms(in);
        if(!targets.isEmpty()&&(paused||isMoving(current)))
            require(targets.equals(targetRooms(current)),"当前任务尚未结束，请先归位再切换清扫范围");
        if(isMoving(current))return current;
        if(paused){
            current.put("status","清扫中").put("motionAt",time).put("speed",2);
            r.put(key,current);
            return current;
        }
        boolean allRooms=in.path("allRooms").asBoolean();
        var route=Robot.route(layout,allRooms||!targets.isEmpty(),r.get("catalog"),point,targets);
        var check=robotCheck(layout,route,allRooms,targets);
        require(check.path("ready").asBoolean(),check.path("message").asText());
        var robot=r.object().put("roomId",point.path("roomId").asText()).put("furnitureId",point.path("id").asText())
            .put("allRooms",allRooms).put("status","清扫中").put("index",0).put("battery",100)
            .put("cursor",0.0).put("motionAt",time).put("speed",2);
        robot.put("startedAt",time);
        if(current.has("history"))robot.set("history",current.get("history"));
        if(!targets.isEmpty())robot.set("roomIds",json.valueToTree(targets));
        robot.set("route",json.valueToTree(route.points()));
        robot.set("reachableRooms",check.get("reachableRooms"));
        robot.set("unreachableRooms",check.get("unreachableRooms"));
        r.put(key,robot);
        return robot;
    }
    public ObjectNode checkRobot(ObjectNode input){
        var catalog=r.get("catalog");
        var plan=r.get("layout");
        if(input.has("layout")){
            require(input.get("layout").isObject(),"图纸无效");
            var candidate=(ObjectNode)input.get("layout");
            Layout.validate(candidate,catalog);
            Layout.validateNewRooms(plan,candidate);
            Layout.validateRoomAdjustments(plan,candidate);
            plan=candidate;
        }
        boolean allRooms=input.path("allRooms").asBoolean();
        try{
            var targets=targetRooms(input);
            var route=Robot.route(plan,allRooms||!targets.isEmpty(),catalog,Robot.item(plan,input.path("furnitureId").asText()),targets);
            return robotCheck(plan,route,allRooms,targets);
        }catch(ResponseStatusException e){
            return r.object().put("ready",false).put("message",e.getReason());
        }
    }
    private ObjectNode robotCheck(ObjectNode plan,Robot.Route route,boolean allRooms,Set<String> targets){
        var result=r.object();
        result.set("reachableRooms",json.valueToTree(route.reachedRooms()));
        var unreachable=result.putArray("unreachableRooms");
        var names=new ArrayList<String>();
        for(var room:plan.path("rooms")){
            String id=room.path("id").asText();
            if((!allRooms&&!targets.contains(id))||route.reachedRooms().contains(id))continue;
            unreachable.add(id);
            names.add(room.path("name").asText());
        }
        result.put("ready",names.isEmpty());
        if(!names.isEmpty())result.put("message","无法到达 "+String.join("、",names)+"。请补齐连接门并清理门口障碍物。");
        return result;
    }
    public ObjectNode catalog(String id,ObjectNode t,boolean editing){
        lock();var catalog=r.get("catalog");
        require(id.matches("[a-zA-Z][a-zA-Z0-9_-]{0,40}")&&!t.path("name").asText().isBlank(),"模板名称或标识无效");
        require(editing==catalog.has(id),editing?"模板不存在":"模板标识已存在");
        require(Set.of("设备","家具").contains(t.path("category").asText())&&t.path("capabilities").isObject(),"模板类别或能力无效");
        if(Robot.TYPE.equals(id))require(t.path("category").asText().equals("设备")&&t.path("capabilities").isEmpty(),"扫地机器人是独立的清扫模型");
        Layout.number(t,"width",10,180);Layout.number(t,"height",10,180);
        t.path("capabilities").fields().forEachRemaining(e->{
            var v=e.getValue();
            require(v.isArray()&&!v.isEmpty(),"能力范围不能为空");
            var first=v.get(0);
            if(first.isNumber())require(v.size()==2&&v.get(1).isNumber()&&first.asDouble()<=v.get(1).asDouble(),"请输入递增的数值范围");
            else for(var option:v)require((first.isBoolean()&&option.isBoolean())||(first.isTextual()&&option.isTextual()&&!option.asText().isBlank()),"枚举值类型必须一致");
        });
        var layout=r.get("layout");
        if(editing)for(var item:layout.path("furniture"))if(id.equals(item.path("type").asText())){
            var old=catalog.path(id);
            require(t.path("capabilities").equals(old.path("capabilities")),"已有实例使用该模板，请复制为新模板后调整能力");
            if((RobotGeometry.obstacle(id,t)||RobotGeometry.obstacle(id,old))
                &&(!t.path("category").equals(old.path("category"))||!t.path("width").equals(old.path("width"))
                ||!t.path("height").equals(old.path("height"))))invalidateRobotRoutes();
            break;
        }
        catalog.set(id,t);r.put("catalog",catalog);if(editing)c.sync(layout);return catalog;
    }
    public void deleteType(String id){
        lock();var catalog=r.get("catalog");require(catalog.has(id),"模板不存在");
        require(!Robot.TYPE.equals(id),"扫地机器人是内置设备");
        for(var item:r.get("layout").path("furniture"))require(!id.equals(item.path("type").asText()),"仍有物品使用该模板");
        catalog.remove(id);r.put("catalog",catalog);
    }
    private final Energy energy=new Energy();
    @Scheduled(fixedDelay=1000) public void tick(){
        lock();for(var run:r.list("run:"))if(run.path("status").asText().equals("RUNNING"))strategy.advance(run);
        for(var robot:r.list("robot:"))advanceRobot(robot);
        long time=now();
        timers.advance(this,time);
        boolean sampled=rooms.tick(time);
        if(sampled)automation.advance(time);
        temperature.sample(time,sampled);
        energy.sample(r,time);
    }
    private static boolean isMoving(ObjectNode robot){
        return Set.of("清扫中","归位中").contains(robot.path("status").asText());
    }
    private void updatePosition(ObjectNode robot,long time){
        boolean returning=robot.path("status").asText().equals("归位中");
        int last=robot.path("route").size()-1;
        double cursor=robot.path("cursor").asDouble(robot.path("index").asInt());
        int speed=robot.path("speed").asInt(2);
        // Ignore time spent offline between server restarts.
        long elapsed=Math.max(0,Math.min(2500,time-robot.path("motionAt").asLong(time)));
        cursor=Math.max(0,Math.min(last,cursor+elapsed*speed/1000.0));
        robot.put("cursor",cursor).put("index",(int)cursor).put("motionAt",time).put("speed",speed);
        if(!returning)robot.put("battery",100-(int)(30*cursor/Math.max(1,last)));
        if(returning && cursor==0)robot.put("status","已归位").put("speed",0).put("trailCleared",robot.path("cleanedTrail").size()<2);
        if(!returning && cursor==last){
            robot.put("status","已完成").put("speed",0);
            var history=robot.withArray("history");
            var row=history.addObject().put("finishedAt",time).put("startedAt",robot.path("startedAt").asLong(time));
            if(robot.has("roomIds"))row.set("roomIds",robot.get("roomIds"));
            else if(!robot.path("allRooms").asBoolean())row.putArray("roomIds").add(robot.path("roomId").asText());
            if(history.size()>10)history.remove(0);
        }
    }
    private void advanceRobot(ObjectNode robot){
        if(!isMoving(robot))return;
        if(robot.path("allRooms").asBoolean()&&!robot.path("unreachableRooms").isEmpty()){
            robot.put("status","已暂停").put("routeStale",true).put("reason","全屋清扫还有房间无法到达，请修正布局后重新规划。");
        }else updatePosition(robot,now());
        r.put("robot:"+robot.path("furnitureId").asText(),robot);
    }
}
