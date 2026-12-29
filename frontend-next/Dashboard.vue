<script setup>
import {computed,ref,onBeforeUnmount} from 'vue'
import {account,home,controls,act,api,refresh,robotBusy,robotCommand,followScene,labels} from '../frontend/src/shared/home.js'
import {notify} from '../frontend/src/shared/notices.js'
import {windowControls} from '../frontend/src/modules/space/doors.js'
import AppIcon from '../frontend/src/shared/AppIcon.vue'

import {display} from '../frontend/src/shared/home.js'
const props=defineProps({dirty:Boolean,page:String})
const query=ref('')
const active=computed(()=>home.value.activeScene)
const execution=computed(()=>home.value.activeRun)
const statuses={RUNNING:'执行中',COMPLETED:'已执行',PARTIAL:'部分完成',SUCCEEDED:'成功',PENDING:'等待中',FAILED:'失败',TIMEOUT:'超时',SKIPPED:'跳过'}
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
const windowUseKey='window-use:'+account.value
const windowUse=ref(JSON.parse(localStorage.getItem(windowUseKey)||'{}'))
const listed=computed(()=>{
  if(props.page!=='devices')return visible.value
  const windows=windowControls(home.value.layout,home.value.env)
    .filter(w=>!room.value||w.roomId===room.value)
    .map(w=>({...w,id:'window:'+w.id,windowId:w.id,isWindow:true,online:true}))
  return [...visible.value,...windows]
})
const used=d=>d.isWindow?windowUse.value[d.id]:d.isRobot?job(d).startedAt:d.manualUntil-300000
const subset=computed(()=>{
  if(filter.value==='收藏')return listed.value.filter(d=>stars.value.includes(d.id))
  if(filter.value==='最近使用')return listed.value.filter(d=>used(d)>0).sort((a,b)=>used(b)-used(a)).slice(0,6)
  return listed.value
})
const cards=computed(()=>subset.value.filter(d=>props.page!=='devices'||(roomName(d.roomId)+d.name).toLowerCase().includes(query.value.trim().toLowerCase())))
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

