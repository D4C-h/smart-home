<script setup>
import {computed,ref,watch,onBeforeUnmount} from 'vue'
import {home,api} from '../../shared/home.js'
import {notify} from '../../shared/notices.js'
import {metrics,readings,palette,drillRoute} from './drill.js'
const props=defineProps({layout:Object})
const emit=defineEmits(['layer'])
const metric=ref(''),open=ref(false),kind=ref('火情'),hazard=ref(''),start=ref('')
const scenarios={
  火情:['#df4325','烟感报警','模拟警报与疏散指示灯联动'],
  燃气泄漏:['#d38b17','燃气浓度异常','模拟燃气阀切断与报警联动'],
  漏水:['#188fd4','水浸传感器报警','模拟总水阀关闭'],
  入侵:['#a243c3','门磁异常','模拟摄像头录像与警报联动']
}
const step=ref(0),summary=ref(''),busy=ref(false)
const rooms=computed(()=>props.layout.rooms)
const area=computed(()=>rooms.value.find(r=>r.id===hazard.value))
const options=computed(()=>rooms.value.filter(r=>r.id!==hazard.value))
const snapshot=ref(null)
const rows=computed(()=>metric.value?readings(props.layout,home.value,metric.value):[])
let clock,serial=0
function stop(){
  clearInterval(clock)
  serial++
  step.value=0
  busy.value=false
  snapshot.value=null
  summary.value=''
}
function toggle(){
  stop()
  open.value=!open.value
  metric.value=''
  hazard.value=(rooms.value.find(r=>r.name.includes('厨'))||rooms.value[0])?.id
}
watch(hazard,()=>start.value=options.value[0]?.id)
watch(()=>props.layout.version,()=>{stop();open.value=false})
const overlay=computed(()=>snapshot.value?{rows:[{id:hazard.value,color:scenarios[kind.value][0]}],kind:kind.value,
  linked:step.value>=2,path:step.value>=3?snapshot.value.path:null}:{rows:rows.value})
watch(()=>JSON.stringify(overlay.value),()=>emit('layer',overlay.value))
onBeforeUnmount(stop)
function begin(){
  const devices=home.value.devices.filter(d=>d.roomId===hazard.value)
  const route=drillRoute(props.layout,home.value.catalog,hazard.value,start.value)
  snapshot.value={...route,count:devices.length,offline:devices.filter(d=>!d.online).length}
  step.value=1
  notify('演练 · '+area.value.name+' · '+scenarios[kind.value][1],true)
  clock=setInterval(()=>{
    if(++step.value===3){
      clearInterval(clock)
      notify('演练 · 已完成路径检查 · '+route.status)
    }
  },1500)
}
async function review(){
  const run=serial,{count,offline,status}=snapshot.value
  busy.value=true
  try{
    const out=await api('/ai/drill','POST',{kind:kind.value,count,offline,route:status})
    if(run===serial)summary.value=out.summary
  }catch(e){if(run===serial)summary.value=e.message}
  finally{if(run===serial)busy.value=false}
}
</script>
<template>
  <div class="insights">
    <div class="visual-tools">
      <slot name="views"/>
      <select aria-label="三维热力图" v-model="metric" :disabled="open">
        <option value="">默认视图</option>
        <option v-for="(m,k) in metrics" :key="k" :value="k">{{m[0]}}热力图</option>
      </select>
      <div class="tools-end">
        <slot name="expand"/>
        <button class="drill" :aria-expanded="open" :disabled="!rooms.length" @click="toggle">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3 2 21h20L12 3Z M12 9v5m0 2v2"/></svg>{{open?'退出演练':'应急演练'}}
        </button>
      </div>
    </div>
    <div class="line legend" v-if="metric">

        <span>{{metrics[metric][2]}}{{metrics[metric][1]}}</span>
        <i class="scale" :style="{background:'linear-gradient(90deg,'+palette.join(',')+')'}"/>
        <span>{{metrics[metric][3]}}{{metrics[metric][1]}}</span>

      <span class="reading" v-for="r in rows" :key="r.id" :style="{borderColor:r.color}">{{r.name}} {{r.text}}</span>
    </div>
    <section v-if="open">
      <strong>家庭应急演练</strong>　仅模拟，不控制设备或报警，路线不能用于真实疏散。
      <div class="line">
        <select aria-label="事件" :disabled="!!step" v-model="kind"><option v-for="(_,k) in scenarios" :key="k">{{k}}</option></select>
        <label>事发
        <select aria-label="事发房间" :disabled="!!step" v-model="hazard"><option v-for="r in rooms" :key="r.id" :value="r.id">{{r.name}}</option></select></label>
        <label>起点
        <select aria-label="模拟起点" :disabled="!!step" v-model="start"><option v-for="r in options" :key="r.id" :value="r.id">{{r.name}}</option></select></label>
        <button v-if="!step" :disabled="!area" @click="begin">启动演练</button>
        <button v-else @click="stop">结束演练</button>
      </div>
      <div v-if="snapshot" role="status">
        <p>01　{{scenarios[kind][1]}} · 区域设备 {{snapshot.count}} 台，离线 {{snapshot.offline}} 台</p>
        <p v-if="step>=2">02　{{scenarios[kind][2]}}</p>
        <p v-if="step>=3">03　{{snapshot.status==='可达'?'蓝色起点 → 绿色路径 → 入户门内侧':snapshot.status==='无入户门'?'请先在编辑布局中设置入户门':'未找到避开危险房间的路径，请检查起点、门洞及障碍物'}}
          <button :disabled="busy" @click="review">{{busy?'正在分析…':'AI 复盘'}}</button></p>
        <p v-if="summary">{{summary}}</p>
      </div>
    </section>
  </div>
