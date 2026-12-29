<script setup>
import {computed,ref,onMounted,onBeforeUnmount} from 'vue'
import {api} from './shared/home.js'
const data=ref(null),busy=ref(false),error=ref(''),mode=ref(''),auto=ref(localStorage.getItem('weather.city')!=='hangzhou')
let timer,alive=true
function locate(){
  return new Promise(resolve=>{
    if(!auto.value||!navigator.geolocation||!window.isSecureContext)return resolve('')
    // A browser can leave the permission prompt unanswered indefinitely.
    setTimeout(()=>resolve(''),7500)
    navigator.geolocation.getCurrentPosition(({coords:c})=>resolve('?lon='+c.longitude.toFixed(2)+'&lat='+c.latitude.toFixed(2)),
      ()=>resolve(''),{timeout:6000,maximumAge:300000})
  })
}
async function load(){
  if(busy.value || custom.value)return
  busy.value=true
  error.value=''
  try{
    const query=await locate()
    if(!alive)return
    let current
    if(query){
      try{current=await api('/weather'+query)}catch{}
    }
    mode.value=current?'当前位置':auto.value?'定位不可用 · 默认杭州':'默认杭州'
    data.value=current||await api('/weather')
  }catch(e){error.value=e.message}
  finally{busy.value=false}
}
function toggle(){
  auto.value=!auto.value
  localStorage.setItem('weather.city',auto.value?'auto':'hangzhou')
  data.value=null
  load()
}
const props=defineProps({account:String})
const storageKey='weather.custom.'+props.account
const custom=ref(null),dialog=ref(null),draft=ref(null)
try { custom.value=JSON.parse(localStorage.getItem(storageKey)) } catch { /* Ignore invalid saved data. */ }
const weather=computed(()=>custom.value || data.value)
const fields=[
  ['temp','温度 (°C)',-100,100],['feelsLike','体感 (°C)',-100,100],
  ['humidity','湿度 (%)',0,100],['precip','降水量 (mm)',0,5000],
  ['windScale','风力 (级)',0,17]
]
function edit(){
  const w=weather.value
  draft.value={text:w?.text || '晴',windDir:w?.windDir || '东风'}
  for(const [key] of fields) draft.value[key]=Number(w?.[key]) || 0
}
const clock=new Intl.DateTimeFormat('zh-CN',{
  timeZone:'Asia/Shanghai',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'
})
function save(){
  custom.value={...draft.value,updatedAt:new Date().toISOString()}
  localStorage.setItem(storageKey,JSON.stringify(custom.value))
  draft.value=null
}
function restore(){
  localStorage.removeItem(storageKey)
  custom.value=null
  load()
}
onMounted(()=>{load();timer=setInterval(load,600000)})
onBeforeUnmount(()=>{alive=false;clearInterval(timer)})
</script>
<template>
  <button class="preview-label weather-button" aria-haspopup="dialog" title="查看天气详情" @click="dialog.showModal()">
    <template v-if="weather">{{weather.text}} <b>{{weather.temp}}°C</b></template>
    <template v-else>{{busy?'天气查询中…':'天气不可用'}}</template>
  </button>
  <Teleport to="body">
    <dialog ref="dialog" aria-labelledby="weather-title" @close="draft=null" @click.self="dialog.close()">
      <section>
        <header>
          <h2 id="weather-title">{{draft?'自定义天气':custom?'自定义天气':data?.city || '实时天气'}}</h2>
          <button aria-label="关闭天气详情" @click="dialog.close()">×</button>
        </header>
        <form v-if="draft" @submit.prevent="save">
          <label>天气
            <input v-model.trim="draft.text" required maxlength="8" pattern=".*\S.*" list="conditions">
            <datalist id="conditions"><option v-for="item in ['晴','多云','阴','小雨','大雨','雷阵雨','雪','雾']" :key="item">{{item}}</option></datalist>
          </label>
          <label v-for="[key,label,min,max] in fields" :key="key">{{label}}
            <input v-model.number="draft[key]" type="number" required :min="min" :max="max" :step="key==='windScale'?1:0.01">
          </label>
          <label>风向
            <input v-model.trim="draft.windDir" required maxlength="8" pattern=".*\S.*">
          </label>
          <small>仅改变当前账号在此浏览器的显示，不影响设备或自动化策略。</small>
          <footer><button type="button" @click="draft=null">取消</button><button class="primary">保存天气</button></footer>
        </form>
        <template v-else>
          <template v-if="weather">
            <small v-if="custom">手动设置 · 仅在此浏览器显示</small>
            <small v-else>{{mode===data.city?'':mode+' · '}}观测时间 {{clock.format(new Date(data.obsTime))}}</small>
            <small v-if="weather.updatedAt" class="updated">{{custom?'上次设置':'最近更新'}} {{clock.format(new Date(weather.updatedAt))}}（北京时间）</small>
            <div class="reading"><strong>{{weather.temp}}°C</strong>{{weather.text}}</div>
            <dl>
              <div><dt>体感温度</dt><dd>{{weather.feelsLike}}°C</dd></div>
              <div><dt>湿度</dt><dd>{{weather.humidity}}%</dd></div>
              <div><dt>降水量</dt><dd>{{weather.precip}} mm</dd></div>
              <div><dt>风向与风力</dt><dd>{{weather.windDir}} {{weather.windScale}}级</dd></div>
            </dl>
          </template>
          <template v-if="!custom">
            <p v-if="error" role="status">{{error}}{{data?' · 上次观测':''}}</p>
            <p v-else-if="busy" role="status">正在查询天气…</p>
            <div class="source">
              <a href="https://www.qweather.com/" target="_blank" rel="noopener">和风天气</a>
              <button :disabled="busy" @click="toggle">{{auto?'固定杭州':'自动定位'}}</button>
              <button :disabled="busy" @click="load">刷新天气</button>
            </div>
          </template>
          <footer>
            <button v-if="custom" @click="restore">恢复实时天气</button>
            <button class="primary" @click="edit">{{custom?'编辑天气':'自定义天气'}}</button>
          </footer>
        </template>
      </section>
    </dialog>
  </Teleport>
</template>
<style scoped>
.weather-button {white-space:nowrap;flex:none}
dialog {width:min(420px,94vw);padding:0;border:0;border-radius:18px;color:var(--accent);box-shadow:0 16px 60px #142d2640}
dialog::backdrop {background:#122b2559}
section {padding:22px}
header,footer,.source,.reading {display:flex;align-items:center;gap:8px;flex-wrap:wrap}
header {justify-content:space-between}
h2 {margin:0;font-size:19px}
small,dt,label {color:var(--muted);font-size:13px}
.updated {display:block;margin-top:3px}
.reading {margin:16px 0;padding:12px 18px;background:var(--tint);border-radius:12px;gap:16px;font-size:18px}
strong {font-size:32px;letter-spacing:-1px}
dl,form {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px;margin:14px 0 0}
dd {margin:2px 0 0;font-weight:600;font-size:16px}
.source,footer {margin-top:18px;justify-content:flex-end}
.source {border-top:1px solid var(--line);padding-top:14px;font-size:13px}
a {margin-right:auto;text-decoration:underline}
dialog button {padding:7px 11px;border:0;border-radius:8px;color:var(--accent);background:var(--tint)}
header button {font-size:22px;line-height:1;background:transparent}
dialog button.primary {background:var(--accent);color:white}
dialog button:enabled:hover {filter:brightness(.92)}
form small,form footer {grid-column:1/-1}
form footer {margin:0}
input {width:100%;margin-top:4px;padding:8px;border:1px solid var(--line);border-radius:8px;color:var(--accent)}
</style>
