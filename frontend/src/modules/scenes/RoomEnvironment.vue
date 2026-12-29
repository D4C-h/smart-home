<script setup>
import {computed,ref,watch} from 'vue'
import {home,role,api,act,refresh} from '../../shared/home.js'

const selected=defineModel({type:String,default:''})
const env=computed(()=>home.value.env)
const rooms=computed(()=>home.value.layout.rooms)
const room=computed(()=>env.value.rooms?.[selected.value])
const name=computed(()=>rooms.value.find(r=>r.id===selected.value)?.name)
const metrics={indoor:['室温','°C'],humidity:['湿度','%'],lux:['光照',' lx']}
const metric=ref('indoor'), minutes=ref(10), samples=ref([]), failure=ref('')
const draft=ref(null), busy=ref(false)
let initial
watch(rooms,list=>{
  if(!list.some(r=>r.id===selected.value))selected.value=list[0]?.id||''
},{immediate:true})
watch(selected,()=>{draft.value=null;samples.value=[]})
watch([selected,minutes,()=>room.value?.time],async([id,range],_,cleanup)=>{
  let active=true
  cleanup(()=>{active=false})
  failure.value=''
  if(!room.value)return
  try{
    const rows=await api('/env/rooms/'+encodeURIComponent(id)+'/history?minutes='+range)
    if(active)samples.value=rows
  }catch(e){if(active)failure.value=e.message}
},{immediate:true})
function edit(){
  const {season,outdoor,sampling,auto}=env.value
  const {indoor,humidity,daylight,occupied}=room.value
  initial={season,outdoor,sampling,auto,indoor,humidity,lux:daylight,occupied}
  draft.value={...initial}
}
async function save(){
  const changes={roomId:selected.value}
  for(const [key,value] of Object.entries(draft.value))if(value!==initial[key])changes[key]=value
  busy.value=true
  try{await act(async()=>{
    await api('/env/latest','PUT',changes)
    draft.value=null
    await refresh()
  })}finally{busy.value=false}
}
const format=time=>new Date(time).toLocaleTimeString('zh-CN',{hour12:false})
const chart=computed(()=>{
  const rows=samples.value
  if(!rows.length)return null
  const values=rows.map(r=>r[metric.value])
  const low=Math.floor(Math.min(...values)), high=Math.max(low+1,Math.ceil(Math.max(...values)))
  const first=rows[0].time,last=rows.at(-1).time
  const points=rows.map((r,i)=>[48+246*(r.time-first)/Math.max(1,last-first),92-76*(values[i]-low)/(high-low)])
  return {low,high,first,last,points:points.join(' '),end:points.at(-1)}
})
</script>
<template>
  <section class="live room-panel">
    <header>
      <h2>环境与自动规则</h2>
      <button v-if="role==='admin' && room" :aria-expanded="!!draft" @click="draft?draft=null:edit()">{{draft?'取消设置':'设置模拟环境'}}</button>
    </header>
    <p v-if="!room">请先添加并保存房间。</p>
    <template v-else>
      <label>查看房间<select v-model="selected" :disabled="busy"><option v-for="r in rooms" :key="r.id" :value="r.id">{{r.name}}</option></select></label>
      <p>{{env.season}}季 · 室外 {{env.outdoor}}°C · {{env.sampling?'持续采样':'采样暂停'}} · 自动规则{{env.auto?'开':'关'}}</p>
      <form v-if="draft" class="panel-inset panel-fields" @submit.prevent="save">
        <h3 class="full-width">{{name}} · 模拟读数</h3>
        <label>室温（°C）<input type="number" step="any" min="-40" max="60" required v-model.number="draft.indoor"></label>
        <label>湿度（%）<input type="number" step="any" min="0" max="100" required v-model.number="draft.humidity"></label>
        <label>自然光（lx）<input type="number" min="0" max="200000" required v-model.number="draft.lux"></label>
        <label class="check-field"><input type="checkbox" v-model="draft.occupied">有人</label>
        <p class="full-width">自然光指窗帘完全打开、灯关闭时的照度。</p>
        <h3 class="full-width">全屋设置</h3>
        <label>季节（按北京时间）<input readonly :value="env.season+'季'"></label>
        <label v-if="env.weather">室外温度（天气同步）<input readonly :value="env.outdoor+'°C'"></label>
        <label v-else>室外温度（°C）<input type="number" step="any" min="-60" max="70" required v-model.number="draft.outdoor"></label>
        <label class="check-field"><input type="checkbox" v-model="draft.sampling">持续采样</label>
        <label class="check-field"><input type="checkbox" v-model="draft.auto">全屋自动化</label>
        <p v-if="draft.auto&&!draft.sampling" class="full-width">开启持续采样后，自动规则才会运行。</p>
        <button class="primary-button full-width" :disabled="busy">保存环境</button>
      </form>
      <dl class="panel-fields readings">
        <div v-for="([label,unit],k) in metrics" :key="k"><dt>{{label}}</dt><dd>{{room[k]}}{{unit}}</dd></div>
        <div><dt>人员状态</dt><dd>{{room.occupied?'有人':'无人'}}</dd></div>
      </dl>
      <p>自然光 {{room.naturalLux}} lx · 灯光 {{room.lux-room.naturalLux}} lx</p>
      <div class="panel-inset trend">
        <header><h3>{{name}} · 变化曲线</h3><select v-model="minutes" aria-label="房间历史范围"><option :value="10">近十分钟</option><option :value="60">近一小时</option><option :value="1440">近一天</option></select></header>
        <div class="panel-actions"><button v-for="([label],k) in metrics" :key="k" :aria-pressed="metric===k" @click="metric=k">{{label}}</button></div>
        <p v-if="failure">{{failure}}</p>
        <svg v-else-if="chart" viewBox="0 0 307 118" role="img" :aria-label="name+metrics[metric][0]+'变化曲线'">
          <g v-for="(n,i) in [chart.high,chart.low]" :key="i">
            <line x1="48" x2="294" :y1="16+i*76" :y2="16+i*76" stroke="#cfdfd8"/>
            <text x="43" :y="20+i*76" text-anchor="end">{{n}}</text>
          </g>
          <polyline :points="chart.points" fill="none" stroke="#267350" stroke-width="2.2"/>
          <circle :cx="chart.end[0]" :cy="chart.end[1]" r="3" fill="#267350"/>
          <text x="48" y="112">{{format(chart.first)}}</text>
          <text x="294" y="112" text-anchor="end">{{format(chart.last)}}</text>
        </svg>
        <p v-else>{{env.sampling?'等待首次采样，约需 5 秒。':'已暂停采样，暂无记录。'}}</p>
      </div>
      <details>
        <summary>自动规则说明</summary>
        <p>约每 5 秒按房间判断。手动操作优先，该设备 5 分钟内不受自动规则干预。启用无人节能后，无人达到设定时间会关闭本房间可关机的设备，冰箱除外。</p>
        <p>有人时按本房间的自然光、室温和湿度分别控制灯光和空调。高湿时优先除湿，达标后再判断温度。</p>
      </details>
      <a class="rules-link" href="#/automation">查看本房间的自动化规则 →</a>
    </template>
  </section>
</template>
<style scoped>
.rules-link{font-size:14px;color:var(--accent);font-weight:600}
.room-panel,.trend{display:grid;gap:12px}
header{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}
.room-panel h3{margin:0;font-size:14px;overflow-wrap:anywhere}
.room-panel p,.readings,.readings dd{margin:0}
.readings div{background:#f3f8f5;border-radius:9px;padding:10px 12px}
.readings dt,details{font-size:13px;color:var(--muted)}
.readings dd{font-weight:600;font-size:18px;margin-top:3px;color:var(--accent)}
.trend select{width:auto;min-height:32px}
.live .trend button[aria-pressed=true],.live .trend button[aria-pressed=true]:hover:not(:disabled){background:var(--accent);color:white}
.trend svg{width:100%;height:auto;min-height:96px;font-size:11px;fill:#536258}
details p{padding-top:8px}
</style>
