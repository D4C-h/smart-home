<script setup>
import {ref,onMounted,onBeforeUnmount} from 'vue'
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
  if(busy.value)return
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
onMounted(()=>{load();timer=setInterval(load,600000)})
onBeforeUnmount(()=>{alive=false;clearInterval(timer)})
</script>
<template>
  <div class="weather">
    <strong v-if="data">{{data.city}}　{{data.text}}　{{data.temp}}°C</strong>
    <span v-if="data">体感 {{data.feelsLike}}°C　湿度 {{data.humidity}}%　{{data.windDir}}{{data.windScale}}级　降水 {{data.precip}} mm</span>
    <small v-if="data">{{mode}} · {{data.obsTime.slice(11,16)}} 观测</small>
    <span v-if="error" role="status">{{error}}{{data?' · 上次观测':''}}</span>
    <span v-else-if="busy">正在查询天气…</span>
    <a href="https://www.qweather.com/" target="_blank" rel="noopener">和风天气</a>
    <button :disabled="busy" @click="toggle">{{auto?'固定杭州':'自动定位'}}</button>
    <button :disabled="busy" @click="load">刷新天气</button>
  </div>
</template>
<style scoped>
.weather{display:flex;align-items:center;gap:8px 18px;flex-wrap:wrap;font-size:13px;color:var(--muted);margin:0 0 16px;padding:0 3px 12px;border-bottom:1px solid var(--line)}
strong{font-size:15px;color:var(--accent)}
a{margin-left:auto;text-decoration:underline}
button{color:var(--accent);border:0;background:transparent;padding:3px}
</style>
