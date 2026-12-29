<script setup>
import { ref, watch, computed, onMounted, onBeforeUnmount } from 'vue'
import * as THREE from 'three'
import RoomInsights from './RoomInsights.vue'
import {roomOverlay} from './roomOverlay.js'
import {walkMap,startWalk} from './walk.js'
import {notify} from '../../shared/notices.js'
import { interiorAssets } from './interiorAssets.js'
import { furnish } from './interiorFurniture.js'
import { buildInterior, wallScale } from './interiorRoom.js'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { SVGRenderer } from 'three/addons/renderers/SVGRenderer.js'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { home, selected, controls as deviceOptions } from '../../shared/home.js'
import { useRobotMotion } from './robotMotion.js'
import { robotType } from './floorPlan.js'
import {floorLevel,furnitureParts} from './furnitureModel.js'
import { layoutDoors, entranceOpening, layoutWindows, exteriorWalls, wallPieces } from './doors.js'
import { curtainAnchor, curtainType } from './curtains.js'

const props = defineProps({layout:{type:Object,required:true},editable:Boolean,previewOnly:Boolean,placing:Boolean,placingCurtain:Boolean,selection:Object,overlapIds:Set})
const emit = defineEmits(['window-click','device-click','move','pointer-move','pointer-up','pointer-cancel','place','drag-over','drop','clear-preview'])
const host = ref(null)
const webgl=ref(false)
const walking=ref(false),nearby=ref(null),currentRoom=ref('')
import LiveDevices from '../devices/LiveDevices.vue'
const panel=ref(false)
function interact(){
  if(panel.value){panel.value=false;return false}
  if(!nearby.value)return false
  selected.value=nearby.value.id
  panel.value=true
  return true
}
let stopWalk
function enterWalk(){
  const map=walkMap(props.layout,home.value.catalog),point=map.spawn(focus.value)
  if(!point)return notify('此区域没有可站立的空地，请调整家具或切换房间',true)
  controls.enabled=false
  layer=null
  overlayActive.value=false
  walking.value=true
  expanded.value=true
  draw()
  stopWalk=startWalk({camera,host:host.value,origin,map,point,leave:leaveWalk,interact,paused:()=>panel.value,frame(pos,room,paint=true){
    currentRoom.value=room?.name
    let best=70,device=null
    for(const item of props.layout.furniture){
      const target=deviceOptions.value.find(d=>d.id===item.id)
      if(!target)continue
      const robot=poses.value[item.id]
      if(robot?map.roomAt(robot.x,robot.y)!==room:item.roomId!==room?.id)continue
      const dx=(robot?.x??room.x+item.x)-pos.x,dz=(robot?.y??room.y+item.y)-pos.z
      const distance=Math.hypot(dx,dz)
      if(distance<best){best=distance;device=target}
    }
    nearby.value=device
    if(paint)render()
  }})
}
function leaveWalk(){
  if(!walking.value)return
  panel.value=false
  stopWalk?.()
  stopWalk=null
  walking.value=expanded.value=false
  controls.enabled=true
  nearby.value=null
  resetView()
  draw()
}
watch(()=>props.layout.version,()=>leaveWalk())
const focus=ref(''),night=ref(false),full=ref(false),decor=ref(true),expanded=ref(false)
let assets,cutaway,sky,sun
function render(){
  if(!renderer||!camera||!host.value?.clientWidth)return
  cutaway?.(camera,controls.target)
  for(const {group,side} of curtains){
    group.scale.y=wallScale(side,camera,controls.target,props.editable,full.value||walking.value,focus.value)
  }
  renderer.render(scene,camera)
}
function collapse(event){if(!walking.value&&event.key==='Escape')expanded.value=false}
const orbitOnly = ref(false)
const selectedName = computed(() => deviceOptions.value.find(d => d.id === selected.value)?.name)
let renderer, scene, camera, controls, model, observer
const poses=useRobotMotion(props)
const robotModels=new Map()
const fans=[]
let fanFrame
function animateFans(time){
  if(!fans.length)return
  if(host.value?.clientWidth){
    for(const {head,rotor,speed,swing} of fans){
      rotor.rotation.z=time*.002*speed
      if(swing)head.rotation.y=Math.sin(time*.0015)*.8
    }
    render()
  }
  fanFrame=requestAnimationFrame(animateFans)
}
watch(poses,positions=>{
  if(!renderer || !robotModels.size)return
  for(const [id,group] of robotModels){
    const pos=positions[id]
    if(pos){
      group.position.set(pos.x,floorLevel,pos.y)
      group.rotation.y=-THREE.MathUtils.degToRad(pos.angle)
      const brush=group.userData.brush
      if(brush)brush.rotation.y=performance.now()*.012
    }
  }
  render()
})
const targets = []
const editTargets = []
const windowTargets = []
const origin = new THREE.Vector3(-380,0,-212.5)
const floorColors = {sand:0xeacfb0, sage:0xc7dcd5, lilac:0xd3d9e8, new:0xe2ddd5}

