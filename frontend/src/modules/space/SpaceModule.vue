<script setup>
import {notify} from '../../shared/notices.js'
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { home, role, persist, refresh, act, error, saving, selected, api, robotBusy, robotCommand } from '../../shared/home.js'
import { robotLabel, canResume, canClearTrail } from './robotMotion.js'
import { defineAsyncComponent } from 'vue'
const VolumeView = defineAsyncComponent(() => import('./VolumeView.vue'))
const volume = ref(false)
const tool = ref(null)
const startWall = ref(null)
const wallPreview = ref(null)
const wallLength = ref('')
const doorPreview = ref(null)
const rectangle = ref(null)
import AppIcon from '../../shared/AppIcon.vue'
import PhotoImport from './PhotoImport.vue'
const importing=ref(false)
function importPhoto(plan){
  importing.value=false
  if(role.value!=='admin'||saving.value||plan.version!==savedLayout.value.version||conflict.value){
    notify('户型版本已变化，请刷新后重试',true)
    return
  }
  cancelEditing()
  editing.value=true
  volume.value=false
  zoom.value=100
  layout.value=copyLayout(plan)
  commit('已导入图片草稿，可撤销或编辑后保存')
}
import PlanDrawing from './PlanDrawing.vue'
import {
  fitViewport, fitsCoordinates, fromMeters, furnitureCatalog, locateFurniture,
  metersLabel, minimumRoomSize, overlappingFurniture, robotType, roomFits, roomSize, snap, toMeters,
} from './floorPlan.js'
import { attachRoom, overlapOpenings, layoutDoors, doorAt, doorOpening, entranceAt, entranceOpening, layoutWindows, nearestWallPoint, roomGroups, windowAt, windowOpening } from './doors.js'
import { curtainBinding, curtainType, nearestCurtainWindow, syncCurtains } from './curtains.js'

defineProps({viewedRoom:String})
const editing = defineModel('editing',{type:Boolean,default:false})
const emit = defineEmits(['open-device','layout-dirty','open-room'])
const copyLayout = plan => JSON.parse(JSON.stringify(plan))
const windowsFor = plan => layoutWindows(plan,entranceOpening(plan.entrance,plan.rooms))
function readLayout(plan) {
  const copy = copyLayout(plan)
  syncCurtains(copy,windowsFor(copy))
  return copy
}
const savedLayout = shallowRef(readLayout(home.value.layout))
const layout = ref(copyLayout(savedLayout.value))
let lastEdit = copyLayout(savedLayout.value)
const submitting = ref(false)
const layoutSignature = ({version,...contents}) => JSON.stringify(contents)
const unsaved = computed(() => layoutSignature(layout.value) !== layoutSignature(savedLayout.value))
watch(unsaved, value => emit('layout-dirty', value), {immediate:true,flush:'sync'})
const canEdit=computed(()=>role.value==='admin'&&editing.value&&!saving.value)
const robotError=ref('')
const selectedRobotId=ref('')
const robotItems=computed(()=>layout.value.furniture.filter(item=>item.type===robotType))
const activeRobot=computed(()=>robotItems.value.find(item=>item.id===selectedRobotId.value)||robotItems.value[0])
watch(selected,id=>{
  if(robotItems.value.some(item=>item.id===id))selectRobot(id)
})
const robotVisible=computed(()=>!unsaved.value && !!home.value?.layout.furniture.some(item=>item.type===robotType&&item.id===activeRobot.value?.id))
const robotState=computed(()=>robotVisible.value ? home.value.robots?.[activeRobot.value.id] || {} : {})
const cleaning=computed(()=>robotState.value.status==='清扫中')
const conflict = computed(() => !!home.value && savedLayout.value.version !== home.value.layout.version)
const drawing = ref(null)
const volumeDrawing = ref(null)
const activeDrawing = computed(()=>volume.value?volumeDrawing.value:drawing.value)
const selection = ref(null)
const placement = ref(null)
const move = ref(null)
const draft = ref(null)
const nativeDrag = ref(false)
let paletteCoordinates
const notice = ref('')
const roomError = ref('')
const undoStack = ref([])
const redoStack = ref([])
watch(() => home.value?.layout.version, () => {
  if (home.value && !submitting.value && !unsaved.value) loadSavedLayout()
})
function warnUnsaved(event) {
  if (!unsaved.value) return
  event.preventDefault()
  event.returnValue = ''
}
onMounted(() => window.addEventListener('beforeunload',warnUnsaved))
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload',warnUnsaved)
})

const categories = ['全部', '设备', '家具']
const category = ref('全部')
const search = ref('')
const zoom = ref(100)
const visibleTemplates = computed(() => Object.entries(home.value.catalog).filter(([, template]) =>
  (category.value === '全部' || category.value === template.category)
  && template.name.includes(search.value.trim()),
))

const roomsById = computed(() => new Map(layout.value.rooms.map(room => [room.id, room])))
const activeRobotLabel=computed(()=>{
  const item=activeRobot.value
  if(!item)return ''
  const index=robotItems.value.findIndex(robot=>robot.id===item.id)+1
  return (item.name||'扫地机器人 '+index)+' · '+(roomsById.value.get(item.roomId)?.name||'')
})
const previewFurnitureId=Symbol('preview-furniture')
const furnitureForOverlap=computed(()=>{
  const edit=draft.value
  if(edit?.kind!=='furniture'||!edit.valid)return layout.value.furniture
  const original=move.value?.original
  const item={...(original||{id:previewFurnitureId,type:placement.value?.type}),...edit.candidate}
  return [...layout.value.furniture.filter(row=>row.id!==item.id),item]
})
const overlapIds=computed(()=>overlappingFurniture(furnitureForOverlap.value,prospectiveRooms.value,
  home.value?.devices||[],prospectiveWindows.value))
const overlapNames=computed(()=>[...new Set(furnitureForOverlap.value.filter(item=>overlapIds.value.has(item.id))
  .map(item=>item.name||furnitureCatalog[item.type]?.name))])
const selectedRoom = computed(() => selection.value?.kind === 'room'
  ? roomsById.value.get(selection.value.id)
  : null)
const selectedFurniture = computed(() => selection.value?.kind === 'furniture'
  ? layout.value.furniture.find(item => item.id === selection.value.id)
  : null)
const selectedDoor = computed(() => selection.value?.kind === 'door'
  ? layout.value.doors?.find(item => item.id === selection.value.id)
  : null)
const selectedEntrance = computed(() => selection.value?.kind === 'entrance' ? layout.value.entrance : null)
const selectedWall = computed(() => selection.value?.kind === 'wall'
  ? layout.value.walls?.[selection.value.id] : null)
const dimensions = ref({})
watch([selectedRoom,selectedWall],([room,wall]) => {
  dimensions.value = room ? {width:toMeters(room.width),height:toMeters(room.height)}
    : wall ? {length:toMeters(wallDistance(wall)),thickness:toMeters(wall.thickness??4)} : {}
})
const openings = computed(() => layoutDoors(layout.value))
const entrance = computed(() => entranceOpening(layout.value.entrance,layout.value.rooms))
const windows = computed(() => layoutWindows(layout.value,entrance.value))
const windowRecords=computed(()=>layout.value.windows || windows.value.map(opening=>openingData('window',opening,opening.id)))
const selectedWindow=computed(()=>selection.value?.kind==='window'?windowRecords.value.find(item=>item.id===selection.value.id):null)
const curtainPlacementMessage = '请将窗帘放到尚未安装窗帘的窗户上'
const allOpenings = computed(() => [...openings.value,...windows.value,...(entrance.value?[entrance.value]:[])])
const viewport = computed(() => fitViewport(layout.value.rooms,layout.value.walls || [],
  move.value || rectangle.value || nativeDrag.value ? draft.value : null))
