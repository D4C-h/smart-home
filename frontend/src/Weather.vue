<script setup>
import {computed,ref} from 'vue'
import {api,home,role,refresh} from './shared/home.js'
import {windowControls} from './modules/space/doors.js'

const dialog=ref(null),draft=ref(null),busy=ref(false),error=ref('')
const env=computed(()=>home.value.env)
const weather=computed(()=>env.value.weather)
const custom=computed(()=>weather.value?.custom)
const windows=computed(()=>windowControls(home.value.layout,env.value))
const roomName=id=>home.value.layout.rooms.find(r=>r.id===id)?.name || '房间'
defineExpose({showWindow(id){
  dialog.value.showModal()
  const button=Array.from(dialog.value.querySelectorAll('[data-window]')).find(el=>el.dataset.window===id)
  button?.focus()
}})
async function send(path,body){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{
    await api(path,'PUT',body)
    draft.value=null
    await refresh()
  }catch(e){error.value=e.message}
  finally{busy.value=false}
}
async function locate(){
  if(!navigator.geolocation || !window.isSecureContext){
    error.value='浏览器无法定位，请使用 HTTPS 或 localhost'
    return
  }
  busy.value=true
  error.value=''
  try{
    const {coords}=await new Promise((resolve,reject)=>{
      const timer=setTimeout(reject,10000)
      navigator.geolocation.getCurrentPosition(p=>{clearTimeout(timer);resolve(p)},e=>{clearTimeout(timer);reject(e)},{timeout:8000})
    })
    busy.value=false
    await send('/weather',{lon:+coords.longitude.toFixed(2),lat:+coords.latitude.toFixed(2)})
  }catch{
    busy.value=false
    error.value='定位失败，已保留原天气位置'
  }
}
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
  send('/weather',{...draft.value,custom:true})
}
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
          <h2 id="weather-title">{{draft?'自定义天气':custom?'自定义天气':weather?.city || '实时天气'}}</h2>
          <button aria-label="关闭天气详情" @click="dialog.close()">×</button>
        </header>
        <p v-if="error || env.weatherError" role="alert">{{error || env.weatherError}}</p>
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
          <small>全屋共用此天气。{{draft.text.includes('雨') || (!draft.text.includes('雪') && draft.precip>0) ? (weather?.raining ? '仍在下雨，保留当前开窗状态。' : '开始下雨时将自动关窗，之后可手动开启。') : '保存后可手动开窗。'}}</small>
          <footer><button type="button" @click="draft=null">取消</button><button class="primary" :disabled="busy">保存天气</button></footer>
        </form>
        <template v-else>
          <template v-if="weather">
            <small v-if="custom">自定义 · 全屋同步</small>
            <small v-else>观测时间 {{clock.format(new Date(weather.obsTime))}}</small>
            <small v-if="weather.updatedAt" class="updated">{{custom?'上次设置':'最近更新'}} {{clock.format(new Date(weather.updatedAt))}}（北京时间）</small>
            <div class="reading"><strong>{{weather.temp}}°C</strong>{{weather.text}}</div>
            <dl>
              <div><dt>体感温度</dt><dd>{{weather.feelsLike}}°C</dd></div>
              <div><dt>湿度</dt><dd>{{weather.humidity}}%</dd></div>
              <div><dt>降水量</dt><dd>{{weather.precip}} mm</dd></div>
              <div><dt>风向与风力</dt><dd>{{weather.windDir}} {{weather.windScale}}级</dd></div>
            </dl>
          </template>
          <div class="climate">
            <b>{{env.season}}季 · 全屋室外 {{env.outdoor}}°C</b>
            <small v-if="weather?.raining">正在下雨，仍可手动开窗。本次降雨期间不会再次自动关闭。</small>
            <small v-else-if="!weather">等待实时天气，暂用模拟温度</small>
            <small v-else>开始下雨时自动关窗，之后可随时手动开启。</small>
            <small v-if="env.rainClosure">上次自动关闭 {{env.rainClosure.count}} 扇窗 · {{clock.format(new Date(env.rainClosure.time))}}</small>
            <div v-if="windows.length" class="window-actions">
              <button :disabled="busy || windows.every(w=>w.open)" @click="send('/windows',{open:true})">全部开窗</button>
              <button :disabled="busy || windows.every(w=>!w.open)" @click="send('/windows',{open:false})">全部关窗</button>
            </div>
            <div v-for="win in windows" :key="win.id" class="window-row">
              <span>{{roomName(win.roomId)}} · {{win.name}} · {{win.open?'已开':'已关'}}</span>
              <button :data-window="win.id" :disabled="busy" @click="send('/windows/'+encodeURIComponent(win.id),{open:!win.open})">{{win.open?'关窗':'开窗'}}</button>
            </div>
            <small v-if="!windows.length">户型中暂无窗户</small>
          </div>
          <small v-if="!custom && role==='admin'" class="updated">定位会将当前位置设为全屋天气来源。</small>
          <div v-if="!custom" class="source">
            <a href="https://www.qweather.com/" target="_blank" rel="noopener">和风天气</a>
            <template v-if="role==='admin'">
              <button :disabled="busy" @click="weather?.located ? send('/weather',{}) : locate()">{{weather?.located?'固定杭州':'自动定位'}}</button>
              <button :disabled="busy" @click="send('/weather',{refresh:true})">刷新天气</button>
            </template>
          </div>
          <footer v-if="role==='admin'">
            <button v-if="custom" :disabled="busy" @click="send('/weather',{refresh:true})">恢复实时天气</button>
            <button class="primary" :disabled="busy" @click="edit">{{custom?'编辑天气':'自定义天气'}}</button>
          </footer>
        </template>
      </section>
    </dialog>
  </Teleport>
</template>
<style scoped>
.weather-button {white-space:nowrap;flex:none;border:0;border-radius:10px;background:var(--tint,#e9eee9);color:var(--accent,#294940);padding:8px 11px}
.climate {margin-top:16px;display:grid;gap:6px}
.window-actions {display:grid;grid-template-columns:1fr 1fr;gap:8px;margin:6px 0}
.window-row:focus-within {background:var(--tint);border-radius:8px}
.window-row {display:flex;align-items:center;justify-content:space-between;font-size:13px}
[role=alert] {color:#a13c23}
@media(max-width:600px){.weather-button{padding:6px;font-size:12px}}
dialog {max-height:88dvh;overflow:auto;width:min(420px,94vw);padding:0;border:0;border-radius:18px;color:var(--accent);box-shadow:0 16px 60px #142d2640}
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