</template>
<style scoped>
.insights{font-size:13px;margin-bottom:8px;color:#415549}
.line{display:flex;align-items:center;gap:7px;flex-wrap:wrap;margin:6px 0}
button,select{background:white;border:1px solid var(--line);border-radius:6px;color:inherit;padding:5px 8px;max-width:145px}
button{color:#8f3925;background:#fff6ee}
.scale{width:85px;height:7px;border-radius:4px}
.reading{border-left:4px solid;padding:1px 5px}
section{padding:10px 12px;border-left:3px solid #b05d36;background:#fbf5eb}
p{margin-top:4px}
.visual-tools,.tools-end{display:flex;align-items:center;gap:7px;flex-wrap:wrap}
.visual-tools{border-top:1px solid var(--line);padding:11px 0 3px}
.tools-end{margin-left:auto}
.visual-tools :deep(button),.visual-tools :deep(select){display:inline-flex;align-items:center;justify-content:center;gap:6px;border:1px solid var(--line);border-radius:8px;padding:6px 10px;min-height:35px;font:inherit;color:var(--accent);background:white;white-space:nowrap}
.visual-tools :deep(button[aria-pressed=true]),.visual-tools :deep(button:hover){background:var(--tint)}
.visual-tools :deep(>button:first-child){background:var(--accent);color:white}
.tools-end button.drill{color:#a03922;background:#fff0e8;border-color:#efc8b7;font-weight:600}
.tools-end button.drill:hover,.tools-end button.drill[aria-expanded=true]{background:#ab412a;color:white;border-color:#ab412a}
.insights section,.legend{border-radius:8px;margin-top:8px}
.insights section{max-height:30dvh;overflow:auto}
@media(max-width:980px){.visual-tools,.tools-end{gap:5px}.visual-tools :deep(button),.visual-tools :deep(select){font-size:12px;padding-inline:7px}}
@media(max-width:650px){.visual-tools{display:grid;grid-template-columns:repeat(3,minmax(0,1fr))}.tools-end{display:contents}.tools-end .drill{grid-column:span 2}.visual-tools :deep(select){width:100%;min-width:0;max-width:none}}
.insights .line{justify-content:flex-start;gap:8px 12px}
.insights .line label{display:flex;align-items:center;gap:6px}
.insights .line button{margin-left:auto}
</style>