const currentRoomGroups = computed(() => roomGroups(layout.value.rooms))
const allowedDraft = computed(() => draft.value?.valid && ['room','resize'].includes(draft.value.kind))
const prospectiveRooms = computed(() => {
  if (!allowedDraft.value) return layout.value.rooms
  const {candidate} = draft.value
  return [...layout.value.rooms.filter(room => room.id !== candidate.id), {...candidate,id:candidate.id || 'preview-room',name:candidate.name || '新房间'}]
})
const previewVolumeLayout=computed(()=>{
  const edit=draft.value
  if(!edit?.valid)return layout.value
  const plan=copyLayout(layout.value)
  const candidate=edit.candidate
  plan.rooms=prospectiveRooms.value
  if(edit.kind==='furniture'){
    const item=plan.furniture.find(item=>item.id===move.value?.id)
    if(item)Object.assign(item,candidate)
    else if(placement.value?.kind==='furniture')plan.furniture.push({id:'preview-furniture',type:placement.value.type,...candidate})
  }
  if(edit.kind==='wall')plan.walls[edit.index]=candidate
  if(edit.kind==='door')plan.doors=plan.doors.map(item=>item.id===candidate.id?candidate:item)
  if(edit.kind==='entrance')plan.entrance=candidate
  if(edit.kind==='window')plan.windows=windowRecords.value.map(item=>item.id===candidate.id?candidate:item)
  return plan
})
const prospectiveWindows=computed(()=>draft.value?.valid&&['room','resize','window','entrance'].includes(draft.value.kind)
  ? windowsFor(previewVolumeLayout.value) : windows.value)
const volumeOverlapIds=computed(()=>overlapIds.value.has(previewFurnitureId)
  ? new Set([...overlapIds.value,'preview-furniture']) : overlapIds.value)
const losingDoors = computed(() => openings.value.filter(door => !doorOpening(door,prospectiveRooms.value)).length)
const losingEntrance = computed(() => !!entrance.value && !entranceOpening(layout.value.entrance,prospectiveRooms.value))
const physicalGroups = computed(() => allowedDraft.value ? roomGroups(prospectiveRooms.value) : currentRoomGroups.value)
const connectionWarning = computed(() => {
  const rooms = prospectiveRooms.value
  if (rooms.length < 2) return ''
  const regions = physicalGroups.value
  if (regions.length > 1) {
    const names = regions.map(group => group.map(room => room.name).join('、')).join(' ｜ ')
    return '房间分隔为 '+regions.length+' 个区域（'+names+'）。将房间边缘贴合后可添加门。'
  }
  const connected = roomGroups(rooms,openings.value.filter(door => doorOpening(door,rooms)))
  if (connected.length > 1) return '房间分为 '+connected.length+' 组通过门连通的区域。全屋清扫前需要补齐连接门。'
  return ''
})
const reachabilityWarning = ref('')
const routeDraft = computed(() => {
  if (connectionWarning.value) return null
  const candidate = draft.value, wall = tool.value === 'wall' ? wallPreview.value : null
  if (!candidate?.valid && !wall?.valid) return null
  const plan = JSON.parse(JSON.stringify(layout.value))
  plan.rooms = prospectiveRooms.value
  plan.doors = (plan.doors || []).filter(door => doorOpening(door,plan.rooms))
  if (plan.entrance && !entranceOpening(plan.entrance,plan.rooms)) delete plan.entrance
  if(plan.windows)plan.windows=plan.windows.filter(item=>windowOpening(item,plan.rooms))
  if (candidate?.kind === 'furniture' && move.value) {
    const item = plan.furniture.find(item => item.id === move.value.original.id)
    if (item) Object.assign(item,candidate.candidate)
  } else if (candidate?.kind === 'furniture') {
    plan.furniture.push({id:'preview-item',type:placement.value.type,...candidate.candidate})
  }
  if (candidate?.kind === 'wall') plan.walls[candidate.index] = candidate.candidate
  if (candidate?.kind === 'door'&&candidate.valid)
    plan.doors=plan.doors.map(door=>door.id===candidate.candidate.id?candidate.candidate:door)
  if (wall?.valid) {
    const {valid,...geometry} = wall
    plan.walls = [...(plan.walls || []),geometry]
  }
  return plan.furniture.some(item=>item.type===robotType) ? plan : null
})
watch(() => routeDraft.value ? JSON.stringify(routeDraft.value) : '',(serialized,_,onCleanup) => {
  reachabilityWarning.value = ''
  if (!serialized) return
  let active = true
  const timer = setTimeout(async () => {
    const plan = JSON.parse(serialized)
    try {
      const robots=plan.furniture.filter(item=>item.type===robotType)
      const furnitureId=(robots.find(item=>item.id===activeRobot.value?.id)||robots[0])?.id
      const check = await api('/robot/check','POST',{layout:plan,allRooms:true,furnitureId})
      if (active && !check.ready) reachabilityWarning.value = check.message
    } catch {
      // Layout validation feedback remains available while the route preview is unavailable.
    }
  },220)
  onCleanup(() => {active=false;clearTimeout(timer)})
})

const instructions = computed(() => {
  if (!editing.value) return '单击设备或窗户切换开关 · 双击设备打开控制面板 · '+(volume.value?'拖动旋转，滚轮缩放':'单击房间查看环境')
  if (editing.value && placement.value?.type === curtainType) return curtainPlacementMessage
  if (notice.value) return notice.value
  if (volume.value) return placement.value ? '在三维图上点击房间放置' : '左键拖动物件，右键拖动或拖拽空白处旋转'
  if (tool.value === 'rectangle') return layout.value.rooms.length ? '沿已有墙体拖出一个矩形房间' : '在空白处按下并拖动，绘制第一个房间'
  if (tool.value === 'door') return '在两个相邻房间的共用墙上点击放置门'
  if (tool.value === 'entrance') return '点击房间外墙设置入户门，每套户型可以设置一扇'
  if (tool.value === 'window') return '点击外墙添加窗户'
  if (['door','entrance','window'].includes(selection.value?.kind)) return '沿墙拖动选中的门窗，调整位置'
  if (tool.value === 'wall') return startWall.value ? '点击放置墙体终点' : '在房间边界或已有墙段上点击确定起点'
  if (placement.value?.kind === 'room') return layout.value.rooms.length ? '将房间拖到已有墙体旁并贴合' : '将第一个房间放到图纸空白处'
  if (placement.value?.kind === 'furniture') return '将「' + furnitureCatalog[placement.value.type].name + '」放进一个房间'
  return '拖动房间调整位置，选中后拖右下角调整大小'
})

function commit(message) {
  roomError.value = ''
  robotError.value = ''
  const detached=syncCurtains(layout.value,windows.value)
  if (layoutSignature(lastEdit) !== layoutSignature(layout.value)) {
    undoStack.value = [...undoStack.value,lastEdit].slice(-20)
    redoStack.value = []
    lastEdit = copyLayout(layout.value)
  }
  notice.value = detached ? message+'，对应窗帘已解除绑定' : message
}

function loadSavedLayout() {
  if (!home.value) return
  savedLayout.value = readLayout(home.value.layout)
  layout.value = copyLayout(savedLayout.value)
  lastEdit = copyLayout(savedLayout.value)
  undoStack.value = []
  redoStack.value = []
  cancelEditing()
}

async function saveLayout() {
  if (!editing.value || !unsaved.value || conflict.value || saving.value || move.value || rectangle.value || nativeDrag.value) return
  submitting.value = true
  error.value = ''
  try {
    const saved = await persist({...copyLayout(layout.value),version:savedLayout.value.version})
    savedLayout.value = copyLayout(saved)
    layout.value = copyLayout(saved)
    lastEdit = copyLayout(saved)
    if (conflict.value) loadSavedLayout()
    notice.value = ''
  } catch(e) {
    error.value=e.message
    await refresh().catch(() => {})
  } finally {
    submitting.value = false
  }
}

function restoreLayout(backwards) {
  const from = backwards ? undoStack : redoStack
  const to = backwards ? redoStack : undoStack
  if (!canEdit.value || !from.value.length) return
  const previous = copyLayout(layout.value)
  layout.value = {...copyLayout(from.value.pop()),version:savedLayout.value.version}
  to.value.push(previous)
  lastEdit = copyLayout(layout.value)
  cancelEditing()
  notice.value = backwards ? '已撤销户型修改' : '已重做户型修改'
}

