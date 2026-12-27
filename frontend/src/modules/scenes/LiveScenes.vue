<script setup>
import {computed,ref,nextTick,onBeforeUnmount} from 'vue'
import {home,role,api,act,refresh,labels,display} from '../../shared/home.js'
const run=ref(null),editor=ref(null),busy=ref(false),preview=ref(false)
const selectedRoom=defineModel({type:String,default:''})
const sceneEditor=ref(null)
const active=computed(()=>home.value.activeScene || {})
const canSmart=a=>{
 const d=home.value.devices.find(d=>d.id===a.deviceId)
 const icon=home.value.catalog[d?.type]?.icon
 return d?.capabilities.power?.includes(true)&&d.capabilities.power.includes(false)
   &&(icon==='light'||(icon==='cooling'&&d.capabilities.mode&&d.capabilities.targetTemp))
}
function method(a){return a.smart?'smart':a.adaptive?'adaptive':'fixed'}
function changeMethod(a,value){
 a.smart=value==='smart'
 a.adaptive=value==='adaptive'
 if(value==='fixed' && !caps(a)[a.capability])initAction(a)
}
const conflict=computed(()=>{
 const actions=editor.value?.actions||[]
 return actions.some(a=>a.smart&&(editor.value.allLightsAndAirConditionersOff||actions.some(b=>a!==b&&a.deviceId===b.deviceId)))
})
async function release(){
 busy.value=true
 clearTimeout(timer)
 try{await act(async()=>{
   await api('/scene-runs/'+active.value.runId+'/active','DELETE')
   run.value=null
   await refresh()
 })}finally{busy.value=false}
}
const statusLabels={PENDING:'待执行',RUNNING:'执行中',SUCCEEDED:'成功',FAILED:'失败',TIMEOUT:'超时',SKIPPED:'已跳过',COMPLETED:'已完成',PARTIAL:'部分动作未完成'}
const clone = value=>JSON.parse(JSON.stringify(value))
const requestId=()=>crypto.randomUUID()
let timer
onBeforeUnmount(()=>clearTimeout(timer))
async function follow(id){
 const data=await act(()=>api('/scene-runs/'+id));if(!data)return
 run.value=data
 if(data.status==='RUNNING')timer=setTimeout(()=>follow(id),500);else await act(refresh)
}
async function launch(sceneId,dry){
 busy.value=true;clearTimeout(timer)
 try{await act(async()=>{const data=await api(dry?'/scenes/preview':'/scenes','POST',{sceneId,requestId:requestId()});preview.value=dry;run.value=data;if(!dry){await refresh();await follow(data.id)}})}finally{busy.value=false}
}
function saveScene(){act(async()=>{await api('/scenes/'+editor.value.id,'PUT',editor.value);editor.value=null;await refresh()})}
function editScene(scene){
 editor.value=scene?clone(scene):{id:requestId(),name:'新场景',enabled:true,actions:[]}
 nextTick(()=>sceneEditor.value?.scrollIntoView({block:'nearest'}))
}
function addAction(){const d=home.value.devices[0];if(!d)return;const cap=Object.keys(d.capabilities)[0];editor.value.actions.push({deviceId:d.id,capability:cap,value:d.capabilities[cap][0],delay:0})}
function caps(a){return home.value.devices.find(d=>d.id===a.deviceId)?.capabilities||{}}
function initAction(a){a.capability=Object.keys(caps(a))[0];a.value=caps(a)[a.capability]?.[0];a.adaptive=false;a.smart=false}
function deviceName(id){
 const device=home.value.devices.find(d=>d.id===id)
 if(!device)return '已移除的设备'
 const room=home.value.layout.rooms.find(r=>r.id===device.roomId)
 return room?`${room.name} · ${device.name}`:device.name
}
</script>
<template>
  <section id="scenes" class="panel live scene-panel">
    <header class="scene-heading">
      <h2>场景策略</h2>
      <button v-if="role==='admin'" :disabled="!home.devices.length" @click="editScene()">新建场景</button>
    </header>
    <div v-if="active.runId" class="active-scene">
      <div class="scene-heading"><strong>当前场景 · {{active.name}}</strong><button :disabled="busy" @click="release">恢复日常</button></div>
      <p>恢复日常后解除场景接管，取消待执行动作，设备按全屋设置运行。</p>
    </div>
    <p v-if="role==='member' && !home.scenes.some(s=>s.enabled)" class="panel-empty">还没有可用场景，请联系家庭管理员配置并启用。</p>
    <p v-else-if="role==='admin' && !home.devices.length" class="panel-empty">请先在户型中添加并保存设备，再新建场景。</p>
    <div v-if="home.scenes.length" class="scene-cards">
      <article v-for="s in home.scenes" :key="s.id" class="panel-inset scene-card">
        <div class="scene-summary">
          <strong>{{s.name}}</strong>
          <p v-if="s.actions.some(a=>a.smart)">含智能调节</p>
          <p v-if="!s.enabled" class="scene-disabled">已停用</p>
          <p>{{s.allLightsAndAirConditionersOff?'关闭全屋灯光和空调':s.actions.length+' 项动作'}}</p>
          <p v-if="s.allLightsAndAirConditionersOff && s.actions.length">另有 {{s.actions.length}} 项自定义动作</p>
        </div>
        <div class="panel-actions">
          <button :disabled="busy||!s.enabled" @click="launch(s.id,true)">预演</button>
          <button class="primary-button" :disabled="busy||!s.enabled" @click="launch(s.id,false)">执行</button>
          <button v-if="role==='admin'" @click="editScene(s)">配置</button>
        </div>
        <div v-if="!editor&&!run&&s.actions.length" class="scene-outline">
          <div v-for="(a,i) in s.actions.slice(0,3)" :key="i">
            <span>{{deviceName(a.deviceId)}}</span>
            <b>{{a.delay?'延时 '+a.delay+' 秒 · ':''}}{{a.smart?'智能调节':a.adaptive?'季节调温':(labels[a.capability]||a.capability)+' '+display(a.value)}}</b>
          </div>
          <small v-if="s.actions.length>3">另有 {{s.actions.length-3}} 项，预演查看全部</small>
        </div>
      </article>
    </div>
    <form v-if="editor" ref="sceneEditor" class="panel-inset scene-editor" @submit.prevent="saveScene">
      <h3>场景配置</h3>
      <div class="panel-fields">
        <label>场景名称<input v-model="editor.name" required></label>
        <label>所在房间最低室温<input type="number" :value="editor.minIndoor" @input="$event.target.value===''?delete editor.minIndoor:editor.minIndoor=+$event.target.value"></label>
        <label class="check-field"><input type="checkbox" v-model="editor.enabled">启用</label>
        <label v-if="editor.id==='away'" class="check-field full-width"><input type="checkbox" v-model="editor.allLightsAndAirConditionersOff">关闭全屋灯光和空调</label>
      </div>
      <div v-for="(a,i) in editor.actions" :key="i" class="panel-fields scene-action-fields">
        <label class="full-width">设备<select v-model="a.deviceId" @change="initAction(a)"><option v-for="d in home.devices" :key="d.id" :value="d.id">{{deviceName(d.id)}}</option></select></label>
        <label v-if="canSmart(a)">控制方式
          <select :value="method(a)" @change="changeMethod(a,$event.target.value)">
            <option value="fixed">手动设置</option>
            <option value="smart">智能调节</option>
            <option v-if="home.devices.find(d=>d.id===a.deviceId)?.type==='airConditioner'" value="adaptive">季节动态调温</option>
          </select>
        </label>
        <label>延时（秒）<input type="number" min="0" max="300" v-model.number="a.delay"></label>
        <p v-if="a.smart" class="full-width">跟随本房间已启用的规则和阈值。全屋自动化关闭时也单独生效，需开启持续采样。<a href="#/automation" @click="selectedRoom=home.devices.find(d=>d.id===a.deviceId)?.roomId">查看规则 →</a></p>
        <p v-else-if="a.adaptive" class="full-width">执行时按季节、室内外温度和湿度计算一次。场景期间保留计算结果。</p>
        <template v-else>
          <label>属性<select v-model="a.capability" @change="a.value=caps(a)[a.capability][0]"><option v-for="(_,k) in caps(a)" :key="k" :value="k">{{labels[k]||k}}</option></select></label>
          <label>设定值
            <input v-if="typeof caps(a)[a.capability]?.[0]==='number'" type="number" step="any" :min="caps(a)[a.capability][0]" :max="caps(a)[a.capability][1]" required v-model.number="a.value">
            <select v-else v-model="a.value"><option v-for="v in caps(a)[a.capability]" :key="v" :value="v">{{display(v)}}</option></select>
          </label>
          <p v-if="canSmart(a)" class="full-width">动作成功后暂停该设备的自动规则，直到切换场景或恢复日常。</p>
        </template>
        <div class="panel-actions full-width">
          <button type="button" @click="editor.actions.splice(i,1)">移除动作</button>
        </div>
      </div>
      <p v-if="conflict" role="alert">同一设备不能同时使用智能调节和其他动作。全屋关闭与智能调节也不能同时启用。</p>
      <div class="panel-actions">
        <button type="button" :disabled="!home.devices.length" @click="addAction">添加动作</button>
        <button class="primary-button" :disabled="conflict || (!editor.actions.length && !editor.allLightsAndAirConditionersOff)">保存</button>
        <button type="button" @click="editor=null">取消</button>
      </div>
    </form>
    <div v-if="run" class="scene-result">
      <div class="scene-heading">
        <h3>{{preview?'预演结果':'执行记录'}}</h3>
        <p v-if="!preview" role="status">{{statusLabels[run.status]||'状态未知'}}</p>
      </div>
      <p v-if="!run.steps.length">当前没有符合条件的设备。</p>
      <ol v-else>
        <li v-for="(a,index) in run.steps" :key="index">
          <div class="scene-step-values">
            <strong>{{deviceName(a.deviceId)}}</strong>
            <p v-if="a.smart">智能调节</p>
            <p v-else>{{labels[a.capability]||a.capability}} {{display(a.value)}}</p>
          </div>
          <span class="scene-step-status" :class="{failed:['FAILED','TIMEOUT'].includes(a.status)}">{{statusLabels[a.status]||'状态未知'}}</span>
          <p v-if="a.reason" class="scene-step-reason">{{a.reason}}</p>
          <button v-if="!preview && run.id===active.runId && ['FAILED','TIMEOUT'].includes(a.status)" @click="act(async()=>{run=await api('/scene-runs/'+run.id+'/retry/'+index,'POST');await refresh()})">重试此项</button>
        </li>
      </ol>
    </div>
  </section>
