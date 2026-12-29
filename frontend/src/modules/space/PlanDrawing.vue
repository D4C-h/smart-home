<script setup>
import { computed, ref } from 'vue'
import { useRobotMotion } from './robotMotion.js'
import { icons } from '../../shared/icons.js'
import { furnitureCatalog, metersLabel, robotType } from './floorPlan.js'
import { wallPieces } from './doors.js'
import { curtainAnchor, curtainType } from './curtains.js'

import {home,selected,deviceStatus} from '../../shared/home.js'
const devices=computed(()=>props.previewOnly?{}:Object.fromEntries(home.value.devices.map(d=>[d.id,d])))
const props = defineProps({
  walls: Array,
  editable: Boolean,
  previewOnly: Boolean,
  activeRobotId: String,
  viewedRoom: String,
  overlapIds: Set,
  previewOverlap: Boolean,
  viewport: {type:Object,required:true},
  openings: {type:Array,default:()=>[]},
  entrance: Object,
  windows: {type:Array,default:()=>[]},
  doorPreview: Object,
  wallPreview: Object,
  rooms: { type: Array, required: true },
  furniture: { type: Array, required: true },
  selection: { type: Object, default: null },
  draft: { type: Object, default: null },
})
const emit=defineEmits(['window-click','device-click','open-room','select', 'move', 'open-device','select-robot'])

const drawing = ref(null)
const openingMarks = computed(() => props.entrance ? [...props.openings,{...props.entrance,id:'entrance'}] : props.openings)
const visibleWalls = computed(() => (props.walls || []).map(wall => wallPieces([wall],[...openingMarks.value,...props.windows])))
const openingPreview=computed(()=>props.draft?.preview || props.doorPreview)
const measuredRoom = computed(() => ['room','resize'].includes(props.draft?.kind)
  ? props.draft.candidate : props.selection?.kind==='room' ? roomsById.value.get(props.selection.id) : null)
const measuredWall = computed(() => props.wallPreview?.x2!==undefined
  ? props.wallPreview : props.draft?.kind==='wall' ? props.draft.candidate
    : props.selection?.kind==='wall' ? props.walls[props.selection.id] : null)
const roomsById = computed(() => new Map(props.rooms.map(room => [room.id, room])))
const poses=useRobotMotion(props)
const movingRobots=computed(()=>props.furniture.filter(item=>item.type===robotType && poses.value[item.id])
  .map(({id})=>({id,state:home.value.robots[id],pos:poses.value[id]})))
// Rebuild the historical polyline only when a waypoint changes.
const trailCache=new WeakMap()
function trailPoints(state,index){
  const cached=trailCache.get(state)
  if(cached?.index===index)return cached.points
  const points=(state.cleanedTrail ?? state.route.slice(0,index+1)).map(p=>p.x+','+p.y).join(' ')
  trailCache.set(state,{index,points})
  return points
}
function activateWindow(id){
  if(props.editable) emit('select','window',id)
  else if(!props.previewOnly) emit('window-click',id)
}
const isOpen=id=>!props.previewOnly && home.value?.env?.openWindows?.includes(id)
const windowsById = computed(() => {
  const windows = new Map(props.windows.map(window=>[window.id,window]))
  if (props.draft?.kind==='window'&&props.draft.valid)
    windows.set(props.draft.candidate.id,props.draft.preview)
  return windows
})
const items = computed(() => props.furniture.filter(item=>!movingRobots.value.some(robot=>robot.id===item.id))
  .map(item => {
    const room = roomsById.value.get(item.roomId)
    const window = item.type===curtainType?windowsById.value.get(item.windowId):null
    const position = window ? {...curtainAnchor(window,12),angle:0} : {x:room.x+item.x,y:room.y+item.y,angle:item.angle}
    const template = furnitureCatalog[item.type]
    return {...item,left:position.x,top:position.y,angle:position.angle,window,
      template:window?{...template,width:24,height:22}:template}
  }).sort((a,b)=>Number(!!a.window)-Number(!!b.window)))
const furnitureDraft = computed(() => {
  if (props.draft?.kind !== 'furniture') return null
  const { candidate, template, point } = props.draft
  const room = roomsById.value.get(candidate?.roomId)
  const window = windowsById.value.get(candidate?.windowId)
  if (window) {
    const {x,y}=curtainAnchor(window,12)
    return {left:x,top:y,template:{width:24,height:22}}
  }
  return {
    left: room ? room.x + candidate.x : point.x,
    top: room ? room.y + candidate.y : point.y,
    template,
  }
})