function select(kind, id) {
  if (!canEdit.value || tool.value) return
  if(kind==='furniture'&&robotItems.value.some(item=>item.id===id))selectRobot(id)
  if (placement.value?.kind === 'furniture' && kind === 'room') {
    const room = roomsById.value.get(id)
    placeAt({ x: room.x + room.width / 2, y: room.y + room.height / 2 })
    return
  }
  selection.value = { kind, id }
  notice.value = ''
  roomError.value = ''
}

function robotAlreadyPlaced(type) {
  if(type!==robotType || !robotItems.value.length)return false
  cancelEditing()
  notice.value='每个户型只能放置一台扫地机器人，请拖动已有机器人调整起点'
  return true
}

function togglePlacement(kind, type) {
  if (!canEdit.value) return
  if (robotAlreadyPlaced(type)) return
  const isActive = placement.value?.kind === kind && placement.value.type === type
  cancelEditing()
  placement.value = isActive ? null : { kind, type }
}

function beginPaletteDrag(event, kind, type) {
  if (!canEdit.value || !activeDrawing.value || robotAlreadyPlaced(type)) {event.preventDefault();return}
  cancelEditing()
  paletteCoordinates = activeDrawing.value.captureCoordinates()
  placement.value = { kind, type }
  nativeDrag.value = true
  event.dataTransfer.effectAllowed = 'copy'
  event.dataTransfer.setData('application/x-smart-home-placement', 'template')
}

function endPaletteDrag() {
  nativeDrag.value = false
  paletteCoordinates = null
  placement.value = null
  draft.value = null
}

function placementAt(point) {
  const { kind, type } = placement.value
  if (kind === 'room') {
    const candidate = { ...roomSize, x: snap(point.x - roomSize.width / 2), y: snap(point.y - roomSize.height / 2) }
    return newRoomDraft(candidate)
  }
  return furnitureAt(point,type)
}

function furnitureAt(point,type,id) {
  let candidate
  if (type===curtainType) {
    const installed=new Set(layout.value.furniture.filter(item=>item.id!==id).map(item=>item.windowId))
    const window=nearestCurtainWindow(point,windows.value,28)
    if (window&&!installed.has(window.id)) candidate=curtainBinding(window,roomsById.value.get(window.roomId))
  } else {
    candidate=locateFurniture(point,type,layout.value.rooms)
  }
  return {kind:'furniture',candidate,valid:!!candidate,point,template:furnitureCatalog[type],
    message:!candidate&&type===curtainType?curtainPlacementMessage:undefined}
}

function placeAt(point) {
  if (robotAlreadyPlaced(placement.value?.type)) return
  const result = placementAt(point)
  if (!result.valid) {
    notice.value = result.message || '请把家具放进有足够空间的房间'
    return
  }

  if (result.kind === 'room') {
    addRoom(result.candidate)
  } else {
    const id = crypto.randomUUID()
    const type = placement.value.type
    layout.value.furniture.push({ id, type, ...result.candidate })
    if(type===robotType)selectRobot(id)
    selection.value = { kind: result.kind, id }
    commit('已添加' + furnitureCatalog[type].name)
  }
  placement.value = null
  draft.value = null
}

function addRoom(candidate) {
  const id = crypto.randomUUID()
  let number = 1
  while (layout.value.rooms.some(room => room.name === '新房间 ' + number)) number++
  const name = '新房间 ' + number
  layout.value.rooms.push({id,name,tone:'new',...candidate})
  selection.value = {kind:'room',id}
  commit('已添加'+name+removeInvalidOpenings())
}

const clicks = new Map()
const pendingWindows=new Set()
async function toggleWindow(id) {
  if (editing.value || unsaved.value || !home.value || pendingWindows.has(id)) return
  const open=!home.value.env.openWindows?.includes(id)
  pendingWindows.add(id)
  try {
    await api('/windows/'+encodeURIComponent(id),'PUT',{open})
    await refresh()
    notify(open?'窗户已打开':'窗户已关闭')
  } catch (e) {
    notify(e.message,true)
  } finally {
    pendingWindows.delete(id)
  }
}
const switching = new Set()
function cancelClicks() {
  clicks.forEach(timer=>clearTimeout(timer))
  clicks.clear()
}
watch([editing,volume],cancelClicks)
onBeforeUnmount(cancelClicks)

function clickDevice(id) {
  if (editing.value) return
  // Resolve both clicks before sending a command, even on the shared 3D canvas.
  if (clicks.has(id)) {
    clearTimeout(clicks.get(id))
    clicks.delete(id)
    if (volume.value) volumeDrawing.value?.collapseView()
    if (activeRobot.value?.id===id) openRobot(id)
    else openDevice(id)
    return
  }
  clicks.set(id,setTimeout(()=>{
    clicks.delete(id)
    toggleDevice(id)
  },350))
}

async function toggleDevice(id) {
  if (editing.value || unsaved.value || switching.has(id) || !home.value) return
  if (activeRobot.value?.id===id) {
    if (robotState.value.status==='归位中') return notify('扫地机器人正在归位')
    return toggleRobot()
  }
  const device=home.value.devices.find(d=>d.id===id)
  if (!device) return
  if (!device.online) return notify(device.name+' 已离线',true)
  const {power,opening}=device.state
  const curtain=typeof opening==='number'
  if (!curtain && typeof power!=='boolean') return notify('此设备没有电源开关，请双击查看详情')
  switching.add(id)
  try {
    await api('/devices/'+id+'/commands','POST',{
      requestId:crypto.randomUUID(), capability:curtain?'opening':'power',
      value:curtain?(opening>0?0:100):!power
    })
    await refresh()
  } catch (e) {
    notify(e.message,true)
  } finally {
    switching.delete(id)
  }
}

function openDevice(id) {
  if (home.value.devices.some(device=>device.id===id)) emit('open-device',id)
}
function openRobot(id) {
  selectRobot(id)
  if(!editing.value)emit('open-device',id)
}
function selectRobot(id) {
  selectedRobotId.value=id
  robotError.value=''
}

function previewDrop(event) {
  if (!canEdit.value || !nativeDrag.value) return
  event.preventDefault()
  event.dataTransfer.dropEffect = 'copy'
  const point=paletteCoordinates(event)
  draft.value = point?placementAt(point):null
}

function dropTemplate(event) {
  if (!canEdit.value || !nativeDrag.value) return
  event.preventDefault()
  const point=paletteCoordinates(event)
  if(point)placeAt(point)
  endPaletteDrag()
}

function startMove(kind, id, event, projector) {
  if (!canEdit.value || tool.value) return
  if(kind==='furniture' && home.value.devices.some(d=>d.id===id))selected.value=id
  if (event.button !== 0 || move.value || placement.value) return
  const wall = kind === 'wall' || kind === 'wall-end'
  const entity = wall ? layout.value.walls[id] : kind === 'furniture'
    ? layout.value.furniture.find(item => item.id === id)
    : kind==='door' ? layout.value.doors?.find(item=>item.id===id)
    : kind==='entrance' ? layout.value.entrance
    : kind==='window' ? windowRecords.value.find(item=>item.id===id)
    : roomsById.value.get(id)
  if (!entity) return
  if(entity.type===robotType)selectRobot(id)
  select(wall ? 'wall' : kind === 'resize' ? 'room' : kind,id)
  const coordinates=projector||activeDrawing.value.captureCoordinates()
  const origin=coordinates(event)
  if(!origin)return
  move.value = {kind,id,entity,original:{...entity},origin,coordinates,pointerId:event.pointerId}
  event.currentTarget.setPointerCapture(event.pointerId)
}

