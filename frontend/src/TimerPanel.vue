<script setup>
import {computed,ref,watch} from 'vue'
import {home,role,selected,api,act,refresh,labels,display} from './shared/home.js'
import {notify} from './shared/notices.js'
defineEmits(['close'])
const kind=ref('device'),id=ref(selected.value),cap=ref(''),value=ref(null)
const mode=ref('delay'),delay=ref(60),at=ref(''),daily=ref(false),busy=ref(false)
const options=computed(()=>kind.value==='device'?home.value.devices:home.value.scenes.filter(s=>s.enabled))
const target=computed(()=>options.value.find(d=>d.id===id.value))
const range=computed(()=>target.value?.capabilities?.[cap.value])
const roomName=id=>home.value.layout.rooms.find(r=>r.id===id)?.name
const date=t=>new Date(t).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',hour12:false})
watch([kind,()=>options.value.map(d=>d.id).join(',')],()=>{
  if(!target.value)id.value=options.value[0]?.id||''
},{immediate:true})
function reset(){
  cap.value=Object.keys(target.value?.capabilities||{})[0]||''
  value.value=range.value?.[0]
}
watch([kind,id],reset,{immediate:true})
async function change(path,method,payload,message){
  busy.value=true
  try{await act(async()=>{
    await api('/timers'+path,method,payload)
    notify(message)
    await refresh()
  })}finally{busy.value=false}
}
function create(){
  const action={kind:kind.value,id:id.value}
  if(kind.value==='device')Object.assign(action,{capability:cap.value,value:value.value})
  const timing=mode.value==='at'?{at:at.value}:{delaySeconds:delay.value}
  change('','POST',{action,...timing,daily:daily.value},'定时任务已创建')
}
</script>
<template>
<aside class="drawer panel live timers" aria-label="定时任务">
  <div class="panel-heading"><h2>定时任务</h2><button @click="$emit('close')">关闭</button></div>
  <form @submit.prevent="create" class="panel-fields">
    <label>动作类型<select v-model="kind"><option value="device">控制设备</option><option value="scene">执行场景</option></select></label>
    <label>选择目标<select required v-model="id"><option v-for="d in options" :key="d.id" :value="d.id">{{d.roomId?roomName(d.roomId)+' · ':''}}{{d.name}}</option></select></label>
    <template v-if="range">
      <label>属性<select v-model="cap" @change="value=range[0]"><option v-for="(_,k) in target.capabilities" :key="k" :value="k">{{labels[k]||k}}</option></select></label>
      <label>设定值
        <input v-if="typeof range[0]==='number'" type="number" v-model.number="value" :min="range[0]" :max="range[1]" step="any" required>
        <select v-else v-model="value"><option v-for="v in range" :key="String(v)" :value="v">{{display(v)}}</option></select>
      </label>
    </template>
    <label>计时方式<select v-model="mode"><option value="delay">延时执行</option><option value="at">指定时间</option></select></label>
    <label>重复方式<select v-model="daily"><option :value="false">仅一次</option><option :value="true">每日重复</option></select></label>
    <label v-if="mode==='at'" class="full-width">首次执行时间（北京时间）<input type="datetime-local" v-model="at" required></label>
    <label v-else class="full-width">延时秒数<input type="number" min="1" max="31536000" v-model.number="delay" required></label>
    <button class="primary-button full-width" :disabled="busy||!target">创建任务</button>
  </form>
  <p>设备任务触发后手动接管 5 分钟。场景任务沿用场景策略。取消不会撤回已下发的动作。</p>
  <h3>任务记录 · {{home.timers?.length||0}}</h3>
  <article v-for="t in home.timers" :key="t.id" class="panel-inset">
    <strong>{{t.action.kind==='scene'?'场景':roomName(home.devices.find(d=>d.id===t.action.id)?.roomId)}} · {{t.name}}</strong>
    <span v-if="t.action.capability"> {{labels[t.action.capability]||t.action.capability}} {{display(t.action.value)}}</span>
    <p>{{t.daily?'每日':'单次'}} · {{t.status==='RUNNING'?'执行中':t.enabled?'待执行':!t.daily&&t.lastAt?'已结束':'已停用'}} · {{date(t.due)}}</p>
    <p v-if="t.lastAt" :class="{warn:!['RUNNING','SUCCEEDED'].includes(t.status)}">{{date(t.lastAt)}} · {{t.result}}</p>
    <div class="panel-actions"><small v-if="role==='admin'">{{t.owner}}</small>
      <button v-if="t.daily||!t.lastAt" :disabled="busy" @click="change('/'+t.id,'PUT',{enabled:!t.enabled},t.enabled?'任务已停用':'任务已启用')">{{t.enabled?'停用':'启用'}}</button>
      <button :disabled="busy" @click="change('/'+t.id,'DELETE',undefined,'已移除任务')">{{t.enabled?'取消任务':'移除'}}</button>
    </div>
  </article>
</aside>
</template>
<style scoped>
.timers{display:grid;gap:14px}
article{font-size:14px}
article p{margin-block:5px}
.timers .warn{color:#994516}
small{margin-right:auto;color:var(--muted)}
</style>