function captureCoordinates() {
  const inverse=drawing.value.getScreenCTM().inverse()
  const scrollX=window.scrollX, scrollY=window.scrollY
  return event => new DOMPoint(event.clientX+window.scrollX-scrollX,event.clientY+window.scrollY-scrollY).matrixTransform(inverse)
}
function toCanvasPoint(event) {
  return captureCoordinates()(event)
}

defineExpose({toCanvasPoint,captureCoordinates})
</script>

<template>
  <svg ref="drawing" :viewBox="[viewport.x,viewport.y,viewport.width,viewport.height].join(' ')"
    class="plan-drawing" :class="{editable}" role="group" :aria-label="editable?'可编辑户型平面图':'户型平面图'">
    <defs>
      <pattern id="plan-wood" width="18" height="18" patternUnits="userSpaceOnUse">
        <path d="M0 0v18" stroke="#a39577" stroke-opacity=".24" />
      </pattern>
    </defs>

    <g v-for="room in rooms" :key="room.id" class="plan-room" role="button" tabindex="0"
      :class="{ selected: editable ? selection?.kind === 'room' && selection.id === room.id : viewedRoom===room.id }"
      @click="!editable && $emit('open-room',room.id)"
      :aria-label="'房间 ' + room.name" :aria-pressed="editable?(selection?.kind === 'room' && selection.id === room.id):undefined"
      :data-room-id="room.id" :transform="'translate(' + room.x + ' ' + room.y + ')'"
      @pointerdown.stop="$emit('move', 'room', room.id, $event)"
      @keydown.enter.prevent.stop="editable?$emit('select','room',room.id):$emit('open-room',room.id)"
      @keydown.space.prevent.stop="editable?$emit('select','room',room.id):$emit('open-room',room.id)">
      <rect class="room-wall" :class="'room-' + room.tone" :width="room.width" :height="room.height" />
      <rect class="room-texture" :width="room.width" :height="room.height" fill="url(#plan-wood)" />
      <svg class="room-label" x="4" :y="Math.max(1,room.height - 38)" :width="Math.max(1,room.width - 8)" height="35">
        <text x="50%" :y="!previewOnly && !editable && home.env.rooms?.[room.id]?13:23" text-anchor="middle">{{ room.name }}</text>
        <text v-if="!previewOnly && !editable && home.env.rooms?.[room.id]" class="room-climate" x="50%" y="29" text-anchor="middle"
          :font-size="Math.min(13,Math.max(6,(room.width-8)/7))">{{home.env.rooms[room.id].indoor.toFixed(1)}}° · {{Math.round(home.env.rooms[room.id].humidity)}}%</text>
      </svg>
    </g>

    <g v-for="(pieces,index) in visibleWalls" :key="index" class="plan-wall"
      :data-wall-index="index" :role="editable?'button':undefined" :tabindex="editable?0:undefined" aria-label="墙体"
      :aria-pressed="editable?(selection?.kind==='wall' && selection.id===index):undefined"
      @pointerdown.stop="$emit('move','wall',index,$event)"
      @keydown.enter.prevent.stop="$emit('select','wall',index)"
      @keydown.space.prevent.stop="$emit('select','wall',index)">
      <template v-for="(w,part) in pieces" :key="part">
        <line :x1="w.x1" :x2="w.x2" :y1="w.y1" :y2="w.y2" stroke="transparent" :stroke-width="Math.max(w.thickness||4,14)" />
        <line :x1="w.x1" :x2="w.x2" :y1="w.y1" :y2="w.y2" :stroke-width="w.thickness||4" class="wall-stroke"/>
      </template>
    </g>
    <g v-for="window in windows" :key="window.id" class="plan-window" :data-window-id="window.id"
      :role="editable||!previewOnly?'button':undefined" :tabindex="editable||!previewOnly?0:undefined"
      :aria-label="(roomsById.get(window.roomId)?.name || '')+'窗户'"
      :aria-pressed="editable?selection?.id===window.id:previewOnly?undefined:isOpen(window.id)"
      @click="!editable && activateWindow(window.id)"
      @pointerdown.stop="$emit('move','window',window.id,$event)"
      @keydown.enter.prevent.stop="!$event.repeat && activateWindow(window.id)"
      @keydown.space.prevent.stop="!$event.repeat && activateWindow(window.id)">
      <title>{{roomsById.get(window.roomId)?.name}}窗户 · {{isOpen(window.id)?'已开':'已关'}}</title>
      <rect :x="Math.min(window.x1,window.x2)-7" :y="Math.min(window.y1,window.y2)-7"
        :width="Math.abs(window.x2-window.x1)+14" :height="Math.abs(window.y2-window.y1)+14" fill="transparent"/>
      <line :x1="window.x1" :x2="window.x2" :y1="window.y1" :y2="window.y2" class="window-frame"/>
      <line :x1="window.x1" :x2="window.x2" :y1="window.y1" :y2="window.y2" class="window-glass" :class="{opened:isOpen(window.id)}"/>
    </g>
    <g v-for="door in openingMarks" :key="door.id" class="plan-door" :class="{'plan-entrance':door.entrance}" :data-door-id="door.id"
      :role="editable?'button':undefined" :tabindex="editable?0:undefined" :aria-label="door.entrance?'入户门':'房门'" :aria-pressed="editable?selection?.id===door.id:undefined"
      @pointerdown.stop="$emit('move',door.entrance?'entrance':'door',door.id,$event)"
      @keydown.enter.prevent.stop="$emit('select',door.entrance?'entrance':'door',door.id)"
      @keydown.space.prevent.stop="$emit('select',door.entrance?'entrance':'door',door.id)">
      <title>{{door.entrance?'入户门 · '+roomsById.get(door.roomId)?.name:roomsById.get(door.roomA)?.name+' ↔ '+roomsById.get(door.roomB)?.name}}</title>
      <rect :x="Math.min(door.x1,door.x2)-7" :y="Math.min(door.y1,door.y2)-7"
        :width="Math.abs(door.x2-door.x1)+14" :height="Math.abs(door.y2-door.y1)+14" fill="transparent"/>
      <line :x1="door.x1" :x2="door.x2" :y1="door.y1" :y2="door.y2" class="door-base"/>
      <line :x1="door.x1" :x2="door.x2" :y1="door.y1" :y2="door.y2" class="door-threshold"/>
    </g>
    <g v-for="item in items" :key="item.id" class="plan-furniture"
      :role="editable||devices[item.id]||item.type===robotType?'button':undefined" :tabindex="editable||devices[item.id]||item.type===robotType?0:undefined"
      :class="{selected:selection?.kind === 'furniture' && selection.id === item.id,'device-interactive':!!devices[item.id]||item.type===robotType,
        'robot-selected':item.id===activeRobotId,'furniture-overlap':overlapIds?.has(item.id),'attached-curtain':!!item.window}"
      :aria-label="(editable?'家具 ':devices[item.id]?'控制设备 ':'')+(item.name||item.template.name)"
      :aria-pressed="editable?(selection?.kind === 'furniture' && selection.id === item.id):undefined"
      :data-furniture-id="item.id" :data-room-id="item.roomId" :data-furniture-type="item.type"
      :data-covered-window-id="item.window?.id"
      :transform="'translate(' + item.left + ' ' + item.top + ') rotate('+(item.angle||0)+')'"
      @pointerdown.stop="$emit('move', 'furniture', item.id, $event)"
      @click="!previewOnly && !editable && (devices[item.id] || item.type===robotType) && $emit('device-click',item.id)"
      @keydown.enter.prevent.stop="editable?$emit('select','furniture',item.id):item.type===robotType?$emit('select-robot',item.id):$emit('open-device',item.id)"
      @keydown.space.prevent.stop="editable?$emit('select','furniture',item.id):item.type===robotType?$emit('select-robot',item.id):$emit('open-device',item.id)">
      <title>{{item.name||item.template.name}}{{item.window?' · '+roomsById.get(item.window.roomId)?.name+'窗户':''}}{{devices[item.id] ? ' · '+deviceStatus(devices[item.id]).join(' · '):''}}</title>
      <rect :style="devices[item.id]?{stroke:selected===item.id?'#005638':'#76a18a',fill:devices[item.id].online?(devices[item.id].state.power?'#ffe1a0':'#dfebe3'):'#d2c8c1'}:{}" :x="-item.template.width / 2" :y="-item.template.height / 2"
        :width="item.template.width" :height="item.template.height" rx="7" class="furniture-outline"
        :class="'furniture-' + item.type" />
      <path :d="icons[item.template.icon]" :transform="item.window?'scale(.8) translate(-12 -12)':'translate(-12 -12)'" class="furniture-icon"
        fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" />
    </g>

    <g v-for="robot in movingRobots" :key="robot.id" class="moving-robot" :data-robot-id="robot.id">
      <g v-if="!robot.state.trailCleared" fill="none" :stroke="robot.id===activeRobotId?'#428e78':'#859ba8'" stroke-width="2" pointer-events="none">
        <polyline :points="trailPoints(robot.state,robot.pos.index)"/>
        <line v-if="!robot.state.cleanedTrail" :x1="robot.state.route[robot.pos.index].x" :y1="robot.state.route[robot.pos.index].y" :x2="robot.pos.x" :y2="robot.pos.y"/>
      </g>
      <g :transform="'translate('+robot.pos.x+' '+robot.pos.y+') rotate('+robot.pos.angle+')'" role="button" tabindex="0"
        aria-label="选中扫地机器人" :aria-pressed="robot.id===activeRobotId"
        @click="!previewOnly && !editable && $emit('device-click',robot.id)" @keydown.enter.prevent="$emit('select-robot',robot.id)" @keydown.space.prevent="$emit('select-robot',robot.id)">
        <title>扫地机器人 · {{robot.state.status}} · 电量 {{robot.state.battery}}%</title>
        <circle r="8" :fill="robot.id===activeRobotId?'#165940':'#476579'" stroke="#fff" stroke-width="1.5"/>
        <path d="M-2 -3 L3 0 L-2 3" fill="none" stroke="#fff" stroke-width="1.5"/>
      </g>
    </g>
    <template v-if="selection?.kind === 'room' && roomsById.has(selection.id)">
      <rect :x="roomsById.get(selection.id).x + roomsById.get(selection.id).width - 12"
        :y="roomsById.get(selection.id).y + roomsById.get(selection.id).height - 12"
        width="18" height="18" rx="4" class="resize-handle" aria-hidden="true"
        @pointerdown.stop="$emit('move', 'resize', selection.id, $event)">
        <title>拖动右下角调整房间大小</title>
      </rect>
    </template>
    <circle v-if="selection?.kind==='wall' && walls[selection.id]" class="resize-handle wall-handle"
      :cx="walls[selection.id].x2" :cy="walls[selection.id].y2" r="6"
      @pointerdown.stop="$emit('move','wall-end',selection.id,$event)">
      <title>拖动端点调整墙长</title>
    </circle>

    <rect v-if="draft && ['room','resize'].includes(draft.kind)" class="placement-draft" :class="{ invalid: !draft.valid }"
      :x="draft.candidate.x" :y="draft.candidate.y"
      :width="draft.candidate.width" :height="draft.candidate.height" rx="2" />
    <rect v-else-if="furnitureDraft" class="placement-draft" :class="{ invalid: !draft.valid, 'overlap-draft':previewOverlap }"
      :x="furnitureDraft.left - furnitureDraft.template.width / 2"
      :y="furnitureDraft.top - furnitureDraft.template.height / 2"
      :width="furnitureDraft.template.width" :height="furnitureDraft.template.height" rx="7" />
    <line v-if="draft?.kind==='wall'" class="wall-guide" :class="{invalid:!draft.valid}"
      :x1="draft.candidate.x1" :x2="draft.candidate.x2" :y1="draft.candidate.y1" :y2="draft.candidate.y2"/>
    <line v-if="openingPreview" :x1="openingPreview.x1" :x2="openingPreview.x2" :y1="openingPreview.y1" :y2="openingPreview.y2"
      class="door-guide" :class="{'entrance-guide':openingPreview.entrance,'window-guide':openingPreview.window}"/>
    <g v-if="wallPreview" class="wall-guide" :class="{invalid:wallPreview.valid===false}">
      <line v-if="wallPreview.x1!==undefined" :x1="wallPreview.x1" :y1="wallPreview.y1" :x2="wallPreview.x2" :y2="wallPreview.y2"/>
      <circle :cx="wallPreview.x1 ?? wallPreview.x" :cy="wallPreview.y1 ?? wallPreview.y" r="4"/>
    </g>
    <g v-if="measuredRoom" class="plan-measure" :class="{invalid:draft?.valid===false}">
      <text :x="measuredRoom.x+measuredRoom.width/2" :y="Math.max(viewport.y+14,measuredRoom.y-7)" text-anchor="middle">{{metersLabel(measuredRoom.width)}}</text>
      <text :x="Math.min(viewport.x+viewport.width-3,measuredRoom.x+measuredRoom.width+7)"
        :y="measuredRoom.y+measuredRoom.height/2" :text-anchor="measuredRoom.x+measuredRoom.width+42>viewport.x+viewport.width?'end':'start'">{{metersLabel(measuredRoom.height)}}</text>
    </g>
    <text v-if="measuredWall" class="plan-measure" :class="{invalid:wallPreview?.valid===false || draft?.valid===false}"
      :x="Math.min(viewport.x+viewport.width-30,Math.max(viewport.x+30,(measuredWall.x1+measuredWall.x2)/2))"
      :y="Math.max(viewport.y+14,(measuredWall.y1+measuredWall.y2)/2-9)" text-anchor="middle">
      {{metersLabel(Math.hypot(measuredWall.x2-measuredWall.x1,measuredWall.y2-measuredWall.y1))}}
    </text>
  </svg>