function moveAt(point) {
  const { kind, id, original, origin } = move.value
  const dx = point.x - origin.x
  const dy = point.y - origin.y
  if (Math.hypot(dx, dy) < 4) return null
  if (kind === 'wall' || kind === 'wall-end') return wallDrag(kind,id,original,dx,dy)
  if (['door','entrance','window'].includes(kind)) {
    const opening=kind==='door'?doorOpening(original,layout.value.rooms)
      :kind==='entrance'?entrance.value:windowOpening(original,layout.value.rooms)
    if(!opening)return null
    const preview=openingAt(kind,{x:opening.x+dx,y:opening.y+dy},id)
    return {kind,preview,valid:!!preview,candidate:preview?openingData(kind,preview,id):null,
      message:kind==='door'?'房门需要放在两个房间的共用墙上，且不能和其他门重叠':'请拖到空着的房间外墙，避开其他门窗'}
  }

  if (kind === 'furniture') {
    const room = roomsById.value.get(original.roomId)
    const center = { x: room.x + original.x + dx, y: room.y + original.y + dy }
    return furnitureAt(center,original.type,id)
  }

  let candidate = { ...original, x: snap(original.x + dx), y: snap(original.y + dy) }
  if (kind === 'resize') {
    const minimum = minimumRoomSize(original.id, layout.value.furniture)
    candidate = {
      ...original,
      width: Math.max(minimum.width, snap(original.width + dx)),
      height: Math.max(minimum.height, snap(original.height + dy)),
    }
  }
  if (kind === 'room') {
    const otherRooms=layout.value.rooms.filter(room=>room.id!==original.id)
    if (otherRooms.length) candidate=attachRoom(candidate,otherRooms,layout.value.walls || []) || candidate
  }
  const message = roomAdjustmentError(candidate)
  return {kind,candidate,valid:!message,message}
}

function roomAdjustmentError(candidate) {
  const rooms = layout.value.rooms
  if (!roomFits(candidate,rooms)) return '房间尺寸或位置无效，或与其他房间重叠'
  if (rooms.length < 2) return ''
  const others = rooms.filter(room => room.id!==candidate.id)
  const adjustedGroups = roomGroups([...others,candidate])
  const groupById = new Map()
  adjustedGroups.forEach((group,index) => group.forEach(room => groupById.set(room.id,index)))
  for (const group of currentRoomGroups.value) {
    const destinations = new Set(group.map(room => groupById.get(room.id)))
    if (destinations.size > 1) return '调整会分隔原本相连的房间，共用墙必须有一段重合'
  }
  if (!attachRoom(candidate,others,layout.value.walls || [],0)) return '房间必须贴合已有墙体，共用墙必须有一段重合'
  return ''
}

function wallDistance(wall) {
  return Math.hypot(wall.x2-wall.x1,wall.y2-wall.y1)
}

function wallWithLength(wall,length) {
  const ratio=length/wallDistance(wall)
  return {...wall,x2:wall.x1+(wall.x2-wall.x1)*ratio,y2:wall.y1+(wall.y2-wall.y1)*ratio}
}

function wallFits(wall) {
  return wallDistance(wall)>=5-1e-6 && fitsCoordinates(wall.x1,wall.y1,wall.x2,wall.y2)
}

function wallDrag(kind,index,wall,dx,dy) {
  if (kind === 'wall-end') {
    const length=wallDistance(wall)
    const projected=length+(dx*(wall.x2-wall.x1)+dy*(wall.y2-wall.y1))/length
    const candidate=wallWithLength(wall,Math.max(5,snap(projected)))
    return {kind:'wall',index,candidate,valid:wallFits(candidate)}
  }
  const origin={x:wall.x1+dx,y:wall.y1+dy}
  const otherWalls=layout.value.walls.filter((_,i)=>i!==index)
  const anchor=nearestWallPoint(origin,layout.value.rooms,otherWalls,allOpenings.value)
  const x1=anchor?.x ?? snap(origin.x), y1=anchor?.y ?? snap(origin.y)
  const candidate={...wall,x1,y1,x2:x1+wall.x2-wall.x1,y2:y1+wall.y2-wall.y1}
  return {kind:'wall',index,candidate,valid:!!anchor&&wallFits(candidate)}
}

function previewPointer(event) {
  if (!canEdit.value) return
  const coordinates=rectangle.value?.coordinates || move.value?.coordinates || activeDrawing.value?.toCanvasPoint
  if(!coordinates)return
  const point=coordinates(event)
  if(!point){draft.value=null;return}
  if (rectangle.value?.pointerId === event.pointerId) {
    draft.value = rectangleAt(point)
    return
  }
  if (tool.value === 'door') {
    doorPreview.value = doorAt(point,layout.value.rooms,openings.value)
    return
  }
  if (tool.value === 'entrance' || tool.value === 'window') {
    doorPreview.value = openingAt(tool.value,point)
    return
  }
  if (tool.value === 'wall') {
    wallPreview.value = startWall.value ? wallEnd(point) : wallAnchor(point)
    return
  }
  if (move.value?.pointerId === event.pointerId) draft.value = moveAt(point)
  else if (placement.value && !nativeDrag.value) draft.value = placementAt(point)
}

function wallAnchor(point) {
  return nearestWallPoint(point,layout.value.rooms,layout.value.walls || [],allOpenings.value)
}

function openingAt(kind,point,id) {
  const rooms=layout.value.rooms
  if (kind==='door') return doorAt(point,rooms,openings.value.filter(item=>item.id!==id))
  if (kind==='entrance') return entranceAt(point,rooms,windows.value)
  const blocked=windows.value.filter(item=>item.id!==id)
  if(entrance.value)blocked.push(entrance.value)
  const span=windowRecords.value.find(item=>item.id===id)?.width || 55
  return windowAt(point,rooms,span,blocked)
}

function resizeWindow(event){
  const input=event.target, old=selectedWindow.value
  if(!old||saving.value)return
  const candidate={...old,width:Math.round(input.valueAsNumber*5000)/100}
  const opening=windowOpening(candidate,layout.value.rooms)
  if(!input.checkValidity()||!opening||allOpenings.value.some(o=>o.id!==old.id&&overlapOpenings(o,opening))){
    input.value=toMeters(old.width)
    notice.value='窗宽需为 0.4 至 3.6 米，不能超出外墙或重叠'
    return
  }
  layout.value.windows=windowRecords.value.map(w=>w.id===old.id?candidate:w)
  commit('窗宽已调整')
}

function openingData(kind,opening,id) {
  if(kind==='door'){
    const {roomA,roomB,x,y}=opening
    return {id,roomA,roomB,x,y,width:opening.width}
  }
  const {roomId,side,offset}=opening
  return kind==='entrance'?{roomId,side,offset}:{id,roomId,side,offset,width:opening.width}
}

function wallEnd(point) {
  const {x1,y1} = startWall.value
  const dx = point.x-x1, dy = point.y-y1
  const horizontal = Math.abs(dx) >= Math.abs(dy)
  const delta = horizontal ? dx : dy
  const fixedLength = wallLength.value === '' ? null : fromMeters(wallLength.value)
  const start = horizontal ? x1 : y1
  const end = fixedLength === null ? snap(start+delta) : start+Math.sign(delta)*fixedLength
  const wall={x1,y1,x2:horizontal?end:x1,y2:horizontal?y1:end}
  return {...wall,valid:(fixedLength===null||fixedLength>=5)&&wallFits(wall)}
}

function finishMove(event) {
  if (!canEdit.value) return
  if (rectangle.value?.pointerId === event.pointerId) {
    const result = rectangleAt(rectangle.value.coordinates(event))
    rectangle.value = null
    draft.value = null
    if (!result.valid) {
      notice.value = result.message
      return
    }
    tool.value = null
    addRoom(result.candidate)
    return
  }
  if (move.value?.pointerId !== event.pointerId) return
  const point=move.value.coordinates(event)
  const result=point?moveAt(point):null
  if (result?.valid && Object.entries(result.candidate).some(([field,value])=>move.value.original[field]!==value)) {
    if(result.kind==='window')layout.value.windows=windowRecords.value.map(item=>item.id===move.value.id?result.candidate:item)
    else Object.assign(move.value.entity,result.candidate)
    const removed = removeInvalidOpenings()
    const message = ({wall:'已调整墙体',furniture:'已移动家具',door:'已移动房门',entrance:'已移动入户门',window:'已移动窗户'})[result.kind] || '已调整房间布局'
    commit(message+removed)
  } else if (result && !result.valid) {
    if (result.message) {
      roomError.value = result.message+'，已保留原布局'
    }
    notice.value = result.kind === 'furniture'
      ? (result.message || '家具需要放在房间内')+'，已保留原位置'
      : result.kind === 'wall' ? '墙体起点要贴合已有墙体，墙段必须在图纸范围内' : ''
  }
  move.value = null
  draft.value = null
}

