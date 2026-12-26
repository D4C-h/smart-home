<script setup>
import {computed,ref} from 'vue'
import {account,home,controls,act,api,refresh,robotBusy,robotCommand,followScene,labels} from './shared/home.js'
import {notify} from './shared/notices.js'
import AppIcon from './shared/AppIcon.vue'
import LiveDevices from './modules/devices/LiveDevices.vue'
import {selected,display} from './shared/home.js'
defineProps({dirty:Boolean,dashboard:Boolean})
const detail=ref(false)
const active=computed(()=>home.value.activeScene)
const execution=computed(()=>home.value.activeRun)
const statuses={RUNNING:'执行中',COMPLETED:'已执行',PARTIAL:'部分完成',SUCCEEDED:'成功',PENDING:'等待中',FAILED:'失败',TIMEOUT:'超时',SKIPPED:'跳过'}
const adjustable=['speed','volume','channel','targetHumidity','freezerTemp','targetTemp']
const units={targetHumidity:'%',targetTemp:' °C',freezerTemp:' °C',brightness:'%',colorTemp:' K',opening:'%'}
function readout(d){
  return Object.entries(d.state).filter(([k])=>k!=='power'&&!adjustable.includes(k))
    .map(([k,v])=>[labels[k]||k,display(v)+(units[k]||'')].join(' ')).join(' · ')
}
const device=id=>controls.value.find(d=>d.id===id)
const manual=d=>d?.manualUntil>home.value.serverTime&&d.manualUntil-300000>execution.value?.startedAt
async function release(){
  busy.value=true
  try{await act(async()=>{
    await api('/scene-runs/'+active.value.runId+'/active','DELETE')
    await refresh()
    notify('已退出场景，恢复日常规则')
  })}finally{busy.value=false}
}
const room=ref(''), busy=ref(false)
const visible=computed(()=>controls.value.filter(d=>!room.value||room.value===d.roomId))
const lights=computed(()=>visible.value.filter(d=>d.type==='light'))
const roomName=id=>home.value.layout.rooms.find(r=>r.id===id)?.name
const job=d=>home.value.robots[d.id]||{}
const storageKey='favorites:'+account.value
const stars=ref(JSON.parse(localStorage.getItem(storageKey)||'[]'))
const filter=ref('全部')
function favorite(id){
  stars.value=stars.value.includes(id)?stars.value.filter(x=>x!==id):[...stars.value,id]
  localStorage.setItem(storageKey,JSON.stringify(stars.value))
}
const used=d=>d.isRobot?job(d).startedAt:d.manualUntil-300000
const cards=computed(()=>{
  if(filter.value==='收藏')return visible.value.filter(d=>stars.value.includes(d.id))
  if(filter.value==='最近使用')return visible.value.filter(d=>used(d)>0).sort((a,b)=>used(b)-used(a)).slice(0,6)
  return visible.value
})
const advice=computed(()=>{
  const tips=new Set()
  for(const d of visible.value){
    const env=home.value.env.rooms?.[d.roomId]
    if(!env||!d.online)continue
    const name=roomName(d.roomId)
    if(d.type==='airConditioner'&&env.indoor>=28&&!d.state.power)tips.add(name+' '+env.indoor+'°C，可开启空调制冷')
    if(d.type==='light'&&env.lux>600&&d.state.power)tips.add(name+' 光照充足，可关闭照明')
    if(d.type==='humidifier'&&env.humidity<40&&!d.state.power)tips.add(name+' 湿度偏低，可开启加湿器')
    if(d.doorOpenedAt)tips.add(name+' 冰箱门尚未关闭')
  }
  return [...tips].slice(0,3)
})
const energy=computed(()=>home.value.energy)
const consumers=computed(()=>Object.entries(energy.value.devices).sort((a,b)=>b[1].wh-a[1].wh))
const kwh=wh=>(wh/1000).toFixed(4)+' 度'
async function send(list,capability,value){
  busy.value=true
  try{
    const failures=[]
    for(const d of list){
      if(!home.value)return
      try{
        const out=await api('/devices/'+encodeURIComponent(d.id)+'/commands','POST',{requestId:crypto.randomUUID(),capability,value},true)
        if(out.status!=='SUCCEEDED')failures.push(roomName(d.roomId)+d.name+' '+out.reason)
      }catch(e){failures.push(d.name+' '+e.message)}
    }
    if(!home.value)return
    notify((list.length===1?list[0].name:'灯光')+' · 成功 '+(list.length-failures.length)+'/'+list.length+(failures.length?' · '+failures.join('、'):''),!!failures.length)
    await act(refresh)
  }finally{busy.value=false}
}
async function run(sceneId){
  busy.value=true
  try{await act(async()=>{
    const result=await api('/scenes','POST',{sceneId,requestId:crypto.randomUUID()})
    act(()=>followScene(result))
    await refresh()
  })}finally{busy.value=false}
}
</script>
<template>
<section class="quick live">
  <div class="summary">
    <div><h1>{{dashboard?'全屋设备控制':'家庭控制中心'}}</h1><span>{{home.devices.filter(d=>d.online).length}} / {{home.devices.length}} 台设备在线 · {{home.layout.rooms.length}} 个房间</span></div>
    <div class="panel-actions"><button v-for="s in home.scenes" :key="s.id" :disabled="busy||!s.enabled" @click="run(s.id)"><AppIcon :name="({home:'home',away:'away',sleep:'moon'})[s.id]||'scenes'"/>{{s.name}}</button></div>
  </div>
  <section v-if="execution" class="meter panel">
    <div class="panel-actions"><h2>{{active.name}} · {{statuses[execution.status]}}</h2>
      <span>{{execution.steps.filter(s=>s.status!=='PENDING').length}} / {{execution.steps.length}} 步</span>
      <button :disabled="busy" @click="release">恢复日常</button>
    </div>
    <div class="panel-actions">
      <span class="step" v-for="(step,i) in execution.steps" :key="i">
        {{roomName(device(step.deviceId)?.roomId)}} {{device(step.deviceId)?.name||step.deviceId}}
        {{step.smart?'智能调节':(labels[step.capability]||'')+' '+display(step.value)}} · {{statuses[step.status]}}
        {{step.reason||''}} {{manual(device(step.deviceId))?' · 已手动调整':''}}
      </span>
    </div>
  </section>
  <div v-if="detail" class="details" @click.self="detail=false" @keydown.esc="detail=false">
    <aside><button @click="detail=false">返回全屋</button><LiveDevices inline :layout-dirty="dirty"/></aside>
  </div>
  <div class="control-grid">
  <aside class="locations">
  <div class="panel-actions rooms">
    <button :class="{'primary-button':!room}" @click="room=''"><AppIcon name="grid"/>全屋</button>
    <button v-for="r in home.layout.rooms" :key="r.id" :class="{'primary-button':room===r.id}" @click="room=r.id">
      <AppIcon :name="r.name.includes('卧')?'bed':r.name.includes('客')?'sofa':r.name.includes('餐')?'table':'layout'"/>
      <span>{{r.name}}<small v-if="home.env.rooms?.[r.id]">{{home.env.rooms[r.id].indoor}}°C · {{home.env.rooms[r.id].humidity}}% · {{home.env.rooms[r.id].lux}} lx</small></span>
    </button>
  </div>
  <details v-if="energy?.devices" class="meter panel">
    <summary>今日用电估算 <strong>{{kwh(energy.wh)}}</strong><small>当前功率　{{energy.watts}} W</small></summary>
    <p>按参考功率约每 5 秒采样，插座按 100 W 估算，仅供演示。</p>
    <div v-for="[id,row] in consumers" :key="id" class="consumer">
      <span>{{roomName(controls.find(d=>d.id===id)?.roomId)}} {{row.name}}</span>
      <progress :value="row.wh" :max="energy.wh||1"/><span>{{row.watts}} W · {{kwh(row.wh)}}</span>
    </div>
    <p v-for="day in energy.history" :key="day.date">{{day.date}} · {{kwh(day.wh)}}</p>
  </details>
  <p class="tip" v-for="tip in advice" :key="tip">{{tip}}</p>
  </aside>
  <div class="equipment">
  <div class="panel-actions toolbar"><h2>{{roomName(room)||'全屋'}}设备</h2>
    <div class="panel-actions tabs">
      <button v-for="tab in ['全部','收藏','最近使用']" :key="tab" :aria-pressed="filter===tab" @click="filter=tab">{{tab}}</button>
    </div>
    <div class="panel-actions lights">
    <button v-for="v in [true,false]" :key="String(v)" :disabled="busy||!lights.length" @click="send(lights,'power',v)">一键{{v?'开':'关'}}灯</button>
  </div>
  </div>
  <p v-if="dirty">当前显示已保存的户型，编辑草稿仍保留在高级模式。</p>
  <div class="tiles">
    <article v-for="d in cards" :key="d.id" class="panel" :class="{running:d.state?.power||job(d).status==='清扫中'}">
      <div class="panel-actions"><span class="tile-icon"><AppIcon :name="home.catalog[d.type]?.icon||'devices'"/></span>
        <div><h3>{{d.name}} <button class="star" :aria-label="(stars.includes(d.id)?'取消收藏':'收藏')+d.name" :aria-pressed="stars.includes(d.id)" @click="favorite(d.id)">{{stars.includes(d.id)?'★':'☆'}}</button></h3><p>{{roomName(d.roomId)}} · {{d.isRobot?job(d).status||'待机':d.online?'在线':'离线'}}</p></div>
        <button v-if="typeof d.state?.power==='boolean'" class="switch" role="switch" :aria-checked="d.state.power" :aria-label="d.name+'电源'" :class="{'primary-button':d.state.power}" :disabled="busy" @click="send([d],'power',!d.state.power)"><i/></button>
      </div>
      <small v-if="active?.devices?.[d.id]">{{active.name}} · {{manual(d)?'手动优先':active.devices[d.id]==='smart'?'智能调节':'场景接管'}}</small>
      <div v-if="d.isRobot" class="panel-actions">
        <button v-for="(label,key) in {start:'启动 / 继续',stop:'暂停',dock:'归位'}" :key="key"
          :disabled="robotBusy||(key==='start'?(dirty||['清扫中','归位中'].includes(job(d).status)):key==='stop'?job(d).status!=='清扫中':!['清扫中','已暂停','已停止'].includes(job(d).status))"
          @click="act(()=>robotCommand(d.id,key))">{{label}}</button>
      </div>
      <template v-else>
        <p v-if="readout(d)||!adjustable.some(k=>d.capabilities[k])" class="readout">{{readout(d)||(d.state.power?'已开启':'已关闭')}}</p>
        <div v-if="d.capabilities.brightness" class="panel-actions">
          <button v-for="n in [20,50,80,100]" :key="n" :disabled="busy" :class="{'primary-button':d.state.brightness===n}" @click="send([d],'brightness',n)">{{n}}%</button>
        </div>
        <p v-if="d.capabilities.freezerTemp">冷藏 {{d.temperature??'—'}} °C · 冷冻 {{d.freezerActual??'—'}} °C</p>
        <div v-for="k in adjustable.filter(k=>d.capabilities[k])" :key="k" class="panel-actions">
          <span>{{k==='targetTemp'&&d.capabilities.freezerTemp?'冷藏温度':labels[k]}}</span>
          <strong>{{d.state[k]}}{{units[k]||''}}</strong>
          <button v-for="step in [-1,1]" :key="step" :aria-label="labels[k]+(step>0?'增加':'减少')" :disabled="busy||d.state[k]+step<d.capabilities[k][0]||d.state[k]+step>d.capabilities[k][1]" @click="send([d],k,d.state[k]+step)">{{step>0?'+':'−'}}</button>
        </div>
        <div v-if="d.capabilities.level" class="panel-actions">
          <button v-for="level in d.capabilities.level" :key="level" :disabled="busy" :class="{'primary-button':d.state.level===level}" @click="send([d],'level',level)">{{level}}</button>
        </div>
        <button v-if="d.capabilities.doorOpen" :disabled="busy" @click="send([d],'doorOpen',!d.state.doorOpen)">{{d.state.doorOpen?'关闭':'打开'}}冰箱门</button>
        <button v-if="d.capabilities.swing" :disabled="busy" @click="send([d],'swing',!d.state.swing)">{{d.state.swing?'停止':'开启'}}摇头</button>
        <div v-if="d.capabilities.opening" class="panel-actions">
          <button v-for="v in [100,0]" :key="v" :disabled="busy" @click="send([d],'opening',v)">{{v?'打开':'关闭'}}窗帘</button>
        </div>
      </template>
      <button v-if="dashboard" @click="selected=d.id;detail=true">详细控制</button>
    </article>
    <p v-if="visible.length&&!cards.length">此范围暂无{{filter}}设备</p>
    <p v-if="!visible.length">暂无设备，可在高级模式添加。</p>
  </div>
  </div>
  </div>
