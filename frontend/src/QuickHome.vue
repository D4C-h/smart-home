<script setup>
import {computed,ref} from 'vue'
import {home,controls,act,api,refresh,robotBusy,robotCommand,followScene,deviceStatus,labels} from './shared/home.js'
import {notify} from './shared/notices.js'
import AppIcon from './shared/AppIcon.vue'
defineProps({dirty:Boolean})
const room=ref(''), busy=ref(false)
const visible=computed(()=>controls.value.filter(d=>!room.value||room.value===d.roomId))
const lights=computed(()=>visible.value.filter(d=>d.type==='light'))
const roomName=id=>home.value.layout.rooms.find(r=>r.id===id)?.name
const job=d=>home.value.robots[d.id]||{}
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
    <div><h1>家庭控制中心</h1><span>{{home.devices.filter(d=>d.online).length}} / {{home.devices.length}} 台设备在线 · {{home.layout.rooms.length}} 个房间</span></div>
    <div class="panel-actions"><button v-for="s in home.scenes" :key="s.id" :disabled="busy||!s.enabled" @click="run(s.id)"><AppIcon name="scenes"/>{{s.name}}</button></div>
  </div>
  <div class="panel-actions rooms">
    <button :class="{'primary-button':!room}" @click="room=''">全屋</button>
    <button v-for="r in home.layout.rooms" :key="r.id" :class="{'primary-button':room===r.id}" @click="room=r.id">{{r.name}}
      <small v-if="home.env.rooms?.[r.id]">{{home.env.rooms[r.id].indoor}}°C · {{home.env.rooms[r.id].humidity}}% · {{home.env.rooms[r.id].lux}} lx</small>
    </button>
  </div>
  <div class="panel-actions"><h2>{{roomName(room)||'全屋'}}设备</h2>
    <button v-for="v in [true,false]" :key="String(v)" :disabled="busy||!lights.length" @click="send(lights,'power',v)">一键{{v?'开':'关'}}灯</button>
  </div>
  <p v-if="dirty">当前显示已保存的户型，编辑草稿仍保留在高级模式。</p>
  <div class="tiles">
    <article v-for="d in visible" :key="d.id" class="panel">
      <div class="panel-actions"><span class="tile-icon"><AppIcon :name="home.catalog[d.type]?.icon||'devices'"/></span>
        <div><h3>{{d.name}}</h3><p>{{roomName(d.roomId)}} · {{d.isRobot?job(d).status||'待机':d.online?'在线':'离线'}}</p></div>
        <button v-if="typeof d.state?.power==='boolean'" class="switch" :class="{'primary-button':d.state.power}" :disabled="busy" @click="send([d],'power',!d.state.power)">{{d.state.power?'关闭':'开启'}}</button>
      </div>
      <div v-if="d.isRobot" class="panel-actions">
        <button v-for="(label,key) in {start:'启动 / 继续',stop:'暂停',dock:'归位'}" :key="key"
          :disabled="robotBusy||(key==='start'?(dirty||['清扫中','归位中'].includes(job(d).status)):key==='stop'?job(d).status!=='清扫中':!['清扫中','已暂停','已停止'].includes(job(d).status))"
          @click="act(()=>robotCommand(d.id,key))">{{label}}</button>
      </div>
      <template v-else>
        <p>{{deviceStatus(d).slice(1).join(' · ')}}</p>
        <p v-if="d.capabilities.freezerTemp">冷藏 {{d.temperature??'—'}} °C · 冷冻 {{d.freezerActual??'—'}} °C</p>
        <div v-for="k in ['speed','volume','channel','targetHumidity','freezerTemp'].filter(k=>d.capabilities[k])" :key="k" class="panel-actions">
          <span>{{labels[k]}}</span>
          <button v-for="step in [-1,1]" :key="step" :disabled="busy||d.state[k]+step<d.capabilities[k][0]||d.state[k]+step>d.capabilities[k][1]" @click="send([d],k,d.state[k]+step)">{{step>0?'+1':'−1'}}</button>
        </div>
        <div v-if="d.capabilities.level" class="panel-actions">
          <button v-for="level in d.capabilities.level" :key="level" :disabled="busy" :class="{'primary-button':d.state.level===level}" @click="send([d],'level',level)">{{level}}</button>
        </div>
        <button v-if="d.capabilities.swing" :disabled="busy" @click="send([d],'swing',!d.state.swing)">{{d.state.swing?'停止':'开启'}}摇头</button>
        <div v-if="d.capabilities.targetTemp" class="panel-actions">
          <button v-for="n in [-1,1]" :key="n" :disabled="busy||d.state.targetTemp+n<d.capabilities.targetTemp[0]||d.state.targetTemp+n>d.capabilities.targetTemp[1]" @click="send([d],'targetTemp',d.state.targetTemp+n)">{{n>0?'+1':'−1'}} °C</button>
        </div>
        <div v-if="d.capabilities.opening" class="panel-actions">
          <button v-for="v in [100,0]" :key="v" :disabled="busy" @click="send([d],'opening',v)">{{v?'打开':'关闭'}}窗帘</button>
        </div>
      </template>
    </article>
    <p v-if="!visible.length">暂无设备，可在高级模式添加。</p>
  </div>
</section>
</template>
<style scoped>
.quick{padding:0;display:grid;gap:20px}
.summary{display:flex;flex-wrap:wrap;gap:18px;align-items:center;justify-content:space-between;padding:26px;border-radius:20px;color:white;background:radial-gradient(ellipse at 86% 0%,#238a80,transparent 65%),linear-gradient(115deg,#15364b,#11615f)}
.summary h1{font-size:26px}
.summary span{font-size:13px;color:#cce7e6}
.summary button{display:flex;align-items:center;gap:6px;padding:10px 16px}
.rooms button{text-align:left;padding:10px 16px}
small{display:block;opacity:.85}
.tiles{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,285px),1fr));gap:16px}
article{padding:18px;display:grid;align-content:start;gap:14px;overflow-wrap:anywhere}
.switch{margin-left:auto}
</style>
