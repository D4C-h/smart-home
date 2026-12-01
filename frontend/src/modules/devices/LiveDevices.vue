<script setup>
import {computed,ref,watch} from 'vue'
import {home,role,selected,api,act,refresh,labels,display} from '../../shared/home.js'
import TemperatureTrend from './TemperatureTrend.vue'
const d=computed(()=>home.value.devices.find(v=>v.id===selected.value)), logs=ref([]), result=ref(''), pending=ref(false),key=ref('')
const values=ref({})
watch([selected,()=>d.value?.statusVersion],async([id],previous)=>{
  values.value={...d.value?.state}
  if(id!==previous?.[0])result.value=''
  if(!id){logs.value=[];return}
  const rows=await act(()=>api('/devices/'+id+'/state-logs'))
  if(selected.value===id)logs.value=rows||[]
},{immediate:true})
const minutes=ref(60)
const numeric=computed(()=>Object.keys(d.value?.state||{}).filter(k=>typeof d.value.state[k]==='number'))
const history=computed(()=>{
  const k=numeric.value.includes(key.value)?key.value:numeric.value[0]||'power'
  return logs.value.filter(s=>s.time>=Date.now()-minutes.value*60000).reverse().slice(-80).map(s=>Number(s.state[k])).filter(Number.isFinite)
})
const points=computed(()=>{const v=history.value,lo=Math.min(...v),hi=Math.max(...v);return v.map((n,i)=>[5+i*230/Math.max(1,v.length-1),60-(n-lo)*50/(hi-lo||1)].join(',')).join(' ')})
async function command(k){
  pending.value=true
  try{await act(async()=>{const out=await api('/devices/'+selected.value+'/commands','POST',{requestId:crypto.randomUUID(),capability:k,value:values.value[k]});await refresh();result.value=out.reason||'设备已确认'})}finally{pending.value=false}
}
async function simulate(mode){await act(async()=>{await api('/devices/'+selected.value+'/simulator','PUT',{online:mode!=='离线',fault:mode==='离线'?'正常':mode});await refresh()})}
</script>
<template><section id="devices" class="panel live"><h2>设备控制</h2><p v-if="!d">从家具库添加一台设备即可开始控制。</p><template v-else>
<select v-model="selected" aria-label="选择设备"><option v-for="v in home.devices" :value="v.id">{{home.layout.rooms.find(r=>r.id===v.roomId)?.name}} · {{v.name}}</option></select>
<p>{{d.online?'在线':'离线'}} · 最近确认 {{new Date(d.updatedAt).toLocaleTimeString()}}</p>
<TemperatureTrend v-if="typeof d.state.targetTemp==='number'" :key="d.id" :device="d"/>
<div v-for="(range,k) in d.capabilities" class="control"><label>{{labels[k]||k}} · {{display(d.state[k])}}
<input v-if="typeof range[0]==='number'" type="number" step="any" :min="range[0]" :max="range[1]" v-model.number="values[k]">
<select v-else v-model="values[k]"><option v-for="v in range" :value="v">{{display(v)}}</option></select></label>
<button :disabled="pending" @click="command(k)">下发</button></div>
<p role="status">{{result}}</p><details><summary>历史曲线与回执</summary><label>时间范围<select v-model.number="minutes"><option :value="10">近十分钟</option><option :value="60">近一小时</option><option :value="1440">近一天</option></select></label><select v-if="numeric.length" v-model="key"><option value="">首个数值属性</option><option v-for="k in numeric" :value="k">{{labels[k]||k}}</option></select>
<svg v-if="history.length" viewBox="0 0 240 68" style="width:100%;height:80px"><polyline :points="points" fill="none" stroke="#267350" stroke-width="2"/><circle v-for="p in points.split(' ')" :cx="p.split(',')[0]" :cy="p.split(',')[1]" r="2" fill="#267350"/></svg><p>{{history.length}} 次确认记录</p></details>
<label v-if="role==='admin'">设备模拟器<select :value="d.online?d.fault:'离线'" @change="simulate($event.target.value)"><option v-for="v in ['正常','离线','失败','超时']">{{v}}</option></select></label></template></section></template>
