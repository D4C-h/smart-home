<script setup>
import {computed,ref,watch} from 'vue'
import {home,role,selected,api,act,refresh,labels,display,controls,robotBusy,robotCommand} from '../../shared/home.js'
import { robotLabel, canResume, canClearTrail } from '../space/robotMotion.js'
import {notify} from '../../shared/notices.js'
import TemperatureTrend from './TemperatureTrend.vue'
defineProps({layoutDirty:Boolean,inline:Boolean})
const current=computed(()=>controls.value.find(v=>v.id===selected.value))
const robot=computed(()=>current.value?.isRobot ? home.value.robots?.[selected.value] || {} : null)
const cleaning=computed(()=>robot.value?.status==='清扫中')
const d=computed(()=>robot.value ? null : current.value), logs=ref([]), result=ref(''), pending=ref(false),key=ref('')
const values=ref({})
watch([selected,()=>d.value?.statusVersion],async([id],previous)=>{
  values.value={...d.value?.state}
  if(id!==previous?.[0])result.value=''
  if(!d.value){logs.value=[];return}
  const rows=await act(()=>api('/devices/'+id+'/state-logs'))
  if(selected.value===id)logs.value=rows||[]
},{immediate:true})
const rating=computed(()=>home.value?.ratedWatts?.[selected.value])
const watts=ref(),savingRating=ref(false)
watch([selected,rating],()=>watts.value=rating.value,{immediate:true})
async function saveRating(){
 const id=selected.value
 savingRating.value=true
 try{
  await act(async()=>{
   await api('/devices/'+encodeURIComponent(id)+'/rating','PUT',{watts:watts.value})
   notify('参考功率已保存')
   await refresh()
  })
 }finally{savingRating.value=false}
}
const roomIds=ref([])
watch(selected,()=>roomIds.value=[])
watch(()=>home.value.layout.version,()=>{
  roomIds.value=roomIds.value.filter(id=>home.value.layout.rooms.some(r=>r.id===id))
})
const locked=computed(()=>cleaning.value||canResume(robot.value||{})||robot.value?.status==='归位中')
const scope=computed(()=>locked.value?robot.value?.roomIds||[]:roomIds.value)
const presets=[['阅读',85,4500],['暖光',55,3000],['夜灯',12,2700]]
async function preset(brightness,colorTemp){
  pending.value=true
  const id=selected.value
  try{
    await act(async()=>{
      const results=[]
      for(const [capability,value] of [['power',true],['brightness',brightness],['colorTemp',colorTemp]]){
        const out=await api('/devices/'+id+'/commands','POST',{requestId:crypto.randomUUID(),capability,value},true)
        if(out.status!=='SUCCEEDED')results.push(out.reason||'未确认')
      }
      result.value=results.length?'已确认 '+(3-results.length)+'/3 · '+results[0]:'灯光预设已确认'
      notify(result.value,!!results.length)
      await refresh()
    })
  }finally{pending.value=false}
}
const minutes=ref(60)
const numeric=computed(()=>Object.keys(d.value?.state||{}).filter(k=>typeof d.value.state[k]==='number'))
const history=computed(()=>{
  const k=numeric.value.includes(key.value)?key.value:numeric.value[0]||'power'
  return logs.value.filter(s=>s.time>=Date.now()-minutes.value*60000).reverse().slice(-80).map(s=>Number(s.state[k])).filter(Number.isFinite)
})
const points=computed(()=>{const v=history.value,lo=Math.min(...v),hi=Math.max(...v);return v.map((n,i)=>[5+i*230/Math.max(1,v.length-1),60-(n-lo)*50/(hi-lo||1)].join(',')).join(' ')})
async function command(k){
  pending.value=true
  try{await act(async()=>{const out=await api('/devices/'+selected.value+'/commands','POST',{requestId:crypto.randomUUID(),capability:k,value:values.value[k]});await refresh();result.value=out.status==='SUCCEEDED'?'设备已确认':out.reason||'未确认'})}finally{pending.value=false}
}
async function simulate(mode){await act(async()=>{await api('/devices/'+selected.value+'/simulator','PUT',{online:mode!=='离线',fault:mode==='离线'?'正常':mode});await refresh()})}
</script>
<template>
  <section :id="inline?'walk-devices':'devices'" class="panel live device-panel">
    <h2>{{inline?current?.name:"设备控制"}}</h2>
    <p v-if="!current" class="panel-empty">从家具库添加一台设备即可开始控制。</p>
    <template v-else>
      <label v-if="!inline">选择设备<select v-model="selected">
        <option v-for="v in controls" :key="v.id" :value="v.id">{{home.layout.rooms.find(r=>r.id===v.roomId)?.name}} · {{v.name}}</option>
      </select></label>
      <p v-if="home.activeScene?.devices?.[selected]" class="device-receipt">
        {{home.activeScene.name}} · {{current.manualUntil>home.serverTime && current.manualUntil-300000>home.activeRun?.startedAt?'手动优先':home.activeScene.devices[selected]==='smart'?'智能调节':'场景接管，自动规则已暂停'}}
      </p>
      <form v-if="rating!=null && role==='admin'" class="device-setting rating" @submit.prevent="saveRating">
        <label>参考功率 (W)<strong>当前 {{rating}} W</strong></label>
        <input aria-label="参考功率" type="number" step="0.1" min="0" max="100000" required v-model.number="watts">
        <button :disabled="savingRating||watts===rating">保存功率</button>
      </form>
      <p v-else-if="rating!=null" class="device-receipt">参考功率 {{rating}} W</p>
      <template v-if="robot">
        <div class="device-meta">
          <span><i class="status-dot" aria-hidden="true"></i>{{robot.status || '待机'}}</span>
          <span>电量 {{robot.battery ?? 100}}%</span>
        </div>
        <div class="device-settings">
          <div class="device-setting">
            <div class="full">
              <strong>清扫范围 · {{scope.length?scope.map(id=>home.layout.rooms.find(r=>r.id===id)?.name).join('、'):'全屋'}}</strong>
              <div v-if="!locked" class="panel-actions">
                <button @click="roomIds=[]" :class="{'primary-button':!roomIds.length}">全屋</button>
                <label v-for="room in home.layout.rooms" :key="room.id" class="check-field"><input type="checkbox" v-model="roomIds" :value="room.id">{{room.name}}</label>
              </div>
            </div>
            <label>清扫进度<strong v-if="robot.route?.length && !robot.routeStale && !['归位中','已归位'].includes(robot.status)">{{Math.round(100*robot.index/Math.max(1,robot.route.length-1))}}%<span v-if="cleaning"> · 约 {{Math.ceil((robot.route.length-1-robot.index)/120)}} 分钟</span></strong></label>
            <div class="robot-action panel-actions">
              <button class="primary-button" :disabled="robotBusy || robot.status==='归位中' || (layoutDirty && !cleaning)"
                @click="act(()=>robotCommand(selected,cleaning?'stop':'start',locked?[]:roomIds))">{{robotLabel(robot)}}</button>
              <button v-if="cleaning || canResume(robot)" :disabled="robotBusy" @click="act(()=>robotCommand(selected,'dock'))">归位</button>
            </div>
          </div>
          <div v-if="canClearTrail(robot)" class="device-setting">
            <span>清扫轨迹</span>
            <button class="robot-action" :disabled="robotBusy" @click="act(()=>robotCommand(selected,'clear'))">清除轨迹</button>
          </div>
        </div>
        <p v-if="layoutDirty && !cleaning" class="device-receipt">请先保存或放弃布局修改，再启动清扫。</p>
        <p v-else-if="robot.reason" class="device-receipt">{{robot.reason}}</p>
        <p v-else-if="robot.trailCleared && !robot.routeStale" class="device-receipt" role="status">轨迹已清除</p>
        <details v-if="robot.history?.length">
          <summary>清扫记录 · 最近 {{robot.history.length}} 次</summary>
          <p v-for="h in [...robot.history].reverse()" :key="h.finishedAt">
            {{new Date(h.finishedAt).toLocaleString()}} · {{h.roomIds?.map(id=>home.layout.rooms.find(r=>r.id===id)?.name||id).join('、')||'全屋'}}
            · 用时 {{Math.ceil((h.finishedAt-h.startedAt)/1000)}} 秒
          </p>
        </details>
      </template>
      <template v-else>
      <div class="device-meta">
        <span><i class="status-dot" :class="{offline:!d.online}" aria-hidden="true"></i>{{d.online?'在线':'离线'}}</span>
        <p>最近确认 {{new Date(d.updatedAt).toLocaleTimeString()}}</p>
      </div>
      <p v-if="d.capabilities.freezerTemp" class="device-receipt"><strong v-if="d.doorOpenedAt">已开门 {{Math.floor((home.serverTime-d.doorOpenedAt)/1000)}} 秒 · </strong>冷藏 {{d.temperature??'采样中'}} °C · 冷冻 {{d.freezerActual??'采样中'}} °C</p>
      <div v-if="d.type==='light'&&d.capabilities.brightness&&d.capabilities.colorTemp" class="panel-actions">
        <button v-for="[name,b,c] in presets" :key="name" :disabled="pending" @click="preset(b,c)">{{name}}</button>
      </div>
      <div class="device-settings" aria-label="设备参数">
        <div v-for="(range,k) in d.capabilities" :key="k" class="device-setting">
          <label :for="(inline?'walk-setting-':'device-setting-')+k">{{k==='targetTemp'&&d.capabilities.freezerTemp?'冷藏温度':labels[k]||k}}<strong>当前 {{display(d.state[k])}}</strong></label>
          <input v-if="typeof range[0]==='number'" :id="(inline?'walk-setting-':'device-setting-')+k" type="number" step="any" :min="range[0]" :max="range[1]" v-model.number="values[k]">
          <select v-else :id="(inline?'walk-setting-':'device-setting-')+k" v-model="values[k]"><option v-for="v in range" :key="v" :value="v">{{display(v)}}</option></select>
          <button :disabled="pending" :aria-label="'下发 '+(labels[k]||k)" @click="command(k)">下发</button>
        </div>
      </div>
      <p class="device-receipt" role="status">{{result}}</p>
      <TemperatureTrend v-if="typeof d.state.targetTemp==='number'" :key="d.id" :device="d"/>
      <details class="panel-inset device-history">
        <summary>历史曲线与回执</summary>
        <div class="panel-fields">
          <label>时间范围<select v-model.number="minutes"><option :value="10">近十分钟</option><option :value="60">近一小时</option><option :value="1440">近一天</option></select></label>
          <label v-if="numeric.length">记录属性<select v-model="key"><option value="">首个数值属性</option><option v-for="k in numeric" :key="k" :value="k">{{labels[k]||k}}</option></select></label>
        </div>
        <svg v-if="history.length" class="device-history-chart" viewBox="0 0 240 68" role="img" aria-label="设备确认值历史曲线"><polyline :points="points" fill="none" stroke="#267350" stroke-width="2"/><circle v-for="p in points.split(' ')" :key="p" :cx="p.split(',')[0]" :cy="p.split(',')[1]" r="2" fill="#267350"/></svg>
        <p>{{history.length}} 次确认记录</p>
      </details>
      <label v-if="role==='admin'" class="simulator-field">设备模拟器<select :value="d.online?d.fault:'离线'" @change="simulate($event.target.value)"><option v-for="v in ['正常','离线','失败','超时']" :key="v">{{v}}</option></select></label>
      </template>
    </template>
  </section>