function cancelMove(event) {
  if (rectangle.value?.pointerId === event.pointerId) {
    rectangle.value = null
    draft.value = null
  }
  if (move.value?.pointerId !== event.pointerId) return
  move.value = null
  draft.value = null
}

function finishClick(event) {
  if (!canEdit.value) return
  if(tool.value==='entrance'||tool.value==='window'){
    const kind=tool.value
    const opening=openingAt(kind,drawing.value.toCanvasPoint(event))
    if(!opening){notice.value='请点击空着的房间外墙，避开其他门窗';return}
    const id=kind==='entrance'?'entrance':crypto.randomUUID()
    const candidate=openingData(kind,opening,id)
    if(kind==='entrance')layout.value.entrance=candidate
    else layout.value.windows=[...windowRecords.value,candidate]
    cancelEditing()
    selection.value={kind,id}
    commit(kind==='entrance'?'已设置入户门':'已添加窗户')
    return
  }
  if(tool.value==='door'){
    const door=doorAt(drawing.value.toCanvasPoint(event),layout.value.rooms,openings.value)
    if(!door){notice.value='这里无法放门，请点击足够宽的共用墙，避开已有门口';return}
    const {roomA,roomB,x,y}=door
    const id=crypto.randomUUID()
    layout.value.doors ||= []
    layout.value.doors.push({id,roomA,roomB,x,y,width:door.width})
    cancelEditing()
    selection.value={kind:'door',id}
    commit('门已添加')
    return
  }
  if(tool.value==='wall'){
    const p=drawing.value.toCanvasPoint(event)
    if(!startWall.value){
      const anchor=wallAnchor(p)
      if(!anchor){notice.value='墙体起点必须依附于房间边界或已有墙段';return}
      startWall.value={x1:anchor.x,y1:anchor.y};notice.value='';return
    }
    const {x1,y1,x2,y2,valid}=wallEnd(p)
    if(!valid){notice.value='墙长至少为 0.1m，请检查长度和方向';return}
    layout.value.walls ||= []
    layout.value.walls.push({x1,y1,x2,y2})
    cancelEditing();commit('已添加墙体');return
  }
  if (placement.value && !nativeDrag.value) placeAt(drawing.value.toCanvasPoint(event))
}

async function toggleRobot(dock=false) {
  if (!robotVisible.value || robotBusy.value || (unsaved.value&&!cleaning.value&&!dock)) return
  robotError.value=''
  try {
    await robotCommand(activeRobot.value.id,dock?'dock':cleaning.value?'stop':'start')
  } catch (e) {
    robotError.value=e.message
    notify(e.message,true)
  }
}

function toggleEditing() {
  if (role.value!=='admin' || saving.value) return
  cancelEditing()
  editing.value=!editing.value
}

function cancelEditing() {
  tool.value=null
  startWall.value=null
  wallPreview.value=null
  doorPreview.value=null
  rectangle.value=null
  nativeDrag.value=false
  paletteCoordinates=null
  placement.value = null
  selection.value = null
  draft.value = null
  move.value = null
  notice.value = ''
  roomError.value = ''
}

function activateTool(next) {
  if (!canEdit.value) return
  const active = tool.value === next
  cancelEditing()
  if (!active) tool.value = next
}

function snappedPoint(point) {
  return {x:snap(point.x),y:snap(point.y)}
}

function startRectangle(event) {
  if (tool.value !== 'rectangle' || !canEdit.value || event.button !== 0 || rectangle.value) return
  const coordinates = drawing.value.captureCoordinates()
  const origin = snappedPoint(coordinates(event))
  rectangle.value = {origin,coordinates,pointerId:event.pointerId}
  notice.value = ''
  event.currentTarget.setPointerCapture(event.pointerId)
}

function rectangleAt(point) {
  const {origin} = rectangle.value
  const end = snappedPoint(point)
  const candidate = {x:Math.min(origin.x,end.x),y:Math.min(origin.y,end.y),width:Math.abs(end.x-origin.x),height:Math.abs(end.y-origin.y)}
  if (candidate.width < 90 || candidate.height < 70)
    return {kind:'room',candidate,valid:false,message:'房间至少需要 1.8m × 1.4m'}
  return newRoomDraft(candidate)
}

function newRoomDraft(candidate) {
  const attached=attachRoom(candidate,layout.value.rooms,layout.value.walls || [])
  const message=roomFits(candidate,layout.value.rooms)
    ? '新房间至少有一条边需要贴合已有墙体'
    : '新房间的位置或尺寸无效，或与已有房间重叠'
  return {kind:'room',candidate:attached || candidate,valid:!!attached,message}
}

function removeInvalidOpenings() {
  const doors = layout.value.doors || []
  const remaining = doors.filter(door => doorOpening(door,layout.value.rooms))
  if (remaining.length !== doors.length) layout.value.doors = remaining
  const removed=doors.length-remaining.length
  let message=removed?'，已移除 '+removed+' 扇失去共用墙的门':''
  if (layout.value.entrance && !entranceOpening(layout.value.entrance,layout.value.rooms)) {
    delete layout.value.entrance
    message+='，已移除失去外墙的入户门'
  }
  if (layout.value.windows) {
    const windows=layout.value.windows.filter(item=>windowOpening(item,layout.value.rooms))
    if(windows.length!==layout.value.windows.length){
      layout.value.windows=windows
      message+='，已移除失去外墙的窗户'
    }
  }
  return message
}

function renameRoom(event) {
  if (!canEdit.value) return
  const room = selectedRoom.value
  const name = event.target.value.trim()
  if (!name || name === room.name) {
    event.target.value = room.name
    return
  }
  room.name = name
  commit('已更新房间名称')
}

function saveRoomDimensions() {
  if (!canEdit.value || !selectedRoom.value) return
  const room=selectedRoom.value
  const width = fromMeters(dimensions.value.width), height = fromMeters(dimensions.value.height)
  const minimum=minimumRoomSize(room.id,layout.value.furniture)
  if (!Number.isFinite(width) || !Number.isFinite(height) || width<minimum.width || height<minimum.height) {
    notice.value='该房间至少需要 '+metersLabel(minimum.width)+' × '+metersLabel(minimum.height)+'，才能容纳现有家具'
    return
  }
  if (room.width===width && room.height===height) return
  const message = roomAdjustmentError({...room,width,height})
  if (message) {
    roomError.value = message+'，已保留原尺寸'
    return
  }
  Object.assign(room,{width,height})
  commit('已调整房间尺寸'+removeInvalidOpenings())
}

function saveWallDimensions() {
  if (!canEdit.value || !selectedWall.value) return
  const length=fromMeters(dimensions.value.length),thickness=fromMeters(dimensions.value.thickness)
  const wall=selectedWall.value
  const resized=dimensions.value.length===toMeters(wallDistance(wall)) ? wall : wallWithLength(wall,length)
  if (!Number.isFinite(thickness) || thickness<1 || thickness>20 || !wallFits(resized)) {
    notice.value='墙长至少为 0.1m，墙厚为 0.02m 至 0.4m'
    return
  }
  Object.assign(wall,resized,{thickness})
  commit('已调整墙体尺寸')
}

function removeSelected() {
  if (!canEdit.value) return
  const room = selectedRoom.value
  const door = selectedDoor.value
  const wall = selectedWall.value
  if (room) {
    if (layout.value.furniture.some(item => item.roomId === room.id)) {
      notice.value = '请先移出房间内的家具'
      return
    }
    layout.value.rooms = layout.value.rooms.filter(item => item.id !== room.id)
  } else if (selectedFurniture.value) {
    layout.value.furniture = layout.value.furniture.filter(item => item.id !== selectedFurniture.value.id)
  } else if (door) {
    layout.value.doors = layout.value.doors.filter(item => item.id !== door.id)
  } else if (wall) {
    layout.value.walls.splice(selection.value.id,1)
  } else if (selectedWindow.value) {
    layout.value.windows=windowRecords.value.filter(item=>item.id!==selectedWindow.value.id)
    selection.value=null
    commit('已移除窗户')
    return
  } else if (selectedEntrance.value) {
    delete layout.value.entrance
    selection.value = null
    commit('已移除入户门')
    return
  }
  const removed = removeInvalidOpenings()
  selection.value = null
  const message=room?'已移除房间':door?'已移除门':wall?'已移除墙体':'已移除家具'
  commit(message+removed)
}

