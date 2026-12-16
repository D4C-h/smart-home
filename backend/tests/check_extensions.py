"""Stage 4/5 integration checks. Isolated H2, no external model or credentials required."""
import os, socket, time, uuid
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread
from http.server import ThreadingHTTPServer
import check_system as t
from check_assistant import Model

def install(admin):
    plan=t.call(admin,'/floorplan')
    for i,kind in enumerate(['smartTV','smartFan','airPurifier','humidifier','smartSocket','refrigerator']):
        plan['furniture'].append(dict(type=kind,id='qa-'+kind,roomId='dining',x=42+i%3*55,y=26+i//3*50))
    plan['furniture'].append(dict(type='cleaningRobot',id='qa-clean',roomId='living',x=230,y=140))
    plan['doors']=[dict(id='d1',roomA='living',roomB='bedroom',x=360,y=135),
                   dict(id='d2',roomA='bedroom',roomB='study',x=420,y=185)]
    t.call(admin,'/floorplan','PUT',plan)

def check(model):
    admin=t.login('admin')
    m=t.login('member')
    install(admin)
    state=t.call(m,'/workspace')
    assert state['catalog']['cleaningRobot']['category']=='设备'
    for cap,value in [('brightness',0),('power',True),('brightness',45),('power',False),('power',True)]:
        light=t.call(m,'/devices/light-living/commands','POST',dict(requestId=uuid.uuid4().hex,capability=cap,value=value))
        assert light['status']=='SUCCEEDED'
        if cap=='power' and value:assert light['snapshot']['state']['brightness'] in (80,45)
    assert light['snapshot']['state']['brightness']==45
    def command(kind,cap,value):
        out=t.call(m,'/devices/qa-'+kind+'/commands','POST',dict(requestId=uuid.uuid4().hex,capability=cap,value=value))
        assert out['status']=='SUCCEEDED' and out['snapshot']['state'][cap]==value
    for args in [('smartTV','volume',28),('smartTV','channel',5),('smartFan','swing',True),('smartFan','speed',4),
                 ('humidifier','targetHumidity',60),('airPurifier','level','睡眠'),('smartSocket','power',True),
                 ('refrigerator','targetTemp',6),('refrigerator','freezerTemp',-22)]:
        command(*args)
    command('refrigerator','doorOpen',True)
    assert t.call(m,'/devices/qa-refrigerator/state')['doorOpenedAt']>0
    command('refrigerator','doorOpen',False)
    assert 'doorOpenedAt' not in t.call(m,'/devices/qa-refrigerator/state')
    def ask(action):
        model.plan={'actions':[action],'confirm':False}
        return t.call(m,'/ai/chat','POST',dict(text='test'))
    def confirm(out):
        return t.call(m,'/ai/chat','POST',dict(token=out['token']))
    robot=dict(kind='robot',id='qa-clean',action='start',roomIds=['study'])
    assert not confirm(ask(robot))['warning']
    job=t.call(m,'/workspace')['robot']
    path=job['route']
    transit={(p['x'],p['y']) for p in path if p['x']>360 and p['y']<185}
    cleaned={(p['x'],p['y']) for p in path if p['x']>360 and p['y']>185}
    assert job['roomIds']==['study'] and 0<len(transit)<40 and len(cleaned)>100,(len(transit),len(cleaned))
    t.call(m,'/robot','POST',dict(stop=True))
    assert t.call(m,'/robot','POST',dict(allRooms=True))['roomIds']==['study']
    t.call(m,'/robot','POST',dict(dock=True))
    for _ in range(25):
        if t.call(m,'/workspace')['robot']['status']=='已归位':break
        time.sleep(.15)
    t.call(m,'/robot','POST',dict(roomIds=['kitchen']),400)
    t.call(m,'/robot','POST',dict(roomIds=['missing']),400)
    assert t.call(m,'/robot','POST',dict(roomIds=['study','bedroom']))['roomIds']==['study','bedroom']
    print('PASS devices, AI robot, transit, pause, resume, dock, unreachable and multi-room')
    action=dict(kind='device',id='qa-smartSocket',capability='power',value=False)
    def timer(action,seconds=2,daily=False):
        return t.call(m,'/timers','POST',dict(action=action,delaySeconds=seconds,daily=daily))
    t.call(m,'/timers','POST',dict(action=dict(action,value='false'),delaySeconds=1),400)
    t.call(t.client(),'/timers',expected=401)
    restricted=t.call(admin,'/timers','POST',dict(action=action,delaySeconds=60))
    t.call(m,'/timers/'+restricted['id'],'DELETE',expected=400)
    t.call(admin,'/timers/'+restricted['id'],'DELETE',expected=204)
    item=timer(action,daily=True)
    for enabled in (False,True):
        t.call(m,'/timers/'+item['id'],'PUT',dict(enabled=enabled),204)
    t.call(admin,'/devices/qa-smartTV/simulator','PUT',dict(fault='超时',online=True))
    fail=timer(dict(action,id='qa-smartTV'))
    scene=timer(dict(kind='scene',id='home'))
    when=time.strftime('%Y-%m-%dT%H:%M:%S',time.gmtime(time.time()+8*3600+5))
    ai=ask(dict(kind='timer',at=when,daily=False,action=dict(action,id='qa-smartFan',value=True)))
    assert 'token' in ai and not confirm(ai)['warning']
    time.sleep(6.5)
    results={r['id']:r for r in t.call(m,'/timers')}
    assert results[item['id']]['due']==item['due']+86400000
    assert results[fail['id']]['status']=='TIMEOUT'
    assert results[scene['id']]['status']=='SUCCEEDED'
    assert not t.call(m,'/devices/qa-smartSocket/state')['state']['power']
    assert t.call(m,'/devices/qa-smartFan/state')['state']['power']
    fridge=t.call(m,'/devices/qa-refrigerator/state')
    energy=t.call(m,'/workspace')['energy']
    assert energy['devices']['qa-refrigerator']['wh']>0
    assert abs(sum(d['wh'] for d in energy['devices'].values())-energy['wh'])<1e-6
    print('PASS fridge door and metered estimates')
    assert fridge['freezerActual']!=fridge['temperature']
    print('PASS timer CRUD, permissions, daily cadence, AI scheduling, timeout, scene, two-zone cooling')
    plan=t.call(admin,'/floorplan')
    plan['rooms'].append(dict(id='tiny',name='储藏室',x=580,y=60,width=30,height=30))
    plan['furniture']=[x for x in plan['furniture'] if x['type']!='cleaningRobot']
    plan['furniture'].append(dict(type='cleaningRobot',id='qa-mini',roomId='tiny',x=15,y=15))
    t.call(admin,'/floorplan','PUT',plan)
    t.call(m,'/robot','POST',dict(furnitureId='qa-mini',roomIds=['tiny']))
    for _ in range(24):
        job=t.call(m,'/workspace')['robots']['qa-mini']
        if job['status']=='已完成':break
        time.sleep(.5)
    assert job['status']=='已完成' and job['history'][0]['roomIds']==['tiny']
    t.call(m,'/robot/qa-mini/trail','DELETE')
    print('PASS cleaning history')
    return timer(dict(action,value=True),1)['id']

if __name__=='__main__':
    if 'SMART_HOME_TEST_JAR' in os.environ:t.JAR=Path(os.environ['SMART_HOME_TEST_JAR']).resolve()
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port=sock.getsockname()[1]
    t.base=f'http://127.0.0.1:{port}/api'
    with ThreadingHTTPServer(('127.0.0.1',0),Model) as model,TemporaryDirectory() as tmp:
        os.environ.update(AI_BASE_URL=f'http://127.0.0.1:{model.server_port}',AI_API_KEY='local-test-only')
        Thread(target=model.serve_forever,daemon=True).start()
        with t.server(tmp,port):tid=check(model)
        time.sleep(1.2)
        with t.server(tmp,port):
            user=t.login('member')
            time.sleep(2)
            result=next(ti for ti in t.call(user,'/timers') if ti['id']==tid)
            assert result['status']=='SUCCEEDED' and not result['enabled']
            assert len(t.call(user,'/devices/qa-smartSocket/state-logs'))==3
            state=t.call(user,'/workspace')
            assert len(state['robots']['qa-mini']['history'])==1 and state['energy']['wh']>0
            print('PASS restart catch-up, no duplicate execution')
        model.shutdown()