const overlayActive=ref(false)
let layer,removeOverlay
function updateOverlay(next){
  overlayActive.value=!!next?.rows.length
  layer=next
  removeOverlay?.()
  removeOverlay=null
  if(layer?.rows.length&&model&&!walking.value&&!props.editable){
    removeOverlay=roomOverlay(model,props.layout.rooms,layer,render)
  }
  render()
}
function changeLayer(next){
  if(next.rows.length)focus.value=''
  updateOverlay(next)
}
function clearModel() {
  removeOverlay?.()
  removeOverlay=null
  if (!model) return
  model.traverse(object => {
    if(!object.userData.sharedGeometry)object.geometry?.dispose()
    object.material?.dispose()
  })
  scene.remove(model)
  robotModels.clear()
  cancelAnimationFrame(fanFrame)
  fans.length=0
  targets.length = 0
  editTargets.length = 0
  windowTargets.length = 0
}

function markEditable(mesh,kind,id){
  if(id===undefined||id===null)return mesh
  mesh.userData.edit={kind,id}
  editTargets.push(mesh)
  if(props.overlapIds?.has(id))mesh.material.color.lerp(new THREE.Color(0xe4a451),.55)
  if(props.selection?.kind===kind&&props.selection.id===id)mesh.material.emissive.setHex(0x285742)
  return mesh
}

function shape(parent, geometry, color, x, y, z, deviceId) {
  const mesh = new THREE.Mesh(geometry, new THREE.MeshLambertMaterial({color}))
  mesh.receiveShadow=true
  mesh.castShadow=y>2
  mesh.position.set(x, y, z)
  parent.add(mesh)
  if (deviceId) {
    mesh.userData.id = deviceId
    targets.push(mesh)
  }
  return mesh
}

function addFurniture(room, item, template, device, window) {
  const position=window?curtainAnchor(window,assets&&!props.editable?6:4):{x:room.x+item.x,y:room.y+item.y,angle:item.angle||0}
  const group = new THREE.Group()
  group.position.set(position.x,floorLevel,position.y)
  group.rotation.y = -THREE.MathUtils.degToRad(position.angle)
  model.add(group)
  if(item.type===robotType && !props.editable)robotModels.set(item.id,group)
  const interactiveId=device?.id || (item.type===robotType?item.id:undefined)
  const visual=item.type===robotType?{active:!props.previewOnly && !props.editable && home.value.robots?.[item.id]?.status==='清扫中'}:device
  if(assets){
    const register=mesh=>{
      if(interactiveId){mesh.userData.id=interactiveId;targets.push(mesh)}
      markEditable(mesh,'furniture',item.id)
    }
    if(furnish(group,item,template,visual,window,assets,register,decor.value&&!props.editable,room)){
      if(group.userData.fan)fans.push(group.userData.fan)
      if(template.icon==='curtain'&&window)curtains.push({group,side:window.side})
      return
    }
  }
  for(const part of furnitureParts(template,visual,window?.span)){
    const geometry=part.rounded && renderer.isWebGLRenderer?new RoundedBoxGeometry(...part.size,1,1.8)
      :part.kind==='box'?new THREE.BoxGeometry(...part.size)
      :part.kind==='cylinder'?new THREE.CylinderGeometry(...part.geometry)
        :part.kind==='sphere'?new THREE.SphereGeometry(...part.geometry):new THREE.CircleGeometry(...part.geometry)
    const solid=part.kind!=='glow'
    const mesh=shape(group,geometry,part.color,part.x,part.y,part.z,solid?interactiveId:undefined)
    if(solid)markEditable(mesh,'furniture',item.id)
    else {
      mesh.rotation.x=-Math.PI/2
      mesh.material.transparent=true
      mesh.material.opacity=.38
    }
  }
}

