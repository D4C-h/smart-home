"""Scene ownership, preview, transitions and per-device automation."""
import os, socket, time, uuid
from pathlib import Path
from tempfile import TemporaryDirectory
import check_system as t

def check():
    admin,member=t.login("admin"),t.login("member")
    def get():return t.call(member,"/workspace")
    def configure(**fields):t.call(admin,"/env/latest","PUT",dict(roomId="living",**fields))
    def save(name,actions,expected=200,**fields):
        t.call(admin,"/scenes/"+name,"PUT",dict(name=name,actions=actions,enabled=True,**fields),expected)
    def run(scene,preview=False):
        return t.call(member,"/scenes/preview" if preview else "/scenes","POST",dict(sceneId=scene,requestId=uuid.uuid4().hex))
    def power():return t.call(member,"/devices/light-living/state")["state"]["power"]
    def tick():
        before=get()["env"]["time"]
        for _ in range(45):
            time.sleep(.2)
            if get()["env"]["time"]>before:return
        raise AssertionError("sampling timeout")
    light=dict(deviceId="light-living",smart=True)
    fixed=dict(deviceId="light-living",capability="power",value=False)
    ac=dict(deviceId="ac-living",smart=True)
    save("bad",[fixed,light],400)
    save("invalid",[dict(deviceId="curtain-bedroom",smart=True)],400)
    save("mix",[fixed,ac])
    save("smart",[light])
    save("never",[light],minIndoor=60)
    configure(indoor=35,humidity=55,lux=10,auto=True,sampling=True,occupied=True)
    assert run("mix",True)["steps"][1]["smart"] and not get()["activeScene"]
    mixed=run("mix")
    assert mixed["status"]=="COMPLETED"
    assert get()["activeScene"]["devices"]=={"light-living":"fixed","ac-living":"smart"}
    assert t.call(member,"/devices/ac-living/state")["state"]["power"]
    tick()
    assert not power()
    run("never")
    assert get()["activeScene"]["runId"]==mixed["id"]
    assert run("smart",True)["steps"][0]["smart"] and not power()
    print("PASS preview, device validation, fixed override across samples, mixed actions, skipped scene")
    configure(auto=False)
    smart=run("smart")
    assert power()
    configure(lux=350)
    tick()
    assert not power() and not get()["env"]["auto"]
    t.call(member,"/scene-runs/"+smart["id"]+"/active","DELETE",expected=204)
    configure(lux=5)
    tick()
    assert not power() and not get()["activeScene"]
    save("later",[dict(fixed,value=True,delay=2)])
    pending=run("later")
    assert pending["status"]=="RUNNING"
    run("away")
    time.sleep(3)
    assert not power()
    assert t.call(member,"/scene-runs/"+pending["id"])["steps"][0]["status"]=="SKIPPED"
    configure(auto=True)
    tick()
    assert not power()
    print("PASS smart override with global off, release, cancellation, away protection")
    return get()["activeScene"]["runId"]

if __name__=="__main__":
    if "SMART_HOME_TEST_JAR" in os.environ:t.JAR=Path(os.environ["SMART_HOME_TEST_JAR"])
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    t.base=f"http://127.0.0.1:{port}/api"
    with TemporaryDirectory() as tmp:
        with t.server(tmp,port):active=check()
        with t.server(tmp,port):
            member=t.login("member")
            assert t.call(member,"/workspace")["activeScene"]["runId"]==active
            t.call(member,"/scene-runs/"+active+"/active","DELETE",expected=204)
            assert not t.call(member,"/workspace")["activeScene"]
            print("PASS restart and return to daily mode")
