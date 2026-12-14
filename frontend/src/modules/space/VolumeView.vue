<script setup>
import { ref, watch, computed, onMounted, onBeforeUnmount } from 'vue'
import * as THREE from 'three'
import { SVGRenderer } from 'three/addons/renderers/SVGRenderer.js'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { home, selected, controls as deviceOptions } from '../../shared/home.js'
import { useRobotMotion } from './robotMotion.js'
import { robotType } from './floorPlan.js'
import {floorLevel,furnitureParts} from './furnitureModel.js'
import { doorOpening, entranceOpening, layoutWindows, exteriorWalls, wallPieces } from './doors.js'
import { curtainAnchor, curtainType } from './curtains.js'

const props = defineProps({layout:{type:Object,required:true},editable:Boolean,placing:Boolean,placingCurtain:Boolean,selection:Object,overlapIds:Set})
const emit = defineEmits(['open-device','select-robot','move','pointer-move','pointer-up','pointer-cancel','place','drag-over','drop','clear-preview'])
const host = ref(null)
const orbitOnly = ref(false)
const selectedName = computed(() => deviceOptions.value.find(d => d.id === selected.value)?.name)
let renderer, scene, camera, controls, model, observer
const poses=useRobotMotion(props)
const robotModels=new Map()
watch(poses,positions=>{
  if(!renderer || !robotModels.size)return
  for(const [id,group] of robotModels){
    const pos=positions[id]
    if(pos)group.position.set(pos.x,floorLevel,pos.y)
  }
  renderer.render(scene,camera)
})
const targets = []
const editTargets = []
const windowTargets = []
const origin = new THREE.Vector3(-380,0,-212.5)
const floorColors = {sand:0xe7d6ba, sage:0xcdd9c5, lilac:0xd9d1de, new:0xcddcd3}

function clearModel() {
  if (!model) return
  model.traverse(object => {
    object.geometry?.dispose()
    object.material?.dispose()
  })
  scene.remove(model)
  robotModels.clear()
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
  mesh.position.set(x, y, z)
  parent.add(mesh)
  if (deviceId) {
    mesh.userData.id = deviceId
    targets.push(mesh)
  }
  return mesh
}