</template>

<style scoped>
.plan-drawing { display: block; width: 100%; height: 100%; overflow: hidden; }
.editable .plan-room, .editable .plan-furniture, .editable .plan-wall {cursor:grab;touch-action:none;}
.plan-furniture.device-interactive {cursor:pointer;}
.editable .plan-furniture.device-interactive {cursor:grab;}
.wall-stroke {stroke:#52685c;}
.editable .plan-wall:hover .wall-stroke,.plan-wall[aria-pressed="true"] .wall-stroke {stroke:#168157;}
.wall-handle {cursor:ew-resize;}
.plan-measure {pointer-events:none;fill:#175d43;font-size:13px;font-weight:700;stroke:#fffefa;stroke-width:4;paint-order:stroke;}
.plan-measure.invalid {fill:#a14335;}
.room-wall { stroke: #616a5a; stroke-width: 3.5; }
.room-sand { fill: #eee5d6; }
.room-sage { fill: #e4eadc; }
.room-lilac { fill: #ebe5ef; }
.room-new { fill: #dcebe2; }
.room-texture, .room-label, .furniture-icon { pointer-events: none; }
.plan-window[role="button"] {cursor:pointer;}
.editable .plan-window,.editable .plan-door {cursor:grab;touch-action:none;}
.editable .plan-window[aria-pressed="true"] .window-frame {stroke:#266d91;stroke-width:11;}
.door-guide.window-guide {stroke:#548ba6;}
.window-frame {stroke:#548ba6;stroke-width:7;}
.window-glass {stroke:#d9edf3;stroke-width:3;}
.window-glass.opened {stroke:#39cc90;stroke-width:5;stroke-dasharray:5 2;}
.editable .plan-door { cursor:pointer; }
.door-base {stroke:#f4f3e8;stroke-width:11;}
.door-threshold {stroke:#397e66;stroke-width:3;stroke-dasharray:3 2;pointer-events:none;}
.editable .plan-door:hover .door-base,.plan-door[aria-pressed="true"] .door-base {stroke:#b6e0ca;}
.plan-entrance .door-base {stroke:#f0cf9d;stroke-width:13;}
.plan-entrance .door-threshold {stroke:#934c27;stroke-width:4;stroke-dasharray:none;}
.editable .plan-entrance:hover .door-base,.plan-entrance[aria-pressed="true"] .door-base {stroke:#f2b769;}
.door-guide {stroke:#32795a;stroke-width:8;stroke-linecap:round;opacity:.65;pointer-events:none;}
.entrance-guide {stroke:#934c27;}
.wall-guide {stroke:#227254;fill:#d0ebd4;stroke-width:2.5;pointer-events:none;}
.wall-guide line {stroke-dasharray:5 3;}
.wall-guide.invalid {stroke:#aa503b;fill:#f8d9cf;}
.plan-room {cursor:pointer;}
.room-climate {fill:#205640;font-weight:600;paint-order:stroke;stroke:#ffffffa8;stroke-width:2px;}
.room-label { fill: #484f44; font-size: 15px; font-weight: 650; }
.editable .plan-room:hover .room-wall, .plan-room.selected .room-wall, .plan-room:focus-visible .room-wall { stroke: #23714d; stroke-width: 4; }
.furniture-outline { fill: #f8f4eb; stroke: #908b79; stroke-width: 1.5; }
.furniture-sofa, .furniture-bed { fill: #d6ddc7; }
.furniture-table { fill: #e6d8bf; }
.attached-curtain .furniture-outline {fill:#e2ebf5;stroke:#5f7994;}
.furniture-icon { color: #4d6253; }
.plan-furniture:hover .furniture-outline, .plan-furniture.selected .furniture-outline, .plan-furniture:focus-visible .furniture-outline { stroke: #23714d; stroke-width: 2.8; }
.resize-handle { fill: #23714d; stroke: #fffefa; stroke-width: 2; cursor: nwse-resize; touch-action: none; }
.placement-draft { fill: #70b99466; stroke: #23714d; stroke-width: 3; stroke-dasharray: 6 4; pointer-events: none; }
.placement-draft.invalid { fill: #dc806655; stroke: #a44834; }
.robot-selected .furniture-outline {stroke:#165940;stroke-width:3;}
.moving-robot [role=button] {cursor:pointer;}
.plan-furniture.furniture-overlap .furniture-outline {stroke:#b36a2d !important;stroke-width:3;}
.placement-draft.overlap-draft {fill:#e2a35a66;stroke:#b36a2d;}
</style>
