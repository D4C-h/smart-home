<script setup>
import {computed,ref,watch} from 'vue'
import {home,role,api,act,refresh} from '../../shared/home.js'
import AppIcon from '../../shared/AppIcon.vue'
const selected=defineModel({type:String,default:''})
const rooms=computed(()=>home.value.layout.rooms)
const env=computed(()=>home.value.env)
const room=computed(()=>env.value.rooms?.[selected.value])
const admin=computed(()=>role.value==='admin')
const rules=[
  ['lighting','智能照明','lx',[['lightOn','低于开灯',0,200000],['lightOff','达到关灯',0,200000]]],
  ['cooling','自动制冷','°C',[['coolOn','高于启动',-40,60],['coolOff','降至停止',16,30]]],
  ['heating','自动制热','°C',[['heatOn','低于启动',-40,60],['heatOff','升至停止',16,30]]],
  ['drying','智能除湿','%',[['dryOn','高于启动',0,100],['dryOff','降至退出',0,100]]],
  ['vacancy','无人节能','秒',[['delay','无人延时',0,3600]]]
]
const drafts=ref(new Map())
const icon=d=>home.value.catalog[d.type]?.icon
const roomDevices=computed(()=>{
  const groups=new Map()
  for(const d of home.value.devices){
    if(icon(d)==='refrigerator'||!d.capabilities.power?.includes(false))continue
    if(!groups.has(d.roomId))groups.set(d.roomId,[])
    groups.get(d.roomId).push(d)
  }
  return groups
})
const devices=computed(()=>roomDevices.value.get(selected.value)||[])
function supports(d,id){
  if(id==='vacancy')return true
  if(!d.capabilities.power.includes(true))return false
  if(id==='lighting')return icon(d)==='light'
  const mode={cooling:'制冷',heating:'制热',drying:'除湿'}[id]
  return icon(d)==='cooling' && d.capabilities.mode?.includes(mode)
    && (id==='drying'||!!d.capabilities.targetTemp)
}
const visibleRules=computed(()=>rules.filter(([id])=>devices.value.some(d=>supports(d,id))))
const hasRule=id=>visibleRules.value.some(([key])=>key===id)
const config=computed(()=>{
  const saved=room.value?.automation
  if(!saved)return null
  const draft=drafts.value.get(selected.value)
  if(!draft)return saved
  // Only merge edits that still apply after a device is moved or removed.
  const result={...saved}
  for(const [id,,,fields] of visibleRules.value){
    for(const key of [id,...fields.map(([k])=>k)])if(Object.hasOwn(draft,key))result[key]=draft[key]
  }
  return result
})
const busy=ref(false), message=ref('')
watch(rooms,list=>{
  if(!list.some(r=>r.id===selected.value))selected.value=list[0]?.id||''
  for(const id of drafts.value.keys())if(!list.some(r=>r.id===id))drafts.value.delete(id)
},{immediate:true})
watch(selected,()=>{message.value=''})
function update(key,value){
  message.value=''
  drafts.value.set(selected.value,{...drafts.value.get(selected.value),[key]:value})
}
const warning=computed(()=>{
  const c=config.value
  if(!c)return ''
  if(c.lightOn>=c.lightOff)return '开灯照度应低于关灯照度。'
  if(c.dryOn<=c.dryOff)return '启动除湿的湿度应高于退出湿度。'
  if(!(c.heatOn<c.heatOff && c.heatOff<c.coolOff && c.coolOff<c.coolOn))
    return '请按从低到高设置温度：启动制热、停止制热、停止制冷、启动制冷。'
  return ''
})
async function save(changes){
  const id=selected.value
  busy.value=true
  message.value=''
  try{
    await act(async()=>{
      await api('/env/latest','PUT',changes)
      await refresh()
      if(changes.automation)drafts.value.delete(id)
      message.value=changes.automation?'房间规则已保存':'全屋设置已更新'
    })
  }finally{busy.value=false}
}
function deviceInfo(d){
  if(!d.online)return '离线'
  if(d.fault!=='正常')return '模拟故障 · '+d.fault
  if(d.manualUntil>home.value.serverTime)return '手动接管至 '+new Date(d.manualUntil).toLocaleTimeString('zh-CN',{hour12:false})
  const scene=home.value.activeScene
  const mode=scene?.devices?.[d.id]
  if(mode==='fixed')return scene.name+'场景接管 · 暂停自动规则'
  const last=d.automationNote
  if(mode==='smart')return scene.name+'场景 · '+(env.value.sampling?'智能调节':'采样暂停')+(last?' · '+last.reason:'')
  return last?new Date(last.time).toLocaleTimeString('zh-CN',{hour12:false})+' · '+last.reason:'暂无自动操作'
}
</script>
<template>
  <section class="automation">
    <header class="heading">
      <div><h1>智能自动化</h1><p>{{!env.sampling?'已暂停采样，规则暂停执行':env.auto?'运行中 · 约每 5 秒按房间判断':'全屋自动化已关闭，场景指定的智能调节除外'}}{{admin?'':' · 仅查看'}}</p></div>
      <div class="masters">
        <label v-for="(label,key) in {sampling:'持续采样',auto:'全屋自动化'}" :key="key">{{label}}
          <input type="checkbox" role="switch" :disabled="!admin||busy" :checked="env[key]" @change="save({[key]:$event.target.checked})">
        </label>
      </div>
    </header>
    <p v-if="!rooms.length" class="panel">请先添加并保存房间。</p>
    <p v-else-if="!config" class="panel">等待房间自动化配置加载。</p>
    <div v-else class="columns" :class="{empty:!devices.length}">
      <aside class="panel room-list">
        <h2>房间 <small>{{rooms.length}}</small></h2>
        <button v-for="r in rooms" :key="r.id" type="button" :disabled="busy" :aria-pressed="selected===r.id" @click="selected=r.id">
          <strong>{{r.name}}<small v-if="drafts.has(r.id)"> · 未保存</small></strong>
          <span>{{env.rooms?.[r.id]?.indoor?.toFixed(1)??'—'}}°C · {{roomDevices.has(r.id)?roomDevices.get(r.id).length+' 台联动设备':'暂无联动设备'}}</span>
        </button>
      </aside>
      <form class="panel rules" @submit.prevent="save({roomId:selected,automation:config})">
        <header class="summary">
          <h2>{{rooms.find(r=>r.id===selected)?.name}}</h2>
          <a href="#/environment">查看环境 →</a>
        </header>
        <p class="sensors">{{room.occupied?'有人':'无人'}}　{{room.indoor}}°C　湿度 {{room.humidity}}%　自然光 {{room.naturalLux}} lx</p>
        <div v-if="!devices.length" class="empty-message">
          <AppIcon name="devices"/>
          <h3>本房间暂无可联动的设备</h3>
          <p>可以继续查看环境。冰箱保持独立运行，窗帘开合会影响自然光。</p>
          <a v-if="admin" href="#/space">前往户型与家具添加灯具或空调 →</a>
        </div>
        <div v-for="[id,title,unit,fields] in visibleRules" :key="id" class="rule">
          <label class="switch">
            <input type="checkbox" role="switch" :checked="config[id]" :disabled="!admin||busy" @change="update(id,$event.target.checked)">
            <strong>{{title}}</strong>
          </label>
          <div class="fields">
            <label v-for="[key,label,min,max] in fields" :key="key">{{label}}
              <span><input type="number" :aria-label="title+label" :min="min" :max="max" :step="unit==='°C'?0.1:1"
                :value="config[key]" :disabled="!admin||busy" required @input="update(key,$event.target.value===''?'':$event.target.valueAsNumber)">{{unit}}</span>
            </label>
            <small v-if="id==='vacancy'">0 秒表示下次采样时关闭</small>
          </div>
        </div>
        <footer v-if="admin && devices.length">
          <p role="status" :class="{warn:warning}">{{warning || (drafts.has(selected)?'本房间有未保存的修改':message)}}</p>
          <button type="button" v-if="drafts.has(selected)" :disabled="busy" @click="drafts.delete(selected)">撤销修改</button>
          <button class="save" :disabled="busy||!!warning||!drafts.has(selected)">保存房间规则</button>
        </footer>
      </form>
      <aside v-if="devices.length" class="side">
        <section class="panel devices">
          <h2>联动设备</h2>
          <article v-for="d in devices" :key="d.id">
            <div><AppIcon :name="icon(d)"/><strong>{{d.name}}</strong><span>{{d.state.power?(d.state.mode||'已开'):'已关'}}</span></div>
            <p>{{deviceInfo(d)}}</p>
          </article>
        </section>
        <section class="panel help">
          <h2>执行顺序</h2>
          <p><b>手动优先</b>　手动操作后，该设备暂停自动控制 5 分钟。</p>
          <p><b>无人节能</b>　无人时不自动开启设备。启用节能后，延时关闭本房间设备，冰箱除外。</p>
          <p v-if="hasRule('lighting')"><b>智能照明</b>　根据自然光开关灯，灯光本身不影响判断。</p>
          <p v-if="hasRule('drying')"><b>除湿优先</b>　高湿时优先除湿，达标后再判断室温。</p>
          <p v-if="hasRule('cooling')||hasRule('heating')"><b>智能温控</b>　停止温度也是空调设定温度。</p>
        </section>
      </aside>
    </div>
  </section>