</template>

<style scoped>
.active-scene{padding:12px;border-radius:10px;background:var(--tint)}
.active-scene p{margin-top:7px}
.scene-editor a,.active-scene strong{color:var(--accent)}
.scene-editor [role=alert]{color:#963909}
.scene-panel,.scene-cards,.scene-editor,.scene-result {display:grid;gap:12px;}
.scene-heading,.scene-card {display:flex;justify-content:space-between;align-items:center;gap:8px 12px;flex-wrap:wrap;}
.scene-summary {min-width:0;flex:1 1 125px;overflow-wrap:anywhere;}
.scene-summary strong {font-size:15px;}
.scene-summary p {margin-top:3px;}
.scene-summary .scene-disabled {color:#765035;}
.scene-action-fields {padding:10px 0;border-top:1px solid var(--line);}
.scene-result ol {display:grid;gap:8px;margin:0;padding:0;list-style:none;}
.scene-result li {display:grid;grid-template-columns:minmax(0,1fr) auto;align-items:start;gap:5px 12px;padding:10px 0;border-top:1px solid var(--line);overflow-wrap:anywhere;}
.scene-step-status {color:var(--accent);font-size:13px;font-weight:600;}
.scene-step-status.failed {color:#805137;}
.scene-step-reason {grid-column:1 / -1;}
.scene-result li button {justify-self:start;}
.scene-outline{flex-basis:100%;border-top:1px solid var(--line);padding-top:5px;font-size:13px;color:var(--muted)}
.scene-outline div{display:flex;align-items:baseline;justify-content:space-between;gap:8px;padding:4px 0;overflow-wrap:anywhere}
.scene-outline b{font-weight:500;color:var(--accent);text-align:right}
.scene-card .panel-actions{margin-left:auto}
</style>