function deleteOpening(event) {
  if (!canEdit.value || !['door','entrance','window'].includes(selection.value?.kind)) return
  if (event.target.closest('input,textarea,select,[contenteditable="true"]')) return
  event.preventDefault()
  removeSelected()
}
</script>

<template>
  <section id="space" class="space-module" :class="{viewing3d:volume&&!editing}" aria-label="空间与家具" @keydown.esc="cancelEditing" @keydown.delete="deleteOpening">
    <aside v-show="!volume||editing" class="panel catalog" aria-labelledby="catalog-heading">
      <button v-if="role==='admin' && editing" type="button" class="room-tool" :draggable="canEdit" :disabled="!canEdit"
        :aria-pressed="placement?.kind === 'room'" @click="togglePlacement('room')"
        @dragstart="beginPaletteDrag($event, 'room')" @dragend="endPaletteDrag">
        <span class="tile-icon"><AppIcon name="layout" /></span>
        <span><strong>添加房间</strong><small>{{layout.rooms.length?'拖到已有墙体旁':'拖到图纸空白处'}}</small></span>
        <AppIcon name="plus" class="tool-plus" />
      </button>
      <h2 id="catalog-heading">家具库</h2>
      <p v-if="canEdit" class="catalog-help">拖入房间，或选中后点击图纸</p>
      <label class="search-field">
        <AppIcon name="search" />
        <input v-model="search" type="search" aria-label="搜索家具或设备" placeholder="搜索家具或设备">
      </label>
      <div class="filters" aria-label="家具分类">
        <button v-for="item in categories" :key="item" type="button"
          :aria-pressed="category === item" @click="category = item">{{ item }}</button>
      </div>
      <div class="catalog-items">
        <ul class="template-list">
          <li v-for="[type, template] in visibleTemplates" :key="type">
            <component :is="canEdit?'button':'div'" :type="canEdit?'button':undefined" class="template-row" :class="{'can-place':canEdit}"
              :draggable="canEdit" :data-template-type="type"
              :aria-pressed="canEdit?(placement?.kind === 'furniture' && placement.type === type):undefined"
              @click="togglePlacement('furniture', type)"
              @dragstart="beginPaletteDrag($event, 'furniture', type)" @dragend="endPaletteDrag">
              <span class="tile-icon"><AppIcon :name="template.icon" /></span>
              <span><strong>{{ template.name }}</strong><small>{{type===robotType && robotItems.length?'已放置 · 每个户型限一台':template.detail}}</small></span>
              <AppIcon v-if="canEdit && !(type===robotType && robotItems.length)" name="plus" class="tool-plus" />
            </component>
          </li>
        </ul>
        <p v-if="!visibleTemplates.length" class="empty-state" role="status">没有找到匹配的模板。</p>
      </div>
    </aside>

    <div class="panel floorplan" aria-labelledby="plan-heading">
      <div class="plan-top">
      <div class="panel-heading">
        <div>
          <h2 id="plan-heading">{{volume?(editing?'三维编辑':'三维户型'):'户型平面图'}}</h2>
          <p class="plan-instructions" role="status">{{ instructions }}</p>
        </div>
        <div v-if="!volume" class="zoom-bar" aria-label="平面图缩放">
          <button type="button" aria-label="缩小图纸" :disabled="zoom <= 80" @click="zoom -= 10"><AppIcon name="minus" /></button>
          <output aria-label="缩放比例">{{ zoom }}%</output>
          <button type="button" aria-label="放大图纸" :disabled="zoom >= 140" @click="zoom += 10"><AppIcon name="plus" /></button>
          <button type="button" aria-label="适应画布" @click="zoom = 100"><AppIcon name="fit" /></button>
        </div>
      </div>
      <div class="controls primary-actions">
        <button v-if="role==='admin'" type="button" :class="editing?'exit-edit-button':'save-layout-button'" :disabled="saving"
          @click="toggleEditing">{{editing?'退出编辑':'编辑布局'}}</button>
        <button v-if="role==='admin'" :disabled="saving||conflict" @click="importing=true">图片导入</button>
        <button @click="volume=!volume;cancelEditing()">{{volume?'二维户型':'三维户型'}}</button>
        <button v-if="robotVisible" :disabled="robotBusy || robotState.status==='归位中' || (unsaved && !cleaning)" @click="toggleRobot()">{{robotLabel(robotState,'启动扫地机器人')}}</button>
        <button v-if="robotVisible && canClearTrail(robotState)" :disabled="robotBusy" @click="act(()=>robotCommand(activeRobot.id,'clear'))">清除轨迹</button>
        <button v-if="robotVisible && (cleaning || canResume(robotState))" :disabled="robotBusy" @click="toggleRobot(true)">归位</button>
      </div>
      </div>
      <PhotoImport v-if="importing && role==='admin'" @close="importing=false" @apply="importPhoto"/>

      <div v-if="role==='admin'&&(editing||unsaved)" class="layout-save">
        <button v-if="editing" type="button" class="save-layout-button" :disabled="!unsaved || conflict || saving || !!move || !!rectangle || nativeDrag"
          @click="saveLayout">{{submitting?'正在保存…':'保存布局'}}</button>
        <button v-if="unsaved && !conflict" type="button" class="exit-edit-button" :disabled="saving"
          @click="loadSavedLayout">放弃草稿</button>
        <span v-if="editing || unsaved" role="status" :class="{pending:unsaved}">{{unsaved?'有未保存的布局修改':'布局已保存'}}</span>
      </div>
      <p v-if="editing && robotItems.length>1" class="plan-warning" role="alert">
        当前户型已有 {{robotItems.length}} 台扫地机器人。每个户型只能放置一台，请手动保留一台后再保存。
      </p>
      <div v-if="conflict && role==='admin' && editing" class="plan-warning plan-error" role="alert">
        服务器的布局已更新，此处的草稿无法覆盖新版。
        <button type="button" :disabled="saving" @click="loadSavedLayout">{{unsaved?'放弃草稿并载入新版':'载入新版'}}</button>
      </div>
      <p v-if="robotItems.length>1 || (robotVisible && robotState.status)" class="robot-status" role="status">
        {{activeRobotLabel}}<span v-if="robotState.status"> · {{robotState.status}} · 电量 {{robotState.battery}}%</span>
      </p>
      <div v-if="role==='admin' && editing && !volume" class="controls">
          <button :disabled="saving" :aria-pressed="tool==='rectangle'" @click="activateTool('rectangle')">绘制房间</button>
          <button :disabled="saving" :aria-pressed="tool==='wall'" @click="activateTool('wall')">绘制墙体</button>
          <button :disabled="saving || layout.rooms.length<2" :aria-pressed="tool==='door'" @click="activateTool('door')">添加房门</button>
          <button v-if="!entrance" :disabled="saving || !layout.rooms.length" :aria-pressed="tool==='entrance'" @click="activateTool('entrance')">设置入户门</button>
          <button :disabled="saving || !layout.rooms.length" :aria-pressed="tool==='window'" @click="activateTool('window')">添加窗户</button>
          <button v-if="layout.walls?.length" :disabled="saving" @click="cancelEditing();layout.walls.pop();commit('已移除末段墙体')">撤销末段墙体</button>
      </div>
      <div v-if="tool==='wall'" class="controls wall-settings">
        <label>固定墙长（m） <input v-model.number="wallLength" type="number" min="0.1" step="any" placeholder="随鼠标确定"></label>
      </div>
      <p v-if="robotVisible && robotState.reason" class="plan-warning" role="status">机器人已暂停。{{robotState.reason}}</p>
      <div v-if="role==='admin' && editing && (undoStack.length || redoStack.length)" class="controls">
        <button type="button" :disabled="saving || !undoStack.length" @click="restoreLayout(true)">撤销户型修改</button>
        <button type="button" :disabled="saving || !redoStack.length" @click="restoreLayout(false)">重做户型修改</button>
      </div>
      <VolumeView v-if="volume" ref="volumeDrawing" :preview-only="unsaved" :layout="previewVolumeLayout" :editable="canEdit"
        :placing="!!placement" :placing-curtain="placement?.type===curtainType" :selection="selection" :overlap-ids="volumeOverlapIds"
        @move="startMove" @pointer-move="previewPointer" @pointer-up="finishMove" @pointer-cancel="cancelMove"
        @place="placeAt" @drag-over="previewDrop" @drop="dropTemplate" @clear-preview="draft=null"
        @window-click="toggleWindow" @device-click="clickDevice"/>
      <div v-else class="plan-stage" :class="{ 'is-placing': placement || tool, 'is-moving': move, 'is-drawing-room': tool==='rectangle' }"
        @dragover="previewDrop" @drop="dropTemplate" @dragleave.self="draft = null"
        @pointerdown.capture="startRectangle"
        @pointermove="previewPointer" @pointerup="finishMove" @pointercancel="cancelMove"
        @lostpointercapture="cancelMove" @pointerleave="!move && !rectangle && (draft = null);doorPreview=null;wallPreview=null" @click="finishClick">
        <div class="plan-frame" :style="{ transform: 'scale(' + zoom / 100 + ')' }">
          <PlanDrawing ref="drawing" :viewed-room="viewedRoom" @open-room="emit('open-room',$event)" :walls="layout.walls||[]" :rooms="layout.rooms" :furniture="layout.furniture" :viewport="viewport"
            :openings="openings" :entrance="entrance" :windows="windows" :door-preview="doorPreview" :wall-preview="wallPreview"
            :preview-only="unsaved" :editable="canEdit" :selection="selection" :draft="draft" :active-robot-id="activeRobot?.id"
            :overlap-ids="overlapIds" :preview-overlap="overlapIds.has(move?.original.id || previewFurnitureId)"
            @select="select" @move="startMove" @window-click="toggleWindow" @device-click="clickDevice" @open-device="openDevice" @select-robot="openRobot"/>
        </div>
      </div>
      <p v-if="(draft?.valid===false && draft.message) || roomError" class="plan-warning plan-error" role="alert">
        {{draft?.valid===false && draft.message ? draft.message : roomError}}
      </p>
      <p v-if="robotVisible && robotError" class="plan-warning plan-error" role="alert">{{robotError}}</p>
      <p v-if="overlapNames.length" class="plan-warning" role="status">家具位置重叠：{{overlapNames.join('、')}}</p>
      <p v-if="connectionWarning || losingDoors || losingEntrance || reachabilityWarning" class="plan-warning" :class="{'plan-error':physicalGroups.length>1}" role="status">
        <span v-if="losingDoors">此次调整会断开 {{losingDoors}} 扇房门。 </span>
        <span v-if="losingEntrance">入户门将失去外墙，调整后需要重新放置。 </span>{{connectionWarning || reachabilityWarning}}
      </p>
      <div v-if="role==='admin' && editing && (selectedRoom || selectedFurniture || selectedDoor || selectedWall || selectedEntrance || selectedWindow)" class="selection-tools">
        <label v-if="selectedRoom" class="room-name">
          房间名称 <input :key="selectedRoom.id" :value="selectedRoom.name" maxlength="16" :disabled="saving"
            @change="renameRoom" @keydown.enter.prevent="$event.target.blur()">
        </label>
        <form v-if="selectedRoom || selectedWall" class="dimension-fields" @submit.prevent="selectedRoom?saveRoomDimensions():saveWallDimensions()">
          <template v-if="selectedRoom">
            <label>房间宽度（m） <input v-model.number="dimensions.width" type="number" step="any" min="0.02" required :disabled="saving"></label>
            <label>房间深度（m） <input v-model.number="dimensions.height" type="number" step="any" min="0.02" required :disabled="saving"></label>
          </template>
          <template v-else>
            <label>墙长（m） <input v-model.number="dimensions.length" type="number" step="any" min="0.1" required :disabled="saving"></label>
            <label>墙厚（m） <input v-model.number="dimensions.thickness" type="number" step="any" min="0.02" max="0.4" required :disabled="saving"></label>
          </template>
          <button :disabled="saving">应用尺寸</button>
        </form>
        <template v-else-if="selectedFurniture">
          <label>名称<input :value="selectedFurniture.name||furnitureCatalog[selectedFurniture.type].name" :disabled="saving" @change="selectedFurniture.name=$event.target.value;commit('已改名')"></label>
          <span v-if="selectedFurniture.type===curtainType">{{selectedFurniture.windowId?'已绑定窗户 · 拖到其他窗户可更换':'未绑定 · 拖到窗户上安装'}}</span>
          <button v-else :disabled="saving" @click="selectedFurniture.angle=((selectedFurniture.angle||0)+90)%360;commit('已旋转')">旋转 90°</button>
        </template>
        <span v-else-if="selectedDoor">{{ roomsById.get(selectedDoor.roomA)?.name }} ↔ {{ roomsById.get(selectedDoor.roomB)?.name }}</span>
        <span v-else-if="selectedEntrance">入户门 · {{ roomsById.get(selectedEntrance.roomId)?.name }}外墙</span>
        <label class="room-name" v-else-if="selectedWindow">窗宽（m）
          <input :key="selectedWindow.id" type="number" required min="0.4" max="3.6" step="any" :disabled="saving"
            :value="toMeters(selectedWindow.width)" @change="resizeWindow" @keydown.enter.prevent="$event.target.blur()">
        </label>
        <button type="button" :disabled="saving" @click="removeSelected">{{ selectedRoom ? '移除房间' : selectedDoor ? '移除房门' : selectedEntrance ? '移除入户门' : selectedWindow ? '移除窗户' : selectedWall ? '移除墙体' : '移除家具' }}</button>
        <button type="button" class="selection-done" @click="cancelEditing">完成</button>
      </div>
      <div v-if="!volume" class="plan-footer">
        <span class="plan-legend">
          <span v-if="windows.length"><i class="legend-window"></i>窗户</span>
          <span v-if="entrance"><i class="legend-entrance"></i>入户门</span>
          <span v-if="openings.length"><i class="legend-door"></i>房门</span>
        </span>
      </div>
    </div>
  </section>
