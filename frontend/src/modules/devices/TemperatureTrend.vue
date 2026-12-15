<script setup>
import {computed,ref,watch} from 'vue'
import {api,home} from '../../shared/home.js'

const props=defineProps({device:{type:Object,required:true}})
const reading=computed(()=>home.value.catalog[props.device.type]?.icon==='cooling'
  ? home.value.env.rooms?.[props.device.roomId]?.indoor ?? props.device.temperature
  : props.device.temperature)
const minutes=ref(10)
const samples=ref([])
const failure=ref('')
watch([()=>props.device.id,()=>props.device.temperatureSampledAt,minutes],async([id],previous,onCleanup)=>{
  if(id!==previous?.[0])samples.value=[]
  failure.value=''
  let active=true
  onCleanup(()=>{active=false})
  try {
    const history=await api('/devices/'+id+'/temperature?minutes='+minutes.value)
    if(active)samples.value=history
  } catch(e) {
    if(active)failure.value=e.message
  }
},{immediate:true})

const chart=computed(()=>{
  const rows=samples.value
  if(!rows.length)return null
  const lo=Math.floor(Math.min(...rows.flatMap(row=>[row.actual,row.target])))-1
  const hi=Math.ceil(Math.max(...rows.flatMap(row=>[row.actual,row.target])))+1
  const first=rows[0].time,last=rows.at(-1).time
  const x=time=>40+((time-first)/Math.max(1,last-first))*275
  const y=value=>112-(value-lo)/(hi-lo)*92
  const line=key=>rows.map(row=>x(row.time)+','+y(row[key])).join(' ')
  const ticks=[hi,Math.round((hi+lo)/2),lo]
  return {actual:line('actual'),target:line('target'),ticks,first,last,
    point:{x:x(last),y:y(rows.at(-1).actual)},y}
})
const timeText=time=>new Date(time).toLocaleTimeString('zh-CN',{hour12:false})
</script>

<template>
  <section class="temperature-trend" aria-label="温度变化曲线">
    <div class="trend-heading">
      <h3>温度变化</h3>
      <select v-model.number="minutes" aria-label="温度曲线时间范围">
        <option :value="10">近十分钟</option><option :value="60">近一小时</option><option :value="1440">近一天</option>
      </select>
    </div>
    <p v-if="reading!==undefined">实际温度 <strong>{{reading}}°C</strong> · 设定 {{device.state.targetTemp}}°C</p>
    <p v-if="failure" role="status">{{failure}}</p>
    <svg v-if="chart" class="temperature-chart" viewBox="0 0 328 140" role="img" aria-label="模拟实际温度和设定温度随时间变化">
      <g v-for="tick in chart.ticks" :key="tick">
        <line x1="40" x2="315" :y1="chart.y(tick)" :y2="chart.y(tick)" stroke="#dbe4dc"/>
        <text x="34" :y="chart.y(tick)+3" text-anchor="end">{{tick}}°C</text>
      </g>
      <polyline :points="chart.target" fill="none" stroke="#996829" stroke-width="2" stroke-dasharray="5 3"/>
      <polyline :points="chart.actual" fill="none" stroke="#226b54" stroke-width="2.5"/>
      <circle :cx="chart.point.x" :cy="chart.point.y" r="3" fill="#226b54"/>
      <text x="40" y="130">{{timeText(chart.first)}}</text>
      <text v-if="chart.last!==chart.first" x="315" y="130" text-anchor="end">{{timeText(chart.last)}}</text>
    </svg>
    <p v-else-if="!failure">等待首个温度样本。</p>
    <div v-if="chart" class="trend-legend"><span>模拟实际温度</span><span>设定温度</span></div>
  </section>
</template>

<style scoped>
.temperature-trend {padding:12px;border:1px solid var(--line);border-radius:10px;background:#f8faf6;}
.trend-heading {display:flex;align-items:center;justify-content:space-between;gap:6px;flex-wrap:wrap;}
.trend-heading h3 {margin:0;font-size:14px;}
.trend-heading select {width:auto;min-height:32px;}
.trend-heading+p {margin-top:7px;}
.temperature-chart {display:block;width:100%;height:auto;}
.temperature-chart text {font-size:10px;fill:#536258;}
.trend-legend {display:flex;gap:12px;flex-wrap:wrap;color:var(--muted);font-size:11px;}
.trend-legend span::before {content:'';display:inline-block;width:12px;margin-right:4px;vertical-align:middle;border-top:2px solid #226b54;}
.trend-legend span+span::before {border-top:2px dashed #996829;}
</style>
