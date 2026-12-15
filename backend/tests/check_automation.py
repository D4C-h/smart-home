import os, socket, time
from pathlib import Path
from tempfile import TemporaryDirectory
import check_system as t

def check():
    admin,member=t.login("admin"),t.login("member")
    def get():return t.call(member,"/workspace")
    def edit(room,**params):return t.call(admin,"/env/latest","PUT",dict(roomId=room,**params))
    def tick():
        before=get()["env"]["time"]
        for _ in range(50):
            time.sleep(.2)
            w=get()
            if w["env"]["time"]>before:
                devices={d["id"]:d["state"] for d in w["devices"]}
                return devices["light-living"]["power"],devices["light-study"]["power"],devices["ac-living"]
        raise AssertionError("no samples")
    default=get()["env"]["rooms"]["living"]["automation"]
    rules=dict(default,lightOn=170,lightOff=280,coolOn=30,coolOff=25,heatOn=16,heatOff=21,dryOn=80,dryOff=65,delay=8)
    t.call(member,"/env/latest","PUT",dict(roomId="living",automation=rules),403)
    for invalid in [dict(lightOff=150),dict(coolOff=21),dict(dryOff=85),dict(delay=-1),dict(heating=1)]:
        t.call(admin,"/env/latest","PUT",dict(roomId="living",automation=dict(rules,**invalid)),400)
    edit("study",lux=10,automation=dict(default,lighting=False))
    edit("living",indoor=34,lux=150,humidity=65,automation=rules,auto=True,outdoor=24)
    light,study,ac=tick()
    assert light and not study and ac["mode"]=="制冷" and ac["power"] and ac["targetTemp"]==25
    light,_,_=tick()
    assert light
    edit("living",indoor=24,lux=300)
    light,_,ac=tick()
    assert not light and not ac["power"]
    print("PASS custom light on/off with natural light, independent switches, cooling and stop")
    edit("living",indoor=12)
    _,_,ac=tick()
    assert ac["power"] and ac["mode"]=="制热" and ac["targetTemp"]==21
    edit("living",indoor=23)
    _,_,ac=tick()
    assert not ac["power"]
    edit("living",humidity=94,indoor=39)
    _,_,ac=tick()
    assert ac["power"] and ac["mode"]=="除湿"
    edit("living",humidity=65,indoor=39)
    _,_,ac=tick()
    assert ac["mode"]=="制冷" and ac["power"]
    print("PASS heating/stop, humidity priority and exit into cooling")
    edit("living",occupied=False)
    _,_,ac=tick()
    assert ac["power"]
    _,_,ac=tick()
    assert not ac["power"]
    edit("living",automation=dict(rules,heating=False,cooling=False,drying=False),occupied=True,humidity=99,indoor=38)
    _,_,ac=tick()
    assert not ac["power"]
    print("PASS vacancy delay and disabled rules")

if __name__=="__main__":
    if "SMART_HOME_TEST_JAR" in os.environ:t.JAR=Path(os.environ["SMART_HOME_TEST_JAR"])
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    t.base=f"http://127.0.0.1:{port}/api"
    with TemporaryDirectory() as tmp:
        with t.server(tmp,port):check()
        with t.server(tmp,port):
            rooms=t.call(t.login("member"),"/env/latest")["rooms"]
            assert rooms["living"]["automation"]["lightOn"]==170 and not rooms["study"]["automation"]["lighting"]
            print("PASS persistence")