</template>

<style scoped>
.space-module { display: grid; grid-template-columns: minmax(178px, 201px) minmax(0, 1fr); gap: 14px; min-width: 0; }
.catalog { display:flex; flex-direction:column; min-height:0; padding: 16px; }
.catalog h2 { margin-bottom: 14px; }
.catalog-help { color: var(--muted); font-size: 11px; margin-bottom: 10px; }
.room-tool, .template-row {
  width: 100%;
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  text-align: left;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  padding: 6px 3px;
}
.room-tool, .template-row.can-place {cursor:grab;}
.room-tool { margin-bottom: 13px; background: #edf3ea; border-color: #dae7d9; padding: 7px; }
.room-tool:hover, .template-row.can-place:hover, .room-tool[aria-pressed="true"], .template-row[aria-pressed="true"] {
  background: var(--tint);
  border-color: #9ab9a6;
}
.room-tool strong, .template-row strong { display: block; font-size: 13px; }
.room-tool small, .template-row small { display: block; margin-top: 2px; color: var(--muted); font-size: 11px; }
.tool-plus { color: var(--accent); width: 13px; height: 13px; }
.search-field { display: flex; min-width: 0; align-items: center; gap: 7px; padding: 0 9px; border: 1px solid var(--line); border-radius: 9px; background: #f6f7f2; color: var(--muted); }
.search-field:focus-within { border-color: var(--accent); }
.search-field input { width: 100%; min-width: 0; border: 0; background: transparent; padding: 8px 0; font-size: 12px; outline: none; color: #21322b; }
.search-field input::placeholder { color: #647065; }
.filters { display: flex; flex-wrap: wrap; gap: 5px; margin: 11px 0 8px; }
.filters button { border: 0; border-radius: 7px; padding: 4px 9px; background: transparent; color: var(--muted); font-size: 12px; }
.filters button:hover, .filters button[aria-pressed="true"] { background: var(--tint); color: var(--accent); }
.catalog-items {position:relative;flex:1;min-height:0;}
.template-list { position:absolute; inset:0; list-style:none; padding:2px 3px; margin:0 -3px; overflow-y:auto; }
.template-list li + li { border-top: 1px solid #edf0e8; }
.empty-state { padding: 15px 0; color: var(--muted); font-size: 13px; }

.floorplan { display: flex; flex-direction: column; padding: 17px; }
.floorplan h2 { margin-bottom: 3px; }
.plan-instructions { min-height: 1.55em; }
.plan-warning { background:#fdf5e2; color:#765421; padding:8px 10px; border-radius:7px; font-size:12px; margin-bottom:8px; }
.plan-warning a { text-decoration:underline; }
.plan-error {background:#fceee8;color:#933e2e;}
.layout-save {display:flex;align-items:center;gap:10px;margin:5px 0 9px;color:var(--muted);font-size:12px;}
.layout-save .pending {color:#80581d;}
.primary-actions {flex-wrap:nowrap;overflow-x:auto;padding-block:2px;}
.primary-actions button {white-space:nowrap;flex:none;}
.primary-actions .save-layout-button {background:#226248;color:white;border-color:#226248;}
.save-layout-button {border:1px solid #226248;background:#226248;color:white;border-radius:8px;padding:7px 13px;font-weight:650;}
.exit-edit-button {border:1px solid var(--line);background:var(--surface);color:var(--accent);border-radius:8px;padding:7px 13px;}
.save-layout-button:disabled {border-color:#c6d3c7;background:#e7eee5;color:#4a6654;}
.dimension-fields {display:inline-flex;align-items:center;flex-wrap:wrap;gap:6px;}
.dimension-fields input {width:5.5em;}
.controls button[aria-pressed="true"] { background:#d1e8d9; border-color:#5a9679; }
.wall-settings {font-size:12px;color:var(--muted);}
.wall-settings input {width:7.7em;padding:4px 6px;border:1px solid var(--line);border-radius:6px;background:white;}
.is-drawing-room {touch-action:none;}
.zoom-bar { display: flex; flex: none; align-items: center; gap: 4px; color: var(--muted); }
.zoom-bar button { display: grid; place-items: center; padding: 0; width: 29px; height: 29px; border: 1px solid var(--line); border-radius: 7px; background: var(--surface); }
.zoom-bar button:not(:disabled):hover { background: var(--tint); color: var(--accent); }
.zoom-bar output { width: 36px; text-align: center; font-size: 11px; font-variant-numeric: tabular-nums; }
.plan-stage {
  display: grid;
  place-items: center;
  flex: 1;
  min-height: 280px;
  margin-top: 13px;
  padding: 10px;
  position: relative;
  overflow: hidden;
  user-select: none;
  border: 1px solid #e6e9e0;
  border-radius: 10px;
  background: radial-gradient(circle, #d5d4cb .8px, transparent 1px) 0 0 / 18px 18px, #faf9f6;
}
.plan-frame { width: min(100%, 900px); aspect-ratio: 760 / 425; position: relative; }
.plan-legend {display:flex;gap:12px;flex-wrap:wrap;}
.plan-legend span {display:inline-flex;align-items:center;gap:5px;}
.plan-legend i {display:inline-block;width:13px;height:4px;border-radius:2px;}
.legend-window {background:#548ba6;}
.legend-entrance {background:#934c27;}
.legend-door {background:#397e66;}
.robot-status {color:var(--muted);font-size:12px;}
.plan-stage.is-placing, .plan-stage.is-placing :deep(.plan-room), .plan-stage.is-placing :deep(.plan-furniture) { cursor: crosshair; }
.plan-stage.is-placing .map-pin { pointer-events: none; }
.plan-stage.is-moving, .plan-stage.is-moving :deep(.plan-room), .plan-stage.is-moving :deep(.plan-furniture) { cursor: grabbing; }
.map-pin {
  position: absolute;
  transform: translate(-50%, -50%);
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 1px solid #71a28b;
  border-radius: 50%;
  background: #ffffff;
  color: var(--accent);
  box-shadow: 0 2px 5px #23352d26;
}
.map-pin.offline { border-color: #9e8a79; color: #725641; }
.map-pin:hover { box-shadow: 0 0 0 3px #93ae9960; }
.map-pin[aria-pressed="true"] { z-index: 1; background: var(--accent); color: white; box-shadow: 0 0 0 3px #adc5b0; }
.map-pin.offline[aria-pressed="true"] { background: #78604c; color: white; box-shadow: 0 0 0 3px #c9b9a8; }
.selection-tools { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; padding: 8px 0 0; font-size: 12px; }
.room-name { display: inline-flex; align-items: center; gap: 5px; color: var(--muted); }
.room-name input { width: 106px; min-width: 0; padding: 3px 6px; color: #21322b; border: 1px solid var(--line); border-radius: 6px; background: #f6f7f2; }
.selection-tools button { padding: 3px 7px; border: 1px solid var(--line); border-radius: 6px; background: var(--surface); }
.selection-tools button:hover, .selection-tools .selection-done { background: var(--tint); color: var(--accent); }
.plan-footer { display: flex; justify-content: space-between; gap: 8px; margin-top: 11px; color: var(--muted); font-size: 11px; }
.plan-footer .status-dot { margin-inline: 8px 4px; }

@media (max-width: 1040px) {
  .space-module { grid-template-columns: 160px minmax(0, 1fr); gap: 12px; }
  .catalog, .floorplan { padding: 13px; }
}

@media (max-width: 870px) {
  .space-module { grid-template-columns: 180px minmax(0, 1fr); }
  .plan-stage { min-height: 235px; }
}

@media (max-width: 600px) {
  .space-module { grid-template-columns: minmax(0, 1fr); }
  .catalog-items {flex:0 0 clamp(150px,34vh,300px);}
  .plan-stage { min-height: 190px; }
  .map-pin { width: 23px; height: 23px; font-size: 12px; }
}

.catalog .tile-icon{background:#f3f3ef;color:#464d46;border-radius:6px}
.catalog .search-field{background:#fafaf8;border-radius:6px}
.catalog .filters{display:grid;grid-template-columns:repeat(3,1fr);background:#f4f4f0;padding:3px;border-radius:6px}
.filters button[aria-pressed=true]{background:white;color:#282d28;box-shadow:0 1px 3px #3029101c;border-radius:4px}
.floorplan .primary-actions button{background:white;color:#343a33;border-radius:6px;font-size:13px;padding:8px 12px}
.floorplan .primary-actions .save-layout-button{background:var(--accent);color:white}
.floorplan .primary-actions button:not(:disabled):hover{background:var(--tint);color:var(--accent)}
.floorplan .plan-stage{border-radius:6px;margin:6px 0 12px}
.floorplan .plan-warning{background:#fcf6ec;border-left:2px solid #bc9159;border-radius:2px}
@media(min-width:1101px){.floorplan{min-height:calc(100dvh - 112px)}}

.space-module.viewing3d{grid-template-columns:minmax(0,1fr)}
.floorplan{min-width:0}
.plan-top{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:8px 18px;margin-bottom:12px}
.plan-top .panel-heading{flex:1;min-width:min(100%,290px);flex-wrap:wrap}
.plan-top .primary-actions{margin:0;flex-wrap:wrap;overflow:visible}
.plan-top .primary-actions button{padding:7px 10px}
.viewing3d .floorplan{min-height:max(510px,calc(100dvh - 112px))}
@media(max-width:740px){.viewing3d .floorplan{min-height:0}.plan-top .primary-actions{gap:5px}.plan-top .primary-actions button{font-size:12px;padding:7px}}
</style>