const curtains=[]
function draw() {
  if (!renderer || !home.value) return
  clearModel()
  curtains.length=0
  model = new THREE.Group()
  model.position.copy(origin)
  scene.add(model)
  const {catalog,devices} = home.value
  const {layout} = props
  const rooms = new Map(layout.rooms.map(room => [room.id,room]))
  const openings = layoutDoors(layout)
  const entrance=entranceOpening(layout.entrance,layout.rooms)
  if (entrance) openings.push(entrance)
  const windows=layoutWindows(layout,entrance).map(win=>({
    ...win,open:!props.previewOnly && home.value?.env?.openWindows?.includes(win.id)
  }))
  const windowsById=new Map(windows.map(window=>[window.id,window]))
  const roomId=walking.value||props.editable||!rooms.has(focus.value)?'':focus.value
  scene.background.setHex(night.value?0x18283c:0xe9e6df)
  sky.intensity=night.value ? .62 : 2.1
  sun.intensity=night.value ? .48 : 2.05
  sun.color.setHex(night.value?0x93bdff:0xfff1de)
  if(assets){
    cutaway=buildInterior({layout,devices,model,assets,openings,windows,markEditable,windowTargets,
      decor:decor.value,night:night.value,focus:roomId,full:full.value||walking.value,editing:props.editable})
  }else{
    drawBasic(layout,openings,windows)
  }
  if(walking.value){
    for(const r of layout.rooms){
      const roof=shape(model,new THREE.BoxGeometry(r.width,2,r.height),0xf9f4ec,r.x+r.width/2,133,r.y+r.height/2)
      roof.castShadow=false
    }
  }
  let lightCount=0
  for (const item of layout.furniture) {
    if(roomId&&item.roomId!==roomId)continue
    const device=devices.find(d=>d.id===item.id)
    if(assets&&device?.online&&device.state.power&&catalog[item.type].icon==='light'&&lightCount<6){
      const room=rooms.get(item.roomId)
      const light=new THREE.PointLight(device.state.colorTemp>4500?0xc6e5ff:0xffc580,
        (night.value?22000:15000)*(.45+(device.state.brightness||0)/100),190)
      light.position.set(room.x+item.x,78,room.y+item.y)
      model.add(light)
      lightCount++
    }
    const position=poses.value[item.id]
    if(position)addFurniture({x:0,y:0},{...item,x:position.x,y:position.y},catalog[item.type])
    else addFurniture(rooms.get(item.roomId),item,catalog[item.type],device,
      item.type===curtainType?windowsById.get(item.windowId):null)
  }
  updateOverlay(layer)
  if(fans.length)fanFrame=requestAnimationFrame(animateFans)
  render()
}

// Keep the lightweight SVG editor for browsers without WebGL.
function drawBasic(layout,openings,windows){
  function box(x,z,w,d,h,color) {
    return shape(model,new THREE.BoxGeometry(w,h,d),color,x,h/2,z)
  }
  const walls = (layout.walls || []).map((wall,index)=>({...wall,wallIndex:index}))
  for (const r of layout.rooms) {
    markEditable(box(r.x+r.width/2,r.y+r.height/2,r.width,r.height,2,floorColors[r.tone] || floorColors.new),'room',r.id)
    walls.push({x1:r.x,y1:r.y,x2:r.x+r.width,y2:r.y},{x1:r.x,y1:r.y,x2:r.x,y2:r.y+r.height})
  }
  walls.push(...exteriorWalls(layout.rooms).filter(edge=>edge.side==='south'||edge.side==='east')
    .map(edge=>({...edge,low:true})))
  for (const w of wallPieces(walls,[...openings,...windows])) {
    const dx=w.x2-w.x1, dz=w.y2-w.y1
    const wall=box((w.x1+w.x2)/2,(w.y1+w.y2)/2,Math.hypot(dx,dz),w.thickness??4,w.low?10:25,0x9aafba)
    const trim=box((w.x1+w.x2)/2,(w.y1+w.y2)/2,Math.hypot(dx,dz),(w.thickness??4)+.6,1.4,0xfdf6e8)
    trim.position.y=w.low?10:25
    trim.rotation.y=wall.rotation.y=-Math.atan2(dz,dx)
    if(w.wallIndex!==undefined)markEditable(wall,'wall',w.wallIndex)
  }
  for (const window of windows) {
    const rotation=-Math.atan2(window.y2-window.y1,window.x2-window.x1)
    box(window.x,window.y,window.span,4,6,0x9aafba).rotation.y=rotation
    const glass=box(window.x,window.y,window.span,2,16,0x79b9d5)
    glass.position.y=14
    glass.rotation.y=rotation
    glass.material.transparent=true
    glass.material.opacity=window.open ? .15 :.62
    markEditable(glass,'window',window.id)
    glass.userData.window=window
    windowTargets.push(glass)
  }
  for (const door of openings) {
    const dx=door.x2-door.x1, dz=door.y2-door.y1
    const threshold=box(door.x,door.y,Math.hypot(dx,dz),8,2,door.entrance?0xc07a48:0x78a990)
    threshold.position.y=1.25
    threshold.rotation.y=-Math.atan2(dz,dx)
    markEditable(threshold,door.entrance?'entrance':'door',door.entrance?'entrance':door.id)
  }
}