function addFurniture(room, item, template, device, window) {
  const position=window?curtainAnchor(window,4):{x:room.x+item.x,y:room.y+item.y,angle:item.angle||0}
  const group = new THREE.Group()
  group.position.set(position.x,floorLevel,position.y)
  group.rotation.y = -THREE.MathUtils.degToRad(position.angle)
  model.add(group)
  if(item.type===robotType && !props.editable)robotModels.set(item.id,group)
  const interactiveId=device?.id || (item.type===robotType?item.id:undefined)
  for(const part of furnitureParts(template,device,window?.span)){
    const geometry=part.kind==='box'?new THREE.BoxGeometry(...part.size)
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

function draw() {
  if (!renderer || !home.value) return
  clearModel()
  model = new THREE.Group()
  model.position.copy(origin)
  scene.add(model)
  const {catalog,devices} = home.value
  const {layout} = props
  const rooms = new Map(layout.rooms.map(room => [room.id,room]))
  const openings = (layout.doors || []).map(door => doorOpening(door,layout.rooms)).filter(Boolean)
  const entrance=entranceOpening(layout.entrance,layout.rooms)
  if (entrance) openings.push(entrance)
  const windows=layoutWindows(layout,entrance)
  const windowsById=new Map(windows.map(window=>[window.id,window]))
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
    const wall=box((w.x1+w.x2)/2,(w.y1+w.y2)/2,Math.hypot(dx,dz),w.thickness??4,w.low?10:25,0x779184)
    wall.rotation.y=-Math.atan2(dz,dx)
    if(w.wallIndex!==undefined)markEditable(wall,'wall',w.wallIndex)
  }
  for (const window of windows) {
    const rotation=-Math.atan2(window.y2-window.y1,window.x2-window.x1)
    box(window.x,window.y,window.span,4,6,0x779184).rotation.y=rotation
    const glass=box(window.x,window.y,window.span,2,16,0x79b9d5)
    glass.position.y=14
    glass.rotation.y=rotation
    glass.material.transparent=true
    glass.material.opacity=.62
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
  for (const item of layout.furniture) {
    const position=poses.value[item.id]
    if(position)addFurniture({x:0,y:0},{...item,x:position.x,y:position.y},catalog[item.type])
    else addFurniture(rooms.get(item.roomId),item,catalog[item.type],devices.find(d=>d.id===item.id),
      item.type===curtainType?windowsById.get(item.windowId):null)
  }
  renderer.render(scene,camera)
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

defineExpose({toCanvasPoint,captureCoordinates})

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

function pick(event, robotOnly=false) {
  if(props.editable||!renderer)return
  const ray=screenRay(event,renderer.domElement.getBoundingClientRect())
  const hit=ray.intersectObjects(targets)[0]
  if (hit){
    const id=hit.object.userData.id
    if(props.layout.furniture.some(item=>item.id===id&&item.type===robotType))emit('select-robot',id)
    else if(!robotOnly)emit('open-device',id)
  }
}

function updateControls(){
  if(!controls)return
  controls.mouseButtons.RIGHT=props.editable?THREE.MOUSE.ROTATE:THREE.MOUSE.PAN
}

function toggleOrbit(){
  orbitOnly.value=!orbitOnly.value
  if(orbitOnly.value)emit('clear-preview')
}

function resetView() {
  const rooms = props.layout.rooms
  const center = new THREE.Vector3(0,0,0)
  let span = 550
  if (rooms.length) {
    const left=Math.min(...rooms.map(r=>r.x)), top=Math.min(...rooms.map(r=>r.y))
    const right=Math.max(...rooms.map(r=>r.x+r.width)), bottom=Math.max(...rooms.map(r=>r.y+r.height))
    center.set((left+right)/2-380,0,(top+bottom)/2-212.5)
    span=Math.max(180,(right-left)/Math.min(camera.aspect,1.6),bottom-top)
  }
  controls.target.copy(center)
  controls.maxDistance=Math.max(2100,span*5)
  camera.far=Math.max(5000,span*8)
  camera.updateProjectionMatrix()
  camera.position.copy(center).addScaledVector(new THREE.Vector3(.8,1.25,1.05),span)
  controls.update()
}

onMounted(() => {
  try { renderer=new THREE.WebGLRenderer({antialias:true}) }
  catch { renderer=new SVGRenderer() }
  scene=new THREE.Scene()
  scene.background=new THREE.Color(0xf2f4eb)
  camera=new THREE.PerspectiveCamera(42,1,1,5000)
  scene.add(new THREE.HemisphereLight(0xffffff,0x898477,1.8))
  const sun=new THREE.DirectionalLight(0xffffff,1.6)
  sun.position.set(-150,400,200)
  scene.add(sun)
  host.value.appendChild(renderer.domElement)
  controls=new OrbitControls(camera,renderer.domElement)
  updateControls()
  controls.maxPolarAngle=Math.PI*.47
  controls.minDistance=60
  controls.maxDistance=2100
  controls.addEventListener('change',()=>renderer.render(scene,camera))
  function size() {
    const {clientWidth:w,clientHeight:h}=host.value
    if (!w || !h) return
    renderer.setSize(w,h)
    camera.aspect=w/h
    camera.updateProjectionMatrix()
    renderer.render(scene,camera)
  }
  size()
  resetView()
  observer=new ResizeObserver(size)
  observer.observe(host.value)
  draw()
})
watch(()=>props.editable,editable=>{
  if(!editable)orbitOnly.value=false
  updateControls()
})
watch(()=>props.placing,placing=>{if(placing)orbitOnly.value=false})
watch(() => JSON.stringify([props.layout,props.editable,props.selection,[...(props.overlapIds||[])].filter(id=>typeof id==='string'),home.value?.catalog,home.value?.devices.map(d=>[d.id,d.statusVersion,d.online]),
  Object.entries(home.value?.robots||{}).map(([id,job])=>[id,job.routeStale,job.status])]),draw)
onBeforeUnmount(() => { observer?.disconnect();clearModel();controls?.dispose();renderer?.dispose?.() })
</script>

<template>
  <div ref="host" class="volume" :class="{editable,placing:placing&&!orbitOnly,orbitOnly}" :aria-label="editable?'可编辑的三维户型':'交互式三维户型'"
    @pointerdown.capture="startEdit" @pointermove="!orbitOnly&&$emit('pointer-move',$event)"
    @pointerup="$emit('pointer-up',$event)" @pointercancel="$emit('pointer-cancel',$event)"
    @lostpointercapture="$emit('pointer-cancel',$event)"
    @dragover="!orbitOnly&&$emit('drag-over',$event)" @drop="!orbitOnly&&$emit('drop',$event)" @click="editable?place($event):pick($event,true)" @dblclick="pick"></div>
  <div class="view-tools">
    <span v-if="orbitOnly" role="status">拖动任意位置旋转视角</span>
    <span v-else>当前设备 · {{selectedName || '无'}}</span>
    <div class="view-actions">
      <button v-if="editable" type="button" :aria-pressed="orbitOnly" @click="toggleOrbit">{{orbitOnly?'继续编辑':'旋转视角'}}</button>
      <button type="button" @click="resetView">复位视角</button>
    </div>
  </div>
</template>
<style scoped>
.volume{height:clamp(300px,38vw,460px);overflow:hidden;border-radius:9px;background:#f2f4eb}
.volume :deep(svg),.volume :deep(canvas){display:block;width:100%;height:100%;touch-action:none}
.volume.editable{cursor:grab;}
.volume.placing{cursor:crosshair;}
.volume.orbitOnly:active{cursor:grabbing;}
.view-tools{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:8px;color:var(--muted);font-size:12px}
.view-actions{display:flex;gap:6px;flex-wrap:wrap;}
.view-tools button{padding:4px 8px;border:1px solid var(--line);border-radius:6px;background:white}
.view-tools button[aria-pressed=true]{background:var(--tint);border-color:var(--accent);color:var(--accent);}
</style>

