"""Use the built JAR and an isolated H2 database."""
import os
import socket
from tempfile import TemporaryDirectory
import check_system as t

with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
t.base = f"http://127.0.0.1:{port}/api"
who = {"username": "小明01", "role": "member"}
credentials = {"username": "小明01", "password": t.PASSWORD}
with TemporaryDirectory() as directory:
    os.environ["SMART_HOME_INVITE_CODE"] = ""
    with t.server(directory, port):
        s = t.client()
        assert not t.call(s, "/register")["needsInvite"]
        for name in ("Admin", "member", "MeMbEr"):
            t.call(s, "/register", "POST", dict(credentials, username=name), 409)
        t.call(s, "/register", "POST", dict(credentials, password="short"), 400)
        t.call(s, "/register", "POST", dict(credentials, username="bad:name"), 400)
        assert t.call(s, "/register", "POST", dict(credentials, role="admin"), 201) == who
        assert t.call(s, "/session") == who
        t.call(s, "/floorplan", "PUT", {}, 403)
        t.call(s, "/register", "POST", dict(credentials, password="duplicate"), 409)
        t.call(s, "/session", "DELETE", expected=204)
        t.call(s, "/workspace", expected=401)
        t.call(s, "/session", "POST", dict(credentials, password="incorrect"), 401)
        for role in ("admin", "member"):
            assert t.call(t.login(role), "/session")["role"] == role
    os.environ["SMART_HOME_INVITE_CODE"] = t.PASSWORD
    with t.server(directory, port):
        s = t.client()
        assert t.call(s, "/session", "POST", credentials) == who
        assert t.call(s, "/workspace")["layout"]
        assert t.call(s, "/register")["needsInvite"]
        new = dict(credentials, username="Guest02")
        t.call(s, "/register", "POST", new, 400)
        assert t.call(s, "/register", "POST", dict(new, invite=t.PASSWORD), 201)["username"] == "guest02"
print("PASS registration, roles, duplicate, logout, login, persistence, invite")