function screenRay(event,bounds,view=camera,xOffset=0,yOffset=0){
  const ray=new THREE.Raycaster()
  ray.setFromCamera(new THREE.Vector2(2*(event.clientX+xOffset-bounds.left)/bounds.width-1,
    1-2*(event.clientY+yOffset-bounds.top)/bounds.height),view)
  return ray
}

function projectPoint(ray,height){
  const point=ray.ray.intersectPlane(new THREE.Plane(new THREE.Vector3(0,1,0),-height),new THREE.Vector3())
  return point?{x:point.x-origin.x,y:point.z-origin.z}:null
}

function toCanvasPoint(event){
  if(!renderer)return null
  const ray=screenRay(event,renderer.domElement.getBoundingClientRect())
  if(props.placingCurtain){
    const hit=ray.intersectObjects(windowTargets)[0]
    if(hit){
      const {x,y}=hit.object.userData.window
      return {x,y}
    }
  }
  return projectPoint(ray,floorLevel)
}

function captureCoordinates(height=floorLevel){
  const bounds=renderer.domElement.getBoundingClientRect(), view=camera.clone()
  const scrollX=window.scrollX,scrollY=window.scrollY
  return event=>projectPoint(screenRay(event,bounds,view,window.scrollX-scrollX,window.scrollY-scrollY),height)
}

defineExpose({toCanvasPoint,captureCoordinates,collapseView(){ expanded.value=false }})

function startEdit(event){
  if(!props.editable||orbitOnly.value||event.button!==0||!renderer)return
  if(props.placing){event.stopPropagation();return}
  const hit=screenRay(event,renderer.domElement.getBoundingClientRect()).intersectObjects(editTargets)[0]
  if(!hit)return
  // OrbitControls also captures the pointer, so object drags must stay on the editor.
  event.stopPropagation()
  const {kind,id}=hit.object.userData.edit
  emit('move',kind,id,event,captureCoordinates(hit.point.y))
}

function place(event){
  if(!props.editable||orbitOnly.value||!props.placing)return
  const point=toCanvasPoint(event)
  if(point)emit('place',point)
}

let press
function startPress(event) {
  press = event.isPrimary && event.button === 0 ? event : null
  startEdit(event)
}
function trackPress(event) {
  if (press && Math.hypot(event.clientX-press.clientX,event.clientY-press.clientY)>5) press=null
}
function pick(event) {
  trackPress(event)
  if (!press || props.previewOnly || walking.value || props.editable || !renderer) return
  press=null
  const ray=screenRay(event,renderer.domElement.getBoundingClientRect())
  const hit=ray.intersectObjects([...targets,...windowTargets])[0]
  if (!hit) return
  const {window:win,id}=hit.object.userData
  if (win) emit('window-click',win.id)
  else emit('device-click',id)
}


function updateControls(){
  if(!controls)return
  controls.mouseButtons.RIGHT=props.editable?THREE.MOUSE.ROTATE:THREE.MOUSE.PAN
}

function toggleOrbit(){
  orbitOnly.value=!orbitOnly.value
  if(orbitOnly.value)emit('clear-preview')
}

let autoFrame = true
function resetView() {
  autoFrame = true
  const rooms = props.layout.rooms.filter(r=>!focus.value||props.editable||r.id===focus.value)
  const center = new THREE.Vector3(0,0,0)
  let span = 550
  if (rooms.length) {
    const left=Math.min(...rooms.map(r=>r.x)), top=Math.min(...rooms.map(r=>r.y))
    const right=Math.max(...rooms.map(r=>r.x+r.width)), bottom=Math.max(...rooms.map(r=>r.y+r.height))
    center.set((left+right)/2-380,0,(top+bottom)/2-212.5)
    span=Math.max(180,(right-left)/Math.min(camera.aspect,1.6),bottom-top)
  }
  if(assets){
    center.y=props.editable?0:focus.value?51:0
    sun.position.copy(center).add(new THREE.Vector3(180,530,215))
    sun.target.position.copy(center)
    const extent=Math.max(300,span*1.1)
    Object.assign(sun.shadow.camera,{left:-extent,right:extent,bottom:-extent,top:extent,far:extent+900})
    sun.shadow.camera.updateProjectionMatrix()
  }
  controls.target.copy(center)
  controls.maxDistance=Math.max(2100,span*5)
  camera.far=Math.max(5000,span*8)
  camera.updateProjectionMatrix()
  const direction=!assets||props.editable?[.8,1.25,1.05]:focus.value?[.52,1,1.34]:[.59,1.35,1.12]
  const padding = props.editable ? 1.2 : assets && !focus.value ? 1.14 : 1
  camera.position.copy(center).addScaledVector(new THREE.Vector3(...direction),span * padding)
  controls.update()
}