const emit=defineEmits(['open','timers','window'])
const acId=ref('')
const units=computed(()=>{
 const byId=new Map(visible.value.filter(d=>d.type==='airConditioner'&&d.capabilities.targetTemp).map(d=>[d.id,d]))
 return home.value.layout.furniture.map(item=>byId.get(item.id)).filter(Boolean)
})
const ac=computed(()=>units.value.find(d=>d.id===acId.value)||units.value[0])
const acIndex=computed(()=>units.value.indexOf(ac.value))
function switchUnit(step){
 const list=units.value
 acId.value=list[(acIndex.value+step+list.length)%list.length].id
}
function unitName(unit){
 const peers=units.value.filter(d=>d.roomId===unit.roomId)
 return roomName(unit.roomId)+' · '+(peers.length>1?unit.name+' '+(peers.indexOf(unit)+1)+'号':'空调')
}
function withinRange(value){
 const [min,max]=ac.value.capabilities.targetTemp
 return value>=min&&value<=max
}
const current=computed(()=>room.value||ac.value?.roomId||home.value.layout.rooms[0]?.id)
const climate=computed(()=>home.value.env.rooms?.[current.value])
const now=ref(new Date())
const clock=setInterval(()=>{now.value=new Date()},1000)
onBeforeUnmount(()=>clearInterval(clock))
const date=computed(()=>now.value.toLocaleDateString('zh-CN',{month:'long',day:'numeric',weekday:'long'}))
const time=computed(()=>now.value.toLocaleTimeString('zh-CN',{hour12:false,hour:'2-digit',minute:'2-digit',second:'2-digit'}))
function inspect(d){
  if(d.isWindow)emit('window',d.windowId)
  else emit('open',d.id)
}
async function flipWindow(d){
  busy.value=true
  try{
    await api('/windows/'+encodeURIComponent(d.windowId),'PUT',{open:!d.open})
    windowUse.value[d.id]=Date.now()
    localStorage.setItem(windowUseKey,JSON.stringify(windowUse.value))
    await refresh()
    notify(d.name+(d.open?'已关闭':'已打开'))
  }catch(e){notify(e.message,true)}
  finally{busy.value=false}
}
function flip(d){
 if(d.isWindow)return flipWindow(d)
 if(d.isRobot)return emit('open',d.id)
 if(d.state.opening!=null)send([d],'opening',d.state.opening?0:100)
 else send([d],'power',!d.state.power)
}
const on=d=>d.isWindow?d.open:d.isRobot?job(d).status==='清扫中':!!(d.state.power||d.state.opening)
const info=d=>d.isWindow?(d.open?'已打开':'已关闭'):d.isRobot?job(d).status||'待机':!d.online?'离线':d.state.opening!=null?'开合 '+d.state.opening+'%':!on(d)?'已关闭':d.type==='light'?'亮度 '+d.state.brightness+'%':d.state.targetTemp!=null?d.state.targetTemp+'°C':'运行中'
const metric=ref('wh')
const palette=['#166556','#de9150','#6395ba','#98b984','#b681a1','#c4af66','#648983','#988bc4']
const shares=computed(()=>{
 const total=energy.value[metric.value]
 let end=0
 return [...consumers.value].sort((a,b)=>b[1][metric.value]-a[1][metric.value]).map(([id,row],i)=>{
  const pct=total?100*row[metric.value]/total:0,start=end
  end+=pct
  return {id,row,pct,color:palette[i%palette.length],start,end}
 })
})
const ring=computed(()=>energy.value[metric.value]?'conic-gradient('+shares.value.filter(x=>x.pct).map(x=>x.color+' '+x.start+'% '+x.end+'%').join(',')+')':'#e6ebe9')
</script>
<template>
<div v-if="page==='energy'&&energy" class="two usage">
 <div class="panel energy">
  <div class="line"><h2>全屋用电估算</h2><div class="metrics"><button v-for="(label,id) in {wh:'今日',watts:'实时'}" :class="{picked:metric===id}" @click="metric=id">{{label}}</button></div></div>
  <div class="ring" :style="{background:ring}"><div>{{metric==='wh'?'今日用电量':'当前功率'}}<strong>{{metric==='wh'?kwh(energy.wh):energy.watts+' W'}}</strong></div></div>
  <div class="line"><b>今日 {{kwh(energy.wh)}}</b><b>当前 {{energy.watts}} W</b></div>
  <p>按设备详情中的参考功率估算，约每 5 秒更新。</p>
  <div v-for="day in energy.history" class="line">{{day.date}}<span>{{kwh(day.wh)}}</span></div>
 </div>
 <div class="panel energy"><h2>{{metric==='wh'?'今日用电占比':'实时功率占比'}}</h2>
  <div class="consumer-row" v-for="x in shares" :key="x.id">
   <div class="line"><span><i :style="{background:x.color}"></i>{{roomName(device(x.id)?.roomId)}} · {{x.row.name}}</span><span>{{metric==='wh'?kwh(x.row.wh):x.row.watts+' W'}}　{{x.pct.toFixed(1)}}%</span></div>
   <div class="track"><div :style="{background:x.color,width:x.pct+'%'}"></div></div>
  </div>
 </div>
