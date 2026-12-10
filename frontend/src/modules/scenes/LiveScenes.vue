<script setup>
import {ref,nextTick,onBeforeUnmount} from 'vue'
import {home,role,api,act,refresh,labels,display} from '../../shared/home.js'
const run=ref(null),editor=ref(null),env=ref(null),busy=ref(false),preview=ref(false)
const sceneEditor=ref(null)
const statusLabels={PENDING:'待执行',RUNNING:'执行中',SUCCEEDED:'成功',FAILED:'失败',TIMEOUT:'超时',SKIPPED:'已跳过',COMPLETED:'已完成',PARTIAL:'部分动作未完成'}
const clone = value=>JSON.parse(JSON.stringify(value))
const requestId=()=>crypto.randomUUID()
const environmentFields={indoor:'室温',outdoor:'室外温度',humidity:'湿度',lux:'光照'}
let timer
onBeforeUnmount(()=>clearTimeout(timer))
async function follow(id){
 const data=await act(()=>api('/scene-runs/'+id));if(!data)return
 run.value=data
 if(data.status==='RUNNING')timer=setTimeout(()=>follow(id),500);else await act(refresh)
}
async function launch(sceneId,dry){
 busy.value=true;clearTimeout(timer)
 try{await act(async()=>{const data=await api(dry?'/scenes/preview':'/scenes','POST',{sceneId,requestId:requestId()});preview.value=dry;run.value=data;if(!dry)await follow(data.id)})}finally{busy.value=false}
}
function saveScene(){act(async()=>{await api('/scenes/'+editor.value.id,'PUT',editor.value);editor.value=null;await refresh()})}
function editScene(scene){
 editor.value=scene?clone(scene):{id:requestId(),name:'新场景',enabled:true,actions:[]}
 nextTick(()=>sceneEditor.value?.scrollIntoView({block:'nearest'}))
}
function addAction(){const d=home.value.devices[0];if(!d)return;const cap=Object.keys(d.capabilities)[0];editor.value.actions.push({deviceId:d.id,capability:cap,value:d.capabilities[cap][0],delay:0})}
function caps(a){return home.value.devices.find(d=>d.id===a.deviceId)?.capabilities||{}}
function initAction(a){a.capability=Object.keys(caps(a))[0];a.value=caps(a)[a.capability]?.[0];a.adaptive=false}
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
    <p v-if="role==='member' && !home.scenes.some(s=>s.enabled)" class="panel-empty">还没有可用场景，请联系家庭管理员配置并启用。</p>
    <p v-else-if="role==='admin' && !home.devices.length" class="panel-empty">请先在户型中添加并保存设备，再新建场景。</p>
    <div v-if="home.scenes.length" class="scene-cards">
      <article v-for="s in home.scenes" :key="s.id" class="panel-inset scene-card">
        <div class="scene-summary">
          <strong>{{s.name}}</strong>
          <p v-if="!s.enabled" class="scene-disabled">已停用</p>
          <p>{{s.allLightsAndAirConditionersOff?'关闭全屋灯光和空调':s.actions.length+' 项动作'}}</p>
          <p v-if="s.allLightsAndAirConditionersOff && s.actions.length">另有 {{s.actions.length}} 项自定义动作</p>
        </div>
        <div class="panel-actions">
          <button :disabled="busy||!s.enabled" @click="launch(s.id,true)">预演</button>
          <button class="primary-button" :disabled="busy||!s.enabled" @click="launch(s.id,false)">执行</button>
          <button v-if="role==='admin'" @click="editScene(s)">配置</button>
        </div>
      </article>
    </div>
    <form v-if="editor" ref="sceneEditor" class="panel-inset scene-editor" @submit.prevent="saveScene">
      <h3>场景配置</h3>
      <div class="panel-fields">
        <label>场景名称<input v-model="editor.name" required></label>
        <label>最低触发室温<input type="number" :value="editor.minIndoor" @input="$event.target.value===''?delete editor.minIndoor:editor.minIndoor=+$event.target.value"></label>
        <label class="check-field"><input type="checkbox" v-model="editor.enabled">启用</label>
        <label v-if="editor.id==='away'" class="check-field full-width"><input type="checkbox" v-model="editor.allLightsAndAirConditionersOff">关闭全屋灯光和空调</label>
      </div>
      <div v-for="(a,i) in editor.actions" :key="i" class="panel-fields scene-action-fields">
        <label>设备<select v-model="a.deviceId" @change="initAction(a)"><option v-for="d in home.devices" :key="d.id" :value="d.id">{{deviceName(d.id)}}</option></select></label>
        <label>属性<select v-model="a.capability" @change="a.value=caps(a)[a.capability][0]"><option v-for="(_,k) in caps(a)" :key="k" :value="k">{{labels[k]||k}}</option></select></label>
        <label>设定值
          <input v-if="typeof caps(a)[a.capability]?.[0]==='number'" type="number" step="any" v-model.number="a.value">
          <select v-else v-model="a.value"><option v-for="v in caps(a)[a.capability]" :key="v" :value="v">{{display(v)}}</option></select>
        </label>
        <label>延时（秒）<input type="number" min="0" max="300" v-model.number="a.delay"></label>
        <div class="panel-actions full-width">
          <label v-if="caps(a).targetTemp" class="check-field"><input type="checkbox" v-model="a.adaptive">动态调温</label>
          <button type="button" @click="editor.actions.splice(i,1)">移除动作</button>
        </div>
      </div>
      <div class="panel-actions">
        <button type="button" :disabled="!home.devices.length" @click="addAction">添加动作</button>
        <button class="primary-button" :disabled="!editor.actions.length && !editor.allLightsAndAirConditionersOff">保存</button>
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
            <p>{{labels[a.capability]||a.capability}} {{display(a.value)}}</p>
          </div>
          <span class="scene-step-status" :class="{failed:['FAILED','TIMEOUT'].includes(a.status)}">{{statusLabels[a.status]||'状态未知'}}</span>
          <p v-if="a.reason" class="scene-step-reason">{{a.reason}}</p>
          <button v-if="!preview&&['FAILED','TIMEOUT'].includes(a.status)" @click="act(async()=>{run=await api('/scene-runs/'+run.id+'/retry/'+index,'POST');await refresh()})">重试此项</button>
        </li>
      </ol>
    </div>
  </section>
  <section class="panel live scene-panel">
    <header class="scene-heading">
      <h2>环境与自动规则</h2>
      <button v-if="role==='admin'" :aria-expanded="!!env" aria-controls="environment-editor" @click="env=env?null:{...home.env}">设置模拟环境</button>
    </header>
    <p>{{home.env.season}}季 · {{home.env.occupied?'有人':'无人'}}</p>
    <dl class="panel-fields environment-values">
      <div v-for="(label,k) in environmentFields" :key="k">
        <dt>{{label}}</dt><dd>{{home.env[k]}} {{k==='humidity'?'%':k==='lux'?'lx':'°C'}}</dd>
      </div>
    </dl>
    <details class="environment-rules">
      <summary>自动规则说明</summary>
      <p>无人优先关闭设备，有人时低照度开灯、高湿除湿。手动控制后暂停该设备自动调节 5 分钟。</p>
    </details>
    <form v-if="env" id="environment-editor" class="panel-inset panel-fields" @submit.prevent="act(async()=>{await api('/env/latest','PUT',env);env=null;await refresh()})">
      <label class="full-width">季节<select v-model="env.season"><option v-for="s in ['春','夏','秋','冬']" :key="s">{{s}}</option></select></label>
      <label v-for="(label,k) in environmentFields" :key="k">{{label}}<input type="number" v-model.number="env[k]"></label>
      <label v-for="(label,k) in {occupied:'有人',sampling:'持续采样',auto:'自动规则'}" :key="k" class="check-field"><input type="checkbox" v-model="env[k]">{{label}}</label>
      <div class="panel-actions full-width"><button class="primary-button">保存环境</button></div>
    </form>
  </section>
</template>

<style scoped>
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
.environment-values {gap:8px;}
.environment-values div {min-width:0;padding:8px 10px;border-radius:8px;background:#f8faf6;}
.environment-values dt {color:var(--muted);font-size:12px;}
.environment-values dd {font-size:14px;font-weight:600;overflow-wrap:anywhere;}
.environment-rules {font-size:13px;}
.environment-rules p {margin-top:7px;}
</style>
