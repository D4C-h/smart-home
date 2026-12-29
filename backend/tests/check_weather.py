"""Exercise shared weather, independent window state and rain protection in an isolated home."""
import os
import socket
from datetime import datetime, timedelta, timezone
from tempfile import TemporaryDirectory
import check_system as t


def check():
    admin, member = t.login("admin"), t.login("member")
    state = t.call(member, "/workspace")
    layout = state["layout"]
    win = layout["windows"][0]["id"] if layout.get("windows") else "sample-window-living"
    path = "/windows/" + win
    report = dict(custom=True, text="晴", temp=21.5, humidity=45, feelsLike=22,
                  windDir="北风", windScale=2, precip=0)
    t.call(member, "/weather", "PUT", report, 403)
    t.call(admin, "/weather", "PUT", dict(report, humidity=123), 400)
    t.call(admin, "/weather", "PUT", report)
    t.call(admin, "/env/latest", "PUT", dict(sampling=False, auto=False))
    month = datetime.now(timezone(timedelta(hours=8))).month
    for text, precip in [("小雨", 0), ("多云", 1.2)]:
        assert win in t.call(member, path, "PUT", {"open": True})["openWindows"]
        t.call(admin, "/weather", "PUT", dict(report, text=text, temp=9.25, precip=precip))
        env = t.call(member, "/env/latest")
        assert env["season"] == "冬冬春春春夏夏夏秋秋秋冬"[month-1]
        assert env["outdoor"] == 9.25 and env["weather"]["raining"]
        assert not env["openWindows"] and env["rainClosure"]["count"] == 1
        assert t.call(member, path, "PUT", {"open": True})["openWindows"] == [win]
        rain = dict(report, text="大雨", precip=5)
        assert t.call(admin, "/weather", "PUT", rain)["openWindows"] == [win]
        opened = t.call(member, "/windows", "PUT", {"open": True})["openWindows"]
        assert win in opened and len(set(opened)) > 1
        assert t.call(admin, "/weather", "PUT", rain)["openWindows"] == opened
        assert not t.call(member, "/windows", "PUT", {"open": False})["openWindows"]
        assert not t.call(admin, "/weather", "PUT", report)["openWindows"]
    t.call(member, "/windows", "PUT", {}, 400)
    opened = t.call(member, "/windows", "PUT", {"open": True})["openWindows"]
    result = t.call(admin, "/weather", "PUT", rain)
    assert not result["openWindows"] and result["rainClosure"]["count"] == len(opened)
    t.call(admin, "/weather", "PUT", report)
    t.call(member, "/windows/missing", "PUT", {"open": True}, 400)
    assert t.call(member, "/workspace")["layout"] == layout
    print("PASS shared temperature, season, rain protection, permissions and layout isolation")


if __name__ == "__main__":
    os.environ["QWEATHER_KEY"] = ""
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    t.base = f"http://127.0.0.1:{port}/api"
    with TemporaryDirectory() as tmp:
        with t.server(tmp, port):
            check()
        with t.server(tmp, port):
            env = t.call(t.login("member"), "/env/latest")
            assert env["weather"]["custom"] and env["outdoor"] == 21.5
            print("PASS weather persistence")
