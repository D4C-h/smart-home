import {notify,changes,clearNotices} from './notices.js'
import { computed, ref, shallowRef, watch } from 'vue'
import { furnitureCatalog, robotType } from '../modules/space/floorPlan.js'
export const home = shallowRef(null)
export const role = ref('')
export const account = ref('')
export const error = ref('')
watch(role,()=>{clearNotices();runs.clear();error.value=''})
watch(error,msg=>{if(msg&&role.value)notify(msg,true)})
const runs=new Map()
export function reportScene(run){
  if(!run?.id||runs.get(run.id)===run.status)return
  runs.set(run.id,run.status)
  if(runs.size>60)runs.delete(runs.keys().next().value)
  const name=home.value?.scenes.find(s=>s.id===run.sceneId)?.name||'场景'
  const failed=run.steps.filter(x=>['FAILED','TIMEOUT','SKIPPED'].includes(x.status))
  notify(name+' · '+({RUNNING:'执行中',COMPLETED:'已完成',PARTIAL:'部分动作未完成'}[run.status]||run.status)
    +(failed.length?' · '+failed.map(x=>x.reason||x.deviceId).join('、'):''),!!failed.length)
}
export async function followScene(run){
  reportScene(run)
  while(role.value&&run.status==='RUNNING'){
    await new Promise(resolve=>setTimeout(resolve,1500))
    if(!role.value)return
    run=await api('/scene-runs/'+run.id)
  }
}
export const selected = ref('')
export const saving = ref(false)
export const controls = computed(() => {
  if (!home.value) return []
  const { devices, layout, catalog } = home.value
  const robots = layout.furniture.filter(item => item.type === robotType)
    .map(item => ({...item, name:item.name || catalog[robotType].name, isRobot:true}))
  return [...devices, ...robots]
})
export const robotBusy = ref(false)
export async function robotCommand(id, action, roomIds=[]) {
  if (robotBusy.value) return
  robotBusy.value = true
  try {
    if (action === 'clear') await api('/robot/'+encodeURIComponent(id)+'/trail','DELETE')
    else await api('/robot','POST',{...(roomIds.length?{roomIds}:{allRooms:true}),stop:action==='stop',dock:action==='dock',furnitureId:id})
    await refresh()
  } finally { robotBusy.value = false }
}
let generation = 0
export async function api(path, method = 'GET', body,quiet=false) {
  const response = await fetch('/api' + path, {
    signal:AbortSignal.timeout(path==='/ai/floorplan'?100000:path.startsWith('/ai/')?65000:20000),
    method, credentials: 'same-origin', headers: body && !(body instanceof FormData) ? {'Content-Type':'application/json'} : {},
    body: body instanceof FormData ? body : JSON.stringify(body),
  }).catch(e=>{throw new Error(e.name==='TimeoutError'?'请求超时，请核对最新状态':'连接失败，请检查服务')})
  if (!response.ok) {
    if (response.status === 401) { role.value = ''; home.value = null; generation++ }
    const problem = await response.json().catch(() => ({}))
    throw new Error(problem.message || '请求失败 ' + response.status)
  }
  if(path==='/ai/speak')return response.blob()
  const out=response.status===204?null:await response.json()
  if(!quiet&&path.endsWith('/commands'))notify((out.snapshot?.name||home.value?.devices.find(d=>d.id===out.deviceId)?.name||'设备')+' · '+(out.status==='SUCCEEDED'?'控制成功':out.reason||'未确认'),out.status!=='SUCCEEDED')
  if((path==='/scenes'&&method==='POST')||(path.startsWith('/scene-runs/')&&out))reportScene(out)
  if(path==='/robot'&&out?.status&&!['已完成','已归位'].includes(out.status))notify('扫地机器人 · '+out.status)
  return out
}
export async function refresh() {
  const current = ++generation
  const next = await api('/workspace')
  if (current !== generation || !role.value) return
  if(next.currentRole) role.value=next.currentRole
  Object.assign(furnitureCatalog, next.catalog)
  changes(next,home.value)
  home.value = next
  if (!controls.value.some(d => d.id === selected.value)) selected.value = controls.value[0]?.id || ''
}
export async function act(work) {
  error.value = ''
  try { return await work() }
  catch (e) { error.value = e.message; return null }
}
export async function persist(plan) {
  if (saving.value) throw new Error('正在保存上一项更改')
  saving.value = true
  try {
    const saved = await api('/floorplan','PUT',plan)
    generation++
    home.value = {...home.value, layout:saved}
    await refresh().catch(() => {})
    return saved
  } finally { saving.value = false }
}
export const labels = {doorOpen:'冰箱门',volume:'音量',channel:'频道',speed:'风速',swing:'摇头',level:'档位',targetHumidity:'目标湿度',freezerTemp:'冷冻温度',power:'电源', brightness:'亮度', colorTemp:'色温', targetTemp:'目标温度', mode:'模式', fan:'风速', opening:'开合度'}
export function display(value) { return typeof value === 'boolean' ? value ? '开' : '关' : value }
const stateUnits = {freezerTemp:' °C',targetHumidity:'%',brightness:'%', colorTemp:' K', targetTemp:' °C', opening:'%'}
export function deviceStatus(device) {
  return [device.online?'在线':'离线', ...Object.entries(device.state).map(([key,value]) =>
    `${labels[key] || key} ${display(value)}${stateUnits[key] || ''}`)]
}