</template>

<style scoped>
.device-panel {display:grid;gap:14px;}
.device-meta,.device-meta span {display:flex;align-items:center;gap:7px;}
.device-meta {justify-content:space-between;flex-wrap:wrap;font-size:13px;}
.device-setting .full{grid-column:1/-1;display:grid;gap:8px}
.device-setting .check-field{display:flex;gap:4px}
.robot-action {grid-column:2 / -1;justify-self:end;}
.device-settings {border-block:1px solid var(--line);}
.device-setting {display:grid;grid-template-columns:minmax(0,1.15fr) minmax(0,.85fr) auto;align-items:center;gap:10px;padding:9px 0;}
.device-setting+.device-setting {border-top:1px solid var(--line);}
.device-setting label {gap:0;overflow-wrap:anywhere;}
.device-setting strong {color:var(--accent);font-size:12px;font-weight:600;}
.device-panel .device-receipt {padding:8px 11px;background:var(--tint);border-radius:8px;color:var(--accent);}
.device-panel .device-receipt:empty {position:absolute;width:1px;height:1px;overflow:hidden;padding:0;}
.device-history .panel-fields {margin:12px 0 9px;}
.device-history-chart {display:block;width:100%;height:80px;margin-bottom:8px;}
.simulator-field {padding-top:10px;border-top:1px solid var(--line);}
.device-setting.rating{margin:12px 0;grid-template-columns:minmax(0,1fr) 90px auto}
</style>