onMounted(() => {
  try { renderer=new THREE.WebGLRenderer({antialias:true,logarithmicDepthBuffer:true}) }
  catch { renderer=new SVGRenderer() }
  scene=new THREE.Scene()
  scene.background=new THREE.Color(0xe6eef4)
  camera=new THREE.PerspectiveCamera(42,1,1,5000)
  sky=new THREE.HemisphereLight(0xfffaf3,0xd4c8bd,2)
  scene.add(sky)
  sun=new THREE.DirectionalLight(0xffffff,1.6)
  sun.position.set(-150,400,200)
  if(renderer.isWebGLRenderer){
    webgl.value=true
    assets=interiorAssets(draw)
    renderer.setPixelRatio(Math.min(window.devicePixelRatio,1.5))
    renderer.shadowMap.enabled=true
    renderer.shadowMap.type=THREE.PCFShadowMap
    sun.castShadow=true
    Object.assign(sun.shadow.camera,{left:-500,right:500,top:460,bottom:-460,far:1200})
    sun.shadow.camera.updateProjectionMatrix()
    sun.shadow.mapSize.set(1024,1024)
    sun.shadow.normalBias=.65
  }
  scene.add(sun,sun.target)
  window.addEventListener('keydown',collapse)
  host.value.appendChild(renderer.domElement)
  controls=new OrbitControls(camera,renderer.domElement)
  updateControls()
  controls.maxPolarAngle=Math.PI*.47
  controls.minDistance=60
  controls.maxDistance=2100
  controls.addEventListener('start',()=>{autoFrame=false})
  controls.addEventListener('change',render)
  function size() {
    const {clientWidth:w,clientHeight:h}=host.value
    if (!w || !h) return
    renderer.setSize(w,h)
    const reframe = !walking.value && autoFrame && camera.aspect !== w/h
    camera.aspect=w/h
    camera.updateProjectionMatrix()
    if(reframe) resetView()
    render()
  }
  size()
  resetView()
  observer=new ResizeObserver(size)
  observer.observe(host.value)
  draw()
})
watch(()=>props.editable,editable=>{
  if(editable){overlayActive.value=false;layer=null;focus.value='';expanded.value=false}
  else orbitOnly.value=false
  resetView()
  updateControls()
})
watch([night,full,decor],draw)
watch(focus,()=>{resetView();draw()})
watch(()=>props.layout.rooms.map(r=>r.id).join(','),()=>{
  if(!props.layout.rooms.some(r=>r.id===focus.value))focus.value=''
})
watch(()=>props.placing,placing=>{if(placing)orbitOnly.value=false})
watch(() => JSON.stringify([props.layout,home.value?.env?.openWindows,props.editable,props.previewOnly,props.selection,[...(props.overlapIds||[])].filter(id=>typeof id==='string'),home.value?.catalog,home.value?.devices.map(d=>[d.id,d.statusVersion,d.online]),
  Object.entries(home.value?.robots||{}).map(([id,job])=>[id,job.routeStale,job.status])]),draw)
onBeforeUnmount(() => { stopWalk?.();window.removeEventListener('keydown',collapse);observer?.disconnect();clearModel();assets?.dispose();scene?.children.forEach(light=>light.shadow?.dispose());controls?.dispose();renderer?.dispose?.() })
</script>