</template>
<style scoped>
.automation{max-width:1380px;margin:auto;padding-bottom:24px}
.heading,.masters,.masters label,.summary,.rule,.fields,.fields span,.switch,footer,article div{display:flex;align-items:center;gap:12px}
.heading,.summary,.rule{justify-content:space-between}
.heading{margin-bottom:20px;flex-wrap:wrap}
h1{font-size:28px}
p,small,.room-list span{font-size:13px;color:var(--muted)}
.masters{gap:22px;flex-wrap:wrap}
.masters label,.switch{font-size:14px;font-weight:600;cursor:pointer}
input[role=switch]{appearance:none;flex:none;width:38px;height:22px;background:#b9c3ba;border-radius:20px;cursor:pointer;margin:0;padding:3px}
input[role=switch]::after{content:'';display:block;width:16px;height:16px;background:white;box-shadow:0 1px 3px #264d3033;border-radius:50%}
input[role=switch]:checked{background:#297754}
input[role=switch]:checked::after{transform:translateX(16px)}
input:disabled{cursor:default}
.columns{display:grid;grid-template-columns:minmax(172px,.75fr) minmax(525px,2.4fr) minmax(244px,1.12fr);gap:16px;align-items:start}
.panel{padding:20px}
.empty .rules{grid-column:2/-1}
.empty-message{display:grid;justify-items:center;gap:12px;padding:48px 8px;text-align:center}
.empty-message svg{width:32px;height:32px;color:var(--accent)}
.empty-message a{font-size:14px;color:var(--accent);font-weight:600}
.room-list{display:grid;gap:5px;padding:12px}
.room-list h2{padding:8px 10px}
button{border:1px solid var(--line);border-radius:8px;padding:8px 14px;background:white}
.room-list button{display:grid;text-align:left;gap:3px;padding:11px 12px;border-color:transparent;background:none;overflow-wrap:anywhere}
.room-list button:hover,.room-list button[aria-pressed=true]{background:var(--tint);color:var(--accent)}
.summary h2,article strong{overflow-wrap:anywhere}
.summary a{color:var(--accent);font-size:14px;white-space:nowrap}
.sensors{margin:12px 0 6px;padding:10px 12px;background:#f2f6f1;color:var(--accent);border-radius:8px}
.rule{padding:12px 0;border-bottom:1px solid var(--line)}
.fields{width:63%;gap:16px}
.fields label{display:grid;gap:4px;flex:1;font-size:12px;color:var(--muted);min-width:0}
.fields small{flex:1}
.fields span{gap:4px;border:1px solid #d6dfd6;border-radius:7px;padding:5px 10px;background:white}
input[type=number]{background:transparent;min-width:0;width:100%;border:0;font-weight:500;color:#243829;font-size:15px}
footer{justify-content:flex-end;margin-top:16px;flex-wrap:wrap}
footer p{flex:1;color:var(--accent)}
footer .warn{color:#973c20}
.save{color:white;background:var(--accent);border-color:var(--accent)}
.side,.devices,.help{display:grid;gap:14px;min-width:0}
article+article{border-top:1px solid var(--line);padding-top:12px}
article div{gap:8px;font-size:14px}
article p{margin-top:5px}
article span{margin-left:auto;color:var(--accent);white-space:nowrap}
.help p{line-height:1.75}
.help b{color:#354e3e}
@media(max-width:1080px){.columns{grid-template-columns:180px minmax(0,1fr)}.side{grid-column:2;grid-template-columns:1fr 1fr}}
@media(max-width:760px){.columns{display:block}.room-list{display:flex;overflow:auto;margin-bottom:12px}.room-list h2{display:none}.room-list button{flex:none}.side{grid-template-columns:1fr;margin-top:12px}.rule{align-items:flex-start;flex-direction:column}.fields{width:100%}.panel{padding:14px}.heading{gap:14px}.masters{gap:12px}.masters label{gap:7px}.summary{flex-wrap:wrap}}
</style>