</div>
<template v-else>
 <div class="roomsbar"><button v-for="r in [{id:'',name:'全屋'},...home.layout.rooms]" :class="{chosen:room===r.id}" @click="room=r.id">{{r.name}}</button></div>
 <template v-if="page==='overview'">
  <div class="hero-grid" :style="!current?{gridTemplateColumns:'1fr'}:null">
   <div class="land">
    <small>{{date}}　<time style="font-variant-numeric:tabular-nums">{{time}}</time></small>
    <h2>{{roomName(room)||'我的家'}}</h2>
    <div>{{home.layout.rooms.length}} 个房间　 ·　 {{visible.filter(on).length}} 台设备运行中</div>
    <a href="#/space">查看户型　↗</a>
   </div>
   <div class="thermo panel" v-if="current">
    <div class="line"><b>{{ac?unitName(ac):roomName(current)+' · 室温'}}</b><button v-if="ac" class="switcher" aria-label="空调开关" :class="{on:on(ac)}" :disabled="busy||!ac.online" @click="flip(ac)"></button></div>
    <button v-if="units.length>1" class="unit-arrow prev" aria-label="上一台空调" @click="switchUnit(-1)">‹</button>
    <button v-if="units.length>1" class="unit-arrow next" aria-label="下一台空调" @click="switchUnit(1)">›</button>
    <div class="dial">
     <svg viewBox="0 0 200 155"><path d="M37 143 A84 84 0 1 1 163 143" stroke="#e9efed"/><path d="M37 143 A84 84 0 1 1 163 143" stroke="#278678" pathLength="100" :stroke-dasharray="Math.min(100,Math.max(1,((ac?.state.targetTemp??climate?.indoor??16)-16)*100/14))+' 100'"/></svg>
     <small>{{ac?'设定温度':'当前温度'}}</small><strong>{{ac?.state.targetTemp??(climate?Math.round(climate.indoor*10)/10:'—')}}<sup>°</sup></strong>
     <div v-if="ac"><button v-for="i in [-0.5,0.5]" :aria-label="i<0?'降温 0.5℃':'升温 0.5℃'" :disabled="busy||!ac.online||!withinRange(ac.state.targetTemp+i)" @click="send([ac],'targetTemp',ac.state.targetTemp+i)">{{i<0?'−':'+'}}</button></div>
    </div>
    <a href="#/environment">室温 {{climate?.indoor??'—'}}°C　 ·　湿度 {{climate?.humidity??'—'}}%</a>
    <div v-if="units.length>1" class="unit-bars">
     <button v-for="unit in units" :key="unit.id" :title="unitName(unit)" :aria-label="unitName(unit)" :aria-pressed="ac===unit" @click="acId=unit.id"></button>
    </div>
   </div>
  </div>
  <div class="section-title"><h2>快捷场景</h2><a href="#/scenes">管理场景　›</a></div>
  <div class="scene-row">
   <button v-for="s in [...home.scenes].reverse()" :disabled="busy||!s.enabled" @click="run(s.id)" :class="{active:active?.sceneId===s.id}"><i :class="s.id"><AppIcon :name="({home:'home',away:'away',sleep:'moon'})[s.id]||'scenes'"/></i>{{s.name}}<span>›</span></button>
   <button @click="$emit('timers')"><i><AppIcon name="clock"/></i>定时任务<span>›</span></button>
  </div>
 </template>
 <div v-if="execution&&active" class="running-scene"><button @click="release" :disabled="busy">恢复日常</button><details><summary>{{active.name}} · {{statuses[execution.status]}}</summary><p v-for="s in execution.steps">{{device(s.deviceId)?.name}} {{labels[s.capability]}} {{statuses[s.status]}} {{s.reason}} {{manual(device(s.deviceId))?'已手动调整':''}}</p></details></div>
 <div class="section-title"><h2>{{roomName(room)||'全屋'}}设备</h2><div class="filters"><button v-for="f in ['全部','收藏','最近使用']" @click="filter=f" :class="{picked:filter===f}">{{f}}</button></div>
 <button v-for="v in [true,false]" class="lightbtn" :disabled="busy||!lights.length" @click="send(lights,'power',v)">一键{{v?'开':'关'}}灯</button></div>
 <input class="search-device" v-if="page==='devices'" v-model="query" type="search" placeholder="搜索房间或设备" aria-label="搜索房间或设备">
 <div class="device-grid" :class="{rows:page==='devices'}">
  <article v-for="d in cards" :class="{lit:on(d)}" :key="d.id">
   <div class="line"><i><AppIcon :name="d.isWindow?'window':home.catalog[d.type]?.icon||'devices'"/></i>
    <button class="star" :aria-label="'收藏'+d.name" @click="favorite(d.id)">{{stars.includes(d.id)?'★':'☆'}}</button>
    <button v-if="!d.isRobot" :aria-label="d.name+'开关'" class="switcher" :class="{on:on(d)}" :disabled="busy||!d.online" @click="flip(d)"></button>
   </div>
   <button class="inspect" @click="inspect(d)">{{d.name}}<small>{{roomName(d.roomId)}}　·　{{info(d)}}</small></button>
   <span v-if="page==='devices'" class="more-state">{{d.isWindow?(home.env.weather?.raining?'降雨中 · 可手动开窗':'雨天自动关窗'):d.isRobot?info(d):Object.entries(d.state).filter(([k])=>labels[k]&&k!=='power').slice(0,3).map(([k,v])=>labels[k]+' '+display(v)).join('　')}}</span>
   <button v-if="page==='devices'" class="go" @click="inspect(d)">详情　›</button>
  </article>
 </div>
 <p v-if="!cards.length" class="empty">暂无{{filter==='全部'?'':filter}}设备</p>
 <p class="hint" v-for="tip in advice">{{tip}}</p>
</template>
</template>