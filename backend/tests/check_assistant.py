"""Offline contract test. Real Spring services and temporary H2, local model stub."""
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import socket
from tempfile import TemporaryDirectory
from threading import Thread
import check_system as t

class Model(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        assert self.path == '/chat/completions'
        payload = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        self.server.context = json.loads(payload['messages'][-1]['content'])
        data = json.dumps({'choices':[{'message':{'content':json.dumps(self.server.plan)}}]}).encode()
        self.send_response(200)
        self.send_header('Content-Type','application/json')
        self.end_headers()
        self.wfile.write(data)

def check(model):
    t.call(t.client(), '/ai/chat','POST',{'text':'test'},401)
    user = t.login('member')
    def send(body, status=200):
        return t.call(user,'/ai/chat','POST',body,status)
    def state():
        return t.call(user,'/devices/light-living/state')
    def ask(actions, status=200):
        model.plan = {'confirm':False,'actions':actions}
        return send({'text':'test'},status)

    light = dict(kind='device', id='light-living', capability='power', value=True)
    for invalid in [dict(light,id='missing'),dict(light,capability='brightness',value=125),
                    dict(light,value='true'),dict(light,kind='http'),dict(light,sql='bad')]:
        ask([light,invalid],400)
        assert not state()['state']['power']
    out = ask([light])
    assert not out['warning'] and state()['state']['power'] and state()['manualUntil']>0
    model.plan = {'actions':[], 'answer':'online'}
    assert send({'text':'query'})['answer']=='online'
    assert model.context['history'][-1]['actions']==[light]
    assert 'robots' in model.context and 'scenes' in model.context
    second = next(d['id'] for d in model.context['devices'] if d['type']=='light' and d['id']!=light['id'])
    t.call(t.login('admin'), '/devices/'+second+'/simulator','PUT',dict(online=True,fault='超时'))
    batch=[dict(light,value=False),dict(light,id=second)]
    for invalid in [[],[0,0],[-1],[2],["1"]]:
        send({'token':ask(batch)['token'],'indices':invalid},400)
    pending=ask(batch)
    assert len(pending['options'])==2
    selected=send({'token':pending['token'],'indices':[1]})
    assert '超时' in selected['answer'] and state()['state']['power']
    token = ask(batch)['token']
    assert state()['state']['power']
    result = send({'token':token})
    assert result['warning'] and '超时' in result['answer'] and not state()['state']['power']
    send({'token':token},400)
    token = ask([dict(kind='scene',id='home')])['token']
    assert send({'token':token})['run']['sceneId']=='home'
    print('PASS auth, validated plans, manual override, history, confirmation, timeout, replay, scene')

if __name__=='__main__':
    if 'SMART_HOME_TEST_JAR' in os.environ:
        t.JAR=Path(os.environ['SMART_HOME_TEST_JAR']).resolve()
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port=sock.getsockname()[1]
    t.base=f'http://127.0.0.1:{port}/api'
    with ThreadingHTTPServer(('127.0.0.1',0),Model) as model, TemporaryDirectory() as tmp:
        os.environ.update(AI_BASE_URL=f'http://127.0.0.1:{model.server_port}',AI_API_KEY='local-test-only')
        Thread(target=model.serve_forever,daemon=True).start()
        with t.server(tmp,port):
            check(model)
        model.shutdown()