<template>
  <div class="studio" :class="{expanded}">
  <div v-if="walking" class="studio-tools">
    <strong>{{currentRoom}}</strong><span>WASD 移动 · 拖动视角，点击锁定鼠标 · Esc 退出</span>
    <button @click="leaveWalk()">退出第一人称</button>
  </div>
  <RoomInsights v-else-if="!editable&&webgl" :layout="layout" @layer="changeLayer">
    <template #views>
    <span v-if="expanded">单击设备或窗户切换开关 · 双击设备打开控制面板</span>
    <button @click="enterWalk">第一人称</button>
    <select aria-label="三维房间特写" :disabled="overlayActive" v-model="focus">
      <option value="">全屋视角</option>
      <option v-for="room in layout.rooms" :key="room.id" :value="room.id">{{room.name}}特写</option>
    </select>
    <button title="切换白天与夜晚光照" :aria-pressed="night" @click="night=!night">{{night?'夜晚':'白天'}}</button>
    <button title="切换完整墙高与自动剖面" :aria-pressed="full" @click="full=!full">{{full?'全高墙':'剖面墙'}}</button>
    <button :aria-pressed="decor" @click="decor=!decor">软装</button>
    </template>
    <template #expand><button @click="expanded=!expanded">{{expanded?'退出大图':'放大展示'}}</button></template>
  </RoomInsights>
  <div ref="host" class="volume" :class="{editable,placing:placing&&!orbitOnly,orbitOnly}" :aria-label="editable?'可编辑的三维户型':'交互式三维户型'"
    @pointerdown.capture="startPress" @pointermove.capture="trackPress" @pointercancel.capture="press=null" @pointermove="!orbitOnly&&$emit('pointer-move',$event)"
    @pointerup="$emit('pointer-up',$event)" @pointercancel="$emit('pointer-cancel',$event)"
    @lostpointercapture="$emit('pointer-cancel',$event)"
    @dragover="!orbitOnly&&$emit('drag-over',$event)" @drop="!orbitOnly&&$emit('drop',$event)" @click="editable?place($event):pick($event)"></div>
  <aside v-if="panel" class="walk-panel" @keydown.stop.esc="panel=false">
    <button class="resume" @click="panel=false">继续漫游 · Esc</button>
    <LiveDevices inline/>
  </aside>
  <div v-if="walking" class="walk-info" role="status">{{panel?'设备控制中':nearby?'按 E 控制 · '+nearby.name:'靠近设备后按 E 打开控制面板'}}</div>
  <div v-else class="view-tools">
    <span v-if="orbitOnly" role="status">拖动任意位置旋转视角</span>
    <span v-else>当前设备 · {{selectedName || '无'}}</span>
    <div class="view-actions">
      <button v-if="editable" type="button" :aria-pressed="orbitOnly" @click="toggleOrbit">{{orbitOnly?'继续编辑':'旋转视角'}}</button>
      <button type="button" @click="resetView">复位视角</button>
    </div>
  </div>
  </div>
</template>
<style scoped>
.walk-panel{position:absolute;right:20px;top:64px;bottom:55px;width:min(380px,90vw);overflow:auto;background:white;border-radius:16px;box-shadow:0 12px 42px #11273540;z-index:2}
.resume{position:sticky;top:0;width:100%;padding:12px;background:var(--accent);color:white;z-index:1}
.walk-info{padding:10px;text-align:center;color:var(--accent);font-weight:600}
.studio{min-width:0;display:flex;flex-direction:column;flex:1 0 auto}
.studio.expanded{position:fixed;inset:0;z-index:25;background:#fff;padding:14px;overflow:auto}
.expanded .volume{min-height:220px}
.studio-tools{display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin-bottom:9px}
.studio-tools :is(select,button){padding:6px 10px;background:white;border:1px solid var(--line);border-radius:8px;font-size:13px;color:var(--accent)}
.studio-tools button[aria-pressed=true]{background:var(--tint)}
.studio-tools button:last-child{margin-left:auto;background:var(--accent);color:white}
.volume{position:relative;flex:1 0 0px;min-height:clamp(320px,44dvh,510px);overflow:hidden;border-radius:9px;background:#f2f4eb}
.volume :deep(svg),.volume :deep(canvas){position:absolute;inset:0;display:block;width:100%;height:100%;touch-action:none}
.volume.editable{cursor:grab;}
.volume.placing{cursor:crosshair;}
.volume.orbitOnly:active{cursor:grabbing;}
.view-tools{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:8px;color:var(--muted);font-size:12px}
.view-actions{display:flex;gap:6px;flex-wrap:wrap;}
.view-tools button{padding:4px 8px;border:1px solid var(--line);border-radius:6px;background:white}
.view-tools button[aria-pressed=true]{background:var(--tint);border-color:var(--accent);color:var(--accent);}
@media(max-width:740px){.studio:not(.expanded) .volume{min-height:clamp(300px,46dvh,440px)}}
</style>