</section>
</template>
<style scoped>
button.star{background:none;border:none;box-shadow:none;padding:0 3px;color:#946119;font-size:20px}
.meter{padding:16px 20px}
.meter summary{cursor:pointer;color:#11615f;font-weight:600}
.consumer{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-top:12px;font-size:13px}
.consumer progress{flex:1;min-width:50px;accent-color:#147d71}
.step{border-radius:8px;padding:8px 12px;background:#eef6f4;color:#195953;margin-top:8px;font-size:13px}
.details{position:fixed;inset:0;background:#15364b55;z-index:28;display:flex;justify-content:flex-end}
.details aside{overflow:auto;width:min(420px,100%);padding:16px;background:#eff5f5}

.quick{padding:0;display:grid;gap:22px}
.summary{display:flex;flex-wrap:wrap;gap:16px;align-items:center;justify-content:space-between;padding:6px 0 22px;border-bottom:1px solid #dcdad2}
.summary h1{font-size:27px;font-weight:600;letter-spacing:.025em;line-height:1.55}
.summary span{font-size:13px;color:var(--muted)}
.summary button{display:flex;align-items:center;gap:10px;padding:12px 22px;font-size:14px}
.summary button svg{color:#946536;font-size:17px}
.control-grid{display:grid;grid-template-columns:210px minmax(0,1fr);gap:32px}
.locations{min-width:0}
.rooms{display:grid;gap:4px}
.quick .rooms button{display:flex;align-items:center;text-align:left;gap:14px;padding:13px 15px;background:none;border:0;font-size:15px;white-space:normal}
.quick .rooms button:hover{background:#e8e7e1}
.quick .rooms button.primary-button{background:#283e36;color:white}
.rooms svg{font-size:17px}
.rooms small{display:block;font-size:11px;opacity:.78;margin-top:3px}
.locations .meter{border:0;border-top:1px solid #dad9d1;border-radius:0;background:none;margin-top:16px;padding:18px 10px}
.locations .meter summary{color:#4b5148;font-weight:400;font-size:13px}
.meter strong{display:block;font-size:22px;color:#262d28;font-weight:500;margin:6px 0}
.meter small{font-size:12px}
.consumer{display:grid;gap:3px;font-size:12px}
.consumer progress{width:100%;height:6px;min-width:0;order:3}
.tip{margin:8px 10px;line-height:1.7}
.toolbar{margin-bottom:18px;gap:16px}
.toolbar h2{font-size:20px}
.lights{margin-left:auto}
.tabs{gap:2px}
.tabs button{background:transparent;border:0;color:var(--muted);padding:6px 11px}
.tabs button[aria-pressed=true]{background:#e4e3db;font-weight:600}
.tiles{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,295px),1fr));gap:14px}
.tiles article{padding:20px;display:grid;align-content:start;gap:13px;overflow-wrap:anywhere;border-radius:9px}
.tiles article>.panel-actions:first-child{gap:12px}
.tiles article .tile-icon{background:#f3f3ef;color:#52574f;width:42px;height:42px;font-size:19px}
.tiles article.running .tile-icon{background:#e4ede6;color:#28563d}
.tiles h3{display:flex;align-items:center;font-size:16px;gap:4px}
.tiles h3+p{font-size:12px}
.tiles .star{font-size:17px;color:#86877d;min-height:0}
.tiles .star[aria-pressed=true]{color:#a46b2e}
.tiles .switch{margin-left:auto;border-radius:18px;width:40px;height:23px;min-height:0;padding:3px;border:0;background:#d6d7d1}
.tiles .switch[aria-checked=true]{background:#355d4d}
.switch i{display:block;width:17px;height:17px;border-radius:50%;background:white;transition:transform .16s}
.switch[aria-checked=true] i{transform:translateX(17px)}
.tiles .readout{border-top:1px solid #efeee9;padding-top:12px;line-height:1.7;color:#545951}
.tiles .panel-actions>span:not(.tile-icon){margin-right:auto;font-size:13px}
.tiles .panel-actions:not(:first-child) button{flex:1}
.tiles .panel-actions:has(>span:not(.tile-icon)) button{flex:none;width:34px;padding:0;font-size:17px}
.tiles .panel-actions strong{font-weight:500;margin-right:6px}
.tiles article>.panel-actions:first-child>div{flex:1;min-width:80px}
.tiles h3{line-height:1.4}
.tiles .star{flex:none}
@media(max-width:940px){
  .control-grid{grid-template-columns:minmax(0,1fr);gap:12px}
  .rooms{display:flex;flex-wrap:nowrap;overflow-x:auto;align-items:stretch}
  .rooms button{flex:none}
  .locations .meter{margin:8px 0 0;padding:10px 0}
  .locations .meter summary>*{display:inline;margin-left:10px;font-size:13px}
  .toolbar{gap:8px;flex-wrap:wrap}
  .summary button{padding:10px 14px}
}
</style>
