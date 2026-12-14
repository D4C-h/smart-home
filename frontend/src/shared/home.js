import { computed, ref, shallowRef } from 'vue'
import { furnitureCatalog, robotType } from '../modules/space/floorPlan.js'
export const home = shallowRef(null)
export const role = ref('')
export const error = ref('')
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
export async function robotCommand(id, action) {
  if (robotBusy.value) return
  robotBusy.value = true
  try {
    if (action === 'clear') await api('/robot/'+encodeURIComponent(id)+'/trail','DELETE')
    else await api('/robot','POST',{allRooms:true,stop:action==='stop',dock:action==='dock',furnitureId:id})
    await refresh()
  } finally { robotBusy.value = false }
}
let generation = 0
export async function api(path, method = 'GET', body) {
  const response = await fetch('/api' + path, {
    method, credentials: 'same-origin', headers: body ? {'Content-Type':'application/json'} : {},
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status === 401) { role.value = ''; home.value = null; generation++ }
    const problem = await response.json().catch(() => ({}))
    throw new Error(problem.message || '请求失败 ' + response.status)
  }
  return response.status === 204 ? null : response.json()
}
export async function refresh() {
  const current = ++generation
  const next = await api('/workspace')
  if (current !== generation || !role.value) return
  Object.assign(furnitureCatalog, next.catalog)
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
export const labels = {power:'电源', brightness:'亮度', colorTemp:'色温', targetTemp:'目标温度', mode:'模式', fan:'风速', opening:'开合度'}
export function display(value) { return typeof value === 'boolean' ? value ? '开' : '关' : value }
const stateUnits = {brightness:'%', colorTemp:' K', targetTemp:' °C', opening:'%'}
export function deviceStatus(device) {
  return [device.online?'在线':'离线', ...Object.entries(device.state).map(([key,value]) =>
    `${labels[key] || key} ${display(value)}${stateUnits[key] || ''}`)]
}
