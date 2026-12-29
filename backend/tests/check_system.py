"""Run against an isolated on-disk database. Requires a built backend jar and Java."""
from contextlib import contextmanager
from copy import deepcopy
from http.cookiejar import CookieJar
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import HTTPError, URLError
from urllib.request import build_opener, HTTPCookieProcessor, ProxyHandler, Request
import json
import csv
import io
import os
import socket
import subprocess
import time
import uuid

JAR = Path(__file__).resolve().parents[1] / "target/smart-home-1.0.jar"
PASSWORD = uuid.uuid4().hex

def client():
    return build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar()))

def call(session, path, method="GET", body=None, expected=200):
    request = Request(base + path, method=method, headers={"Content-Type": "application/json"},
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = session.open(request, timeout=5)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        assert response.status == expected, (path, response.status, data.decode())
        return json.loads(data) if data else None

@contextmanager
def server(directory, port):
    env = dict(os.environ, SMART_HOME_ADMIN_PASSWORD=PASSWORD, SMART_HOME_MEMBER_PASSWORD=PASSWORD)
    with open(Path(directory) / "server.log", "ab") as log:
        java_bin = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
        proc = subprocess.Popen([java_bin, "-jar", str(JAR), f"--server.port={port}",
            "--spring.datasource.url=jdbc:h2:file:./testdb;MODE=MySQL;WRITE_DELAY=0", "--spring.datasource.username=sa",
            "--spring.datasource.password="], cwd=directory, env=env, stdout=log, stderr=log)
        try:
            for _ in range(100):
                try:
                    call(client(), "/session", expected=401)
                    break
                except URLError:
                    if proc.poll() is not None: raise RuntimeError("Test server stopped")
                    time.sleep(.15)
            else: raise RuntimeError("Test server readiness timed out")
            yield
        finally:
            proc.terminate()
            proc.wait(timeout=20)

def login(role):
    session = client()
    call(session, "/session", "POST", {"username":role, "password":PASSWORD})
    return session

def upload(session, filename, content, dry_run, expected=200, version=None):
    boundary = uuid.uuid4().hex
    payload = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"'
               f'\r\nContent-Type: application/octet-stream\r\n\r\n{content}\r\n--{boundary}--\r\n').encode()
    query = f"dryRun={str(dry_run).lower()}"
    if version is not None:
        query += f"&version={version}"
    request = Request(f"{base}/furniture/import?{query}", data=payload,
                      headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    try:
        response = session.open(request, timeout=5)
    except HTTPError as error:
        response = error
    with response:
        data = json.load(response)
        assert response.status == expected, (response.status, data)
        return data

def check_inventory(admin, member):
    template = call(admin, "/furniture-types")["table"]
    template["name"] = "折叠边桌"
    call(member, "/furniture-types/foldingTable", "POST", template, 403)
    call(admin, "/furniture-types/foldingTable", "POST", template)
    template["name"] = "可折叠书桌"
    call(admin, "/furniture-types/foldingTable", "PUT", template)
    assert call(member, "/furniture-types")["foldingTable"]["name"] == template["name"]
    call(admin, "/furniture-types/foldingTable", "DELETE", expected=204)
    call(admin, "/furniture-types/table", "DELETE", expected=400)
    item = dict(id="test-table", name='书桌,"A"', roomId="living", type="table", x=60, y=70)
    call(member, "/furniture", "POST", item, 403)
    assert call(admin, "/furniture", "POST", item) == item
    call(admin, "/furniture/test-table", "PUT", {"x":75})
    assert call(member, "/furniture/test-table")["x"] == 75
    exported = call(member, "/furniture/export?roomId=living&keyword=test-no-match")
    assert exported == []
    with member.open(base+"/furniture/export?format=CSV&roomId=living") as response:
        rows = list(csv.DictReader(io.StringIO(response.read().decode())))
    row = next(r for r in rows if r["id"] == item["id"])
    assert row["name"] == item["name"] and float(row["x"]) == 75
    call(admin, "/furniture/test-table", "DELETE", expected=204)
    buffer = io.StringIO()
    writer = csv.DictWriter(buffer, fieldnames=row.keys())
    writer.writeheader()
    writer.writerow(row)
    assert upload(admin, "a.csv", buffer.getvalue(), True)["count"] == 1
    call(admin, "/furniture/test-table", expected=404)
    upload(admin, "a.csv", buffer.getvalue(), False)
    upload(admin, "a.csv", buffer.getvalue(), False, 400)
    valid = dict(item, id="import-json")
    invalid = dict(item, id="bad-json", roomId="missing")
    upload(admin, "a.json", json.dumps([valid,invalid]), False, 400)
    call(admin, "/furniture/import-json", expected=404)
    upload(admin, "a.json", json.dumps([valid]), False)
    assert call(member, "/furniture/import-json")["name"] == item["name"]

def check_curtain_import(admin, member):
    seeded = call(member, "/furniture/export?roomId=bedroom")
    assert next(item["windowId"] for item in seeded if item["id"] == "curtain-bedroom") == "sample-window-bedroom"
    plan = call(admin, "/floorplan")
    plan["windows"] = [dict(id="test-window-living", roomId="living", side="north", offset=160, width=70),
                       dict(id="test-window-bedroom", roomId="bedroom", side="north", offset=110, width=70)]
    call(admin, "/floorplan", "PUT", plan)
    item = dict(id="import-curtain", type="curtain", roomId="living", x=160, y=4, windowId="test-window-living")
    for window, room, message in [("missing-window", "living", "不存在"),
                                  ("test-window-bedroom", "living", "同一房间"),
                                  ("test-window-bedroom", "bedroom", "已绑定")]:
        for dry_run in (True, False):
            result = upload(admin, "curtain.json", json.dumps([dict(item, windowId=window, roomId=room)]), dry_run, 400)
            assert result["message"].startswith("导入第 1 行失败：") and "BAD_REQUEST" not in result["message"]
            assert message in result["message"]
    duplicated = json.dumps([item, dict(item, id="another-curtain")])
    assert "第 2 行" in upload(admin, "curtain.json", duplicated, False, 400)["message"]
    call(admin, "/furniture/import-curtain", expected=404)

    data = json.dumps([item])
    preview = upload(admin, "curtain.json", data, True)
    plan = call(admin, "/floorplan")
    call(admin, "/floorplan", "PUT", plan)
    upload(admin, "curtain.json", data, False, 409, version=preview["version"])
    call(admin, "/furniture/import-curtain", expected=404)
    upload(admin, "curtain.json", data, False)
    with member.open(base + "/furniture/export?format=CSV&roomId=living") as response:
        rows = list(csv.DictReader(io.StringIO(response.read().decode())))
    row = next(row for row in rows if row["id"] == item["id"])
    assert row["windowId"] == item["windowId"]
    call(admin, "/furniture/import-curtain", "DELETE", expected=204)
    buffer = io.StringIO()
    writer = csv.DictWriter(buffer, fieldnames=row.keys())
    writer.writeheader()
    writer.writerow(row)
    preview = upload(admin, "curtain.csv", buffer.getvalue(), True)
    upload(admin, "curtain.csv", buffer.getvalue(), False, version=preview["version"])
    assert call(member, "/furniture/import-curtain")["windowId"] == item["windowId"]
    call(admin, "/furniture/import-curtain", "DELETE", expected=204)
    plan = call(admin, "/floorplan")
    del plan["windows"]
    call(admin, "/floorplan", "PUT", plan)

def check_away(admin, member):
    call(admin, "/furniture", "POST", dict(id="away-fridge", type="refrigerator", roomId="kitchen", x=40, y=40))
    for device in ("light-living", "light-study", "deskLight", "ac-living"):
        call(member, f"/devices/{device}/commands", "POST", dict(requestId="power-on-"+device, capability="power", value=True))
    request = dict(sceneId="away", requestId="whole-home-away")
    preview = call(member, "/scenes/preview", "POST", request)
    assert {step["deviceId"] for step in preview["steps"]} == {"light-living", "light-study", "deskLight", "ac-living"}
    result = call(member, "/scenes", "POST", request)
    assert result["status"] == "COMPLETED" and all(step["status"] == "SUCCEEDED" for step in result["steps"])
    for step in result["steps"]:
        assert not call(member, f'/devices/{step["deviceId"]}/state')["state"]["power"]
    assert call(member, "/devices/away-fridge/state")["state"]["power"]
    call(admin, "/furniture/away-fridge", "DELETE", expected=204)

def check_robot_doors(admin, member):
    endpoint = dict(roomId="office", allRooms=True)
    plan = call(admin, "/floorplan")
    call(member, "/robot", "POST", endpoint, 400)
    plan["furniture"].append(dict(id="test-cleaner",type="cleaningRobot",roomId="office",x=70,y=60))
    plan["rooms"].append(dict(id="hall", name="走廊", x=580, y=150, width=140, height=100))
    plan["walls"] = [dict(x1=580, y1=150, x2=720, y2=150, thickness=6)]
    plan = call(admin, "/floorplan", "PUT", plan)
    check = call(member, "/robot/check", "POST", endpoint)
    assert not check["ready"] and check["reachableRooms"] == ["office"] and "hall" in check["unreachableRooms"]
    call(member, "/robot", "POST", endpoint, 400)
    assert not call(member, "/workspace")["robot"]
    disconnected = call(member, "/robot", "POST", dict(roomId="office"))

    door = dict(id="office-hall", roomA="office", roomB="hall", x=650, y=150)
    connections = [door] + [dict(id=f"door-{a}-{b}",roomA=a,roomB=b,x=x,y=y) for a,b,x,y in [
        ("living","bedroom",360,145), ("living","kitchen",100,225),
        ("living","dining",240,225), ("bedroom","study",410,185), ("bedroom","office",580,120)]]
    call(admin, "/floorplan", "PUT", dict(plan, doors=[dict(door, y=151)]), 400)
    draft = dict(plan, doors=connections)
    call(member, "/robot/check", "POST", dict(endpoint,layout=draft),403)
    assert call(admin, "/robot/check", "POST", dict(endpoint,layout=draft))["ready"]
    assert not call(member, "/robot/check", "POST", endpoint)["ready"]
    plan = call(admin, "/floorplan", "PUT", draft)
    paused = call(member, "/workspace")["robot"]
    assert paused["status"] == "已暂停" and paused["routeStale"] and paused["reason"]
    assert paused["route"] == disconnected["route"]

    connected = call(member, "/robot", "POST", endpoint)
    assert set(connected["reachableRooms"]) == {room["id"] for room in plan["rooms"]}
    crosses = [(a, b) for a, b in zip(connected["route"], connected["route"][1:])
               if min(a["x"],b["x"])>580 and min(a["y"],b["y"]) < 150 < max(a["y"],b["y"])]
    assert crosses and all(a["x"] == b["x"] == door["x"] for a, b in crosses), crosses
    next(r for r in plan["rooms"] if r["id"] == "hall")["name"] = "过道"
    plan = call(admin, "/floorplan", "PUT", plan)
    assert call(member, "/workspace")["robot"]["status"] == "清扫中"

    plan["furniture"].append(dict(id="hall-obstacle", type="table", roomId="hall", x=70, y=12))
    plan = call(admin, "/floorplan", "PUT", plan)
    assert call(member, "/workspace")["robot"]["status"] == "已暂停"
    blocked = call(member, "/robot/check", "POST", endpoint)
    assert not blocked["ready"] and blocked["unreachableRooms"] == ["hall"]
    call(member, "/robot", "POST", endpoint, 400)
    assert call(member, "/workspace")["robot"]["status"] == "已暂停"
    single = call(member, "/robot", "POST", dict(roomId="office"))
    assert single["reachableRooms"] == ["office"] and single["unreachableRooms"] == []
    detached = deepcopy(plan)
    detached["doors"].clear()
    next(r for r in detached["rooms"] if r["id"] == "hall").update(x=600, y=160)
    rejected = call(admin, "/floorplan", "PUT", detached, 400)
    assert "分隔" in rejected["message"]
    assert call(admin, "/floorplan") == plan
    assert call(member, "/workspace")["robot"]["status"] == "清扫中"
    plan["furniture"].pop()
    plan["doors"].clear()
    next(r for r in plan["rooms"] if r["id"] == "hall")["y"] += 10
    call(admin, "/floorplan", "PUT", plan)
    frozen = call(member, "/workspace")["robot"]
    time.sleep(1.2)
    assert frozen["status"] == "已暂停" and frozen == call(member, "/workspace")["robot"]

def checks():
    admin, member = login("admin"), login("member")
    check_inventory(admin, member)
    check_curtain_import(admin, member)
    state = call(admin, "/workspace")
    plan = state["layout"]
    call(member, "/floorplan", "PUT", plan, 403)
    edited = deepcopy(plan)
    detached=dict(id="office",name="书房",x=600,y=40,width=140,height=110,tone="new")
    call(admin, "/rooms", "POST", detached, 400)
    detached_plan=deepcopy(plan)
    detached_plan["rooms"].append(detached)
    call(admin, "/floorplan", "PUT", detached_plan, 400)
    edited["rooms"].append(dict(detached,x=580))
    edited["furniture"].append(dict(id="deskLight", name="书桌灯", type="light", roomId="office", x=50, y=50))
    saved = call(admin, "/floorplan", "PUT", edited)
    call(admin, "/floorplan", "PUT", plan, 409)
    resized = deepcopy(saved)
    next(r for r in resized["rooms"] if r["id"] == "bedroom")["width"] = 195
    rejected = call(admin, "/floorplan", "PUT", resized, 400)
    assert "分隔" in rejected["message"]
    assert call(admin, "/floorplan") == saved
    check_away(admin, member)
    check_robot_doors(admin, member)
    cmd = {"requestId":"same-request","capability":"power","value":True}
    send = lambda payload: call(member, "/devices/deskLight/commands", "POST", payload)
    prior_logs = len(call(member,"/devices/deskLight/state-logs"))
    first = send(cmd)
    assert first == send(cmd) and first["status"] == "SUCCEEDED"
    assert len(call(member,"/devices/deskLight/state-logs")) == prior_logs + 1
    call(member, "/devices/deskLight/commands","POST",dict(cmd,value=False),409)
    for fault, status in [("超时","TIMEOUT"),("失败","FAILED")]:
        call(admin,"/devices/deskLight/simulator","PUT",dict(online=True,fault=fault))
        assert send(dict(cmd,requestId=uuid.uuid4().hex,value=False))["status"] == status
        assert call(admin,"/devices/deskLight/state")["state"]["power"]
    call(admin,"/devices/deskLight/simulator","PUT",dict(online=True,fault="正常"))
    run = {"requestId":"run-a","sceneId":"home"}
    preview=call(member,"/scenes/preview","POST",run)
    assert any(s["value"] == 26 and s.get("reason") for s in preview["steps"])
    executed=call(member,"/scenes","POST",run)
    assert executed["status"] == "COMPLETED" and executed == call(member,"/scenes","POST",run)
    call(admin,"/scenes/slow","PUT",dict(name="延时测试",enabled=True,actions=[dict(deviceId="deskLight",capability="power",value=False,delay=1)]))
    delayed=call(member,"/scenes","POST",dict(sceneId="slow",requestId="delayed"))
    assert delayed["status"] == "RUNNING"
    robot=call(member,"/robot","POST",dict(roomId="office"))
    assert len(robot["route"])>2
    env=dict(state["env"],auto=True,lux=0,occupied=True)
    call(admin,"/env/latest","PUT",env)
    time.sleep(7)
    current=call(admin,"/workspace")
    assert current["robot"]["index"]>0
    assert current["devices"] and call(member,"/scene-runs/"+delayed["id"])["status"]=="COMPLETED"
    assert not call(member,"/devices/deskLight/state")["state"]["power"], "manual override lost"
    plan = call(admin, "/floorplan")
    point = dict(roomId="living",x=262.5,y=168.25)
    next(item for item in plan["furniture"] if item["id"]=="test-cleaner").update(point)
    blocked=deepcopy(plan)
    next(item for item in blocked["furniture"] if item["id"]=="test-cleaner").update(x=58,y=93)
    assert not call(admin,"/robot/check","POST",dict(layout=blocked,allRooms=False))["ready"]
    plan=call(admin,"/floorplan","PUT",plan)
    assert call(member,"/robot/check","POST",dict(allRooms=False))["ready"]
    started=call(member,"/robot","POST",dict(allRooms=False))
    assert started["route"][0]==dict(x=302.5,y=203.25)
    time.sleep(0.65)
    paused=call(member,"/robot","POST",dict(stop=True))
    assert paused["status"]=="已暂停" and paused["cursor"]>0
    time.sleep(1.1)
    assert call(admin,"/workspace")["robot"]==paused
    resumed=call(member,"/robot","POST",dict(allRooms=False))
    assert resumed["status"]=="清扫中"
    assert all(resumed[k]==paused[k] for k in ("cursor","route","battery","index"))
    time.sleep(.2)
    returning=call(member,"/robot","POST",dict(dock=True))
    assert returning["status"]=="归位中" and returning["speed"]<0
    for _ in range(25):
        docked=call(admin,"/workspace")["robot"]
        if docked["status"]=="已归位":break
        time.sleep(.15)
    assert docked["status"]=="已归位" and docked["cursor"]==0 and docked["route"][0]==started["route"][0]
    assert not docked["trailCleared"] and docked["cleanedTrail"]==returning["cleanedTrail"]
    cleared=call(member,"/robot/"+docked["furnitureId"]+"/trail","DELETE")
    assert cleared["trailCleared"] and "cleanedTrail" not in cleared and cleared["status"]=="已归位"
    assert call(member,"/robot","POST",dict(allRooms=False))["cursor"]==0
    other=dict(id="another-cleaner",type="cleaningRobot",roomId="office",x=55,y=42)
    duplicate=dict(plan,furniture=plan["furniture"]+[other])
    assert "只能放置一台" in call(admin,"/floorplan","PUT",duplicate,400)["message"]
    call(admin,"/furniture","POST",other,400)
    for dry in (True,False):
        assert "只能放置一台" in upload(admin,"robot.json",json.dumps([other]),dry,400)["message"]
    assert call(admin,"/floorplan")==plan
    call(member,"/robot/test-cleaner/trail","DELETE",expected=400)
    assert call(member,"/workspace")["robot"]["status"]=="清扫中"
    call(admin,"/furniture/test-cleaner","PUT",dict(x=255))
    robots=call(member,"/workspace")["robots"]
    assert robots["test-cleaner"]["status"]=="已暂停"
    call(member,"/robot","POST",dict(furnitureId="test-cleaner",stop=True))
    call(member,"/robot/test-cleaner/trail","DELETE",expected=400)
    assert set(call(member,"/workspace")["robots"])=={"test-cleaner"}
    call(admin,"/furniture/test-cleaner","PUT",dict(x=262.5))
    call(admin,"/furniture","POST",dict(id="test-fridge",type="refrigerator",roomId="kitchen",x=55,y=55))
    for _ in range(24):
        samples=call(member,"/devices/test-fridge/temperature?minutes=10")
        if len(samples)>=2:break
        time.sleep(.5)
    assert len(samples)>=2 and samples[-1]["actual"]<samples[0]["actual"] and samples[-1]["target"]==4
    assert call(member,"/devices/ac-living/temperature?minutes=60")
    plan=call(admin,"/floorplan")
    plan["rooms"].append(dict(id="west-room",name="西侧房间",x=-110,y=35,width=150,height=110))
    plan["rooms"].append(dict(id="east-room",name="东侧房间",x=720,y=40,width=160,height=110))
    plan["walls"].append(dict(x1=-110,y1=35,x2=-110,y2=135,thickness=4))
    rejected = call(admin, "/floorplan", "PUT", dict(plan,entrance=dict(roomId="bedroom",side="east",offset=60)),400)
    assert "外墙" in rejected["message"]
    entrance = dict(roomId="east-room",side="east",offset=55)
    window=dict(id="window-west",roomId="west-room",side="north",offset=70,width=55)
    call(admin, "/floorplan", "PUT", dict(plan,entrance=entrance,windows=[dict(window,**entrance)]),400)
    call(admin, "/floorplan", "PUT", dict(plan,windows=[dict(window,roomId="bedroom",side="east",offset=60)]),400)
    expanded = call(admin, "/floorplan", "PUT", dict(plan,entrance=entrance,windows=[window]))
    assert expanded["entrance"]==entrance and expanded["doors"]==plan["doors"]
    assert call(member,"/floorplan")==expanded
    call(member,"/session","DELETE",expected=204)
    call(member,"/devices",expected=401)

if __name__ == "__main__":
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    base=f"http://127.0.0.1:{port}/api"
    with TemporaryDirectory() as directory:
        with server(directory,port): checks()
        with server(directory,port):
            workspace=call(login("admin"),"/workspace")
            plan=workspace["layout"]
            assert any(r["id"]=="office" for r in plan["rooms"])
            assert any(r["x"]<0 for r in plan["rooms"]) and plan["entrance"]["roomId"]=="east-room"
            assert plan["windows"][0]["id"]=="window-west"
            assert len(workspace["catalog"])>=25
            robot=next(item for item in plan["furniture"] if item["type"]=="cleaningRobot")
            assert (robot["roomId"],robot["x"],robot["y"])==("living",262.5,168.25)
    print("PASS: inventory, templates, imports, roles, layout, doors, robot room crossing and pause, commands, scenes, restart")
