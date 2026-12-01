<script setup>
import {ref,onBeforeUnmount} from 'vue'
import {home,role,api,act,refresh,labels,display} from '../../shared/home.js'
const run=ref(null),editor=ref(null),env=ref(null),busy=ref(false),preview=ref(false)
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
 try{await act(async()=>{preview.value=dry;const data=await api(dry?'/scenes/preview':'/scenes','POST',{sceneId,requestId:requestId()});run.value=data;if(!dry)await follow(data.id)})}finally{busy.value=false}
}
function saveScene(){act(async()=>{await api('/scenes/'+editor.value.id,'PUT',editor.value);editor.value=null;await refresh()})}
function addAction(){const d=home.value.devices[0];if(!d)return;const cap=Object.keys(d.capabilities)[0];editor.value.actions.push({deviceId:d.id,capability:cap,value:d.capabilities[cap][0],delay:0})}
function caps(a){return home.value.devices.find(d=>d.id===a.deviceId)?.capabilities||{}}
function initAction(a){a.capability=Object.keys(caps(a))[0];a.value=caps(a)[a.capability]?.[0];a.adaptive=false}
</script>
<template><section id="scenes" class="panel live"><h2>场景策略</h2><div class="scene-cards"><article v-for="s in home.scenes"><strong>{{s.name}}</strong><p>{{s.actions.length}} 项动作 · {{s.enabled?'已启用':'已停用'}}</p><button :disabled="busy||!s.enabled" @click="launch(s.id,true)">预演</button><button :disabled="busy||!s.enabled" @click="launch(s.id,false)">执行</button><button v-if="role==='admin'" @click="editor=clone(s)">配置</button></article></div>
<button v-if="role==='admin'" @click="editor={id:requestId(),name:'新场景',enabled:true,actions:[]}">新建场景</button><form v-if="editor" @submit.prevent="saveScene"><label>场景名称<input v-model="editor.name" required></label><label><input type="checkbox" v-model="editor.enabled">启用</label><label>最低触发室温<input type="number" :value="editor.minIndoor" @input="$event.target.value===''?delete editor.minIndoor:editor.minIndoor=+$event.target.value"></label>
<div class="controls" v-for="(a,i) in editor.actions"><select v-model="a.deviceId" @change="initAction(a)"><option v-for="d in home.devices" :value="d.id">{{d.name}}</option></select><select v-model="a.capability" @change="a.value=caps(a)[a.capability][0]"><option v-for="(_,k) in caps(a)" :value="k">{{labels[k]||k}}</option></select>
<input v-if="typeof caps(a)[a.capability]?.[0]==='number'" type="number" step="any" v-model.number="a.value"><select v-else v-model="a.value"><option v-for="v in caps(a)[a.capability]" :value="v">{{display(v)}}</option></select><label>延时秒<input type="number" min="0" max="300" v-model.number="a.delay"></label><label v-if="caps(a).targetTemp"><input type="checkbox" v-model="a.adaptive">动态调温</label><button type="button" @click="editor.actions.splice(i,1)">移除</button></div>
<button type="button" @click="addAction">添加动作</button><button>保存</button><button type="button" @click="editor=null">取消</button></form>
<div v-if="run"><h3>{{preview?'预演结果':'执行记录'}}</h3><ol><li v-for="(a,index) in run.steps">{{home.devices.find(d=>d.id===a.deviceId)?.name}} · {{labels[a.capability]||a.capability}} {{display(a.value)}} · {{a.status}} {{a.reason}} <button v-if="!preview&&['FAILED','TIMEOUT'].includes(a.status)" @click="act(async()=>{run=await api('/scene-runs/'+run.id+'/retry/'+index,'POST');await refresh()})">重试此项</button></li></ol></div>
</section><section class="panel live"><h2>环境与自动规则</h2><p>{{home.env.season}}季 · 室内 {{home.env.indoor}}°C · 室外 {{home.env.outdoor}}°C · 湿度 {{home.env.humidity}}% · 光照 {{home.env.lux}} lx · {{home.env.occupied?'有人':'无人'}}</p><p>无人优先关闭设备，有人时低照度开灯、高湿除湿。手动控制后暂停该设备自动调节 5 分钟。</p>
<button v-if="role==='admin'" @click="env={...home.env}">设置模拟环境</button><form v-if="env" class="controls" @submit.prevent="act(async()=>{await api('/env/latest','PUT',env);env=null;await refresh()})"><select v-model="env.season"><option v-for="s in ['春','夏','秋','冬']">{{s}}</option></select><label v-for="(label,k) in {indoor:'室温',outdoor:'室外温度',humidity:'湿度',lux:'光照'}">{{label}}<input type="number" v-model.number="env[k]"></label><label v-for="(label,k) in {occupied:'有人',sampling:'持续采样',auto:'自动规则'}"><input type="checkbox" v-model="env[k]">{{label}}</label><button>保存环境</button></form></section>
</template>
