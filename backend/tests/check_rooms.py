"""Exercise room feedback and automation against a standalone temporary database."""
from pathlib import Path
import os, socket, time, uuid
from tempfile import TemporaryDirectory
import check_system as t

def check():
    admin,member=t.login("admin"),t.login("member")
    def get():return t.call(member,"/workspace")
    def setenv(room,**values):return t.call(admin,"/env/latest","PUT",dict(roomId=room,**values))
    def cmd(device,cap,value):
        out=t.call(member,f"/devices/{device}/commands","POST",dict(requestId=uuid.uuid4().hex,capability=cap,value=value))
        assert out["status"]=="SUCCEEDED",out
    def tick():
        before=get()["env"]["time"]
        for _ in range(40):
            time.sleep(.25)
            w=get()
            if w["env"]["time"]>before:return w["env"]["rooms"],{d["id"]:d["state"] for d in w["devices"]}
        raise AssertionError("no room samples")
    t.call(member,"/env/latest","PUT",dict(roomId="study",indoor=20),403)
    t.call(admin,"/env/latest","PUT",dict(roomId="missing",indoor=20),400)
    t.call(admin,"/env/latest","PUT",dict(roomId="study",humidity=110),400)
    setenv("living",indoor=35,humidity=65,outdoor=30,lux=150,sampling=True,auto=False)
    setenv("study",indoor=30,humidity=45,lux=300)
    setenv("bedroom",lux=400)
    cmd("curtain-bedroom","opening",100)
    cmd("ac-living","targetTemp",24)
    cmd("ac-living","mode","制冷")
    cmd("ac-living","power",True)
    cmd("light-living","power",True)
    rooms,states=tick()
    assert 24<rooms["living"]["indoor"]<35 and rooms["study"]["indoor"]==30
    assert rooms["study"]["lux"]==300 and rooms["living"]["lux"]>150
    assert rooms["bedroom"]["lux"]==400
    assert t.call(member,"/devices/ac-living/temperature?minutes=1")[-1]["actual"]==rooms["living"]["indoor"]
    assert t.call(member,"/env/rooms/living/history")[-1]["indoor"]==rooms["living"]["indoor"]
    print("PASS cooling, light, separate rooms, measured temperature, room history and permissions")
    cmd("curtain-bedroom","opening",0)
    cmd("ac-living","mode","制热")
    setenv("living",indoor=15)
    rooms,_=tick()
    assert 15<rooms["living"]["indoor"]<24 and rooms["bedroom"]["lux"]==40
    cmd("ac-living","mode","除湿")
    setenv("living",humidity=85)
    rooms,_=tick()
    assert rooms["living"]["humidity"]<85 and rooms["study"]["humidity"]==45
    cmd("ac-living","power",False)
    cmd("light-living","power",False)
    setenv("study",lux=20,occupied=True)
    setenv("living",auto=True,indoor=20,lux=20,occupied=True)
    rooms,states=tick()
    assert 20<rooms["living"]["indoor"]<30
    assert states["light-study"]["power"] and not states["light-living"]["power"]
    setenv("study",occupied=False)
    rooms,states=tick()
    assert not states["light-study"]["power"]
    print("PASS heating, curtains, dehumidification, outdoor drift, local occupancy and manual override")
    t.call(admin,"/furniture","POST",dict(id="study-ac",type="airConditioner",roomId="study",x=45,y=70))
    setenv("study",indoor=24,humidity=50,occupied=True)
    setenv("living",indoor=35,humidity=50,auto=False)
    actions=[dict(deviceId=id,adaptive=True,capability="power",value=True) for id in ["ac-living","study-ac"]]
    t.call(admin,"/scenes/two","PUT",dict(name="两间房",enabled=True,actions=actions))
    steps=t.call(member,"/scenes/preview","POST",dict(sceneId="two",requestId="two"))["steps"]
    assert [s["value"] for s in steps if s["capability"]=="power"]==[True,False]
    setenv("study",humidity=90,auto=True)
    tick()
    _,states=tick()
    assert states["study-ac"]["mode"]=="除湿" and states["study-ac"]["power"]
    plan=t.call(admin,"/floorplan")
    next(r for r in plan["rooms"] if r["id"]=="study")["name"]="新书房"
    before=get()["env"]["rooms"]["study"]
    t.call(admin,"/floorplan","PUT",plan)
    assert get()["env"]["rooms"]["study"]==before
    print("PASS per-room scene preview, high humidity auto mode, rename retention")

if __name__=="__main__":
    if "SMART_HOME_TEST_JAR" in os.environ:t.JAR=Path(os.environ["SMART_HOME_TEST_JAR"])
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    t.base=f"http://127.0.0.1:{port}/api"
    with TemporaryDirectory() as tmp:
        with t.server(tmp,port):check()
        with t.server(tmp,port):
            member=t.login("member")
            assert t.call(member,"/env/rooms/study/history")
            assert t.call(member,"/env/latest")["rooms"]["study"]["daylight"]==20
            print("PASS restart and persistent history")
