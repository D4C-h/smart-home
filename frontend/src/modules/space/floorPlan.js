import {furnitureParts} from './furnitureModel.js'
import {curtainAnchor, curtainType} from './curtains.js'

export const defaultViewport = { x: 0, y: 0, width: 760, height: 425 }
export const coordinateLimit = 100_000
const unitsPerMeter = 50
export const toMeters = units => Math.round(units / unitsPerMeter * 10000) / 10000
export const fromMeters = meters => Number.isFinite(meters) ? Math.round(meters * unitsPerMeter * 1e6) / 1e6 : NaN
export const metersLabel = units => (Math.round(toMeters(units)*100)/100)+'m'
export const roomSize = { width: 120, height: 100 }
export const robotType = 'cleaningRobot'

export function overlappingFurniture(items,rooms,devices,windows) {
  const roomById=new Map(rooms.map(room=>[room.id,room]))
  const deviceById=new Map(devices.map(device=>[device.id,device]))
  const windowById=new Map(windows.map(window=>[window.id,window]))
  const footprints=items.filter(item=>furnitureCatalog[item.type]&&roomById.has(item.roomId)).map(item=>{
    const template=furnitureCatalog[item.type]
    const room=roomById.get(item.roomId)
    const window=item.type===curtainType?windowById.get(item.windowId):null
    const position=window?curtainAnchor(window,4):{x:room.x+item.x,y:room.y+item.y,angle:item.angle||0}
    const angle=position.angle*Math.PI/180
    const u=[Math.cos(angle),Math.sin(angle)],v=[-u[1],u[0]]
    const boxes=furnitureParts(template,deviceById.get(item.id),window?.span).filter(part=>part.size).map(part=>({
      x:position.x+part.x*u[0]+part.z*v[0],z:position.y+part.x*u[1]+part.z*v[1],
      bottom:part.y-part.size[1]/2,top:part.y+part.size[1]/2,
      halfWidth:part.size[0]/2,halfDepth:part.size[2]/2,u,v
    }))
    return {item,u,v,boxes}
  })
  const found=new Set()
  const dot=(a,b)=>a[0]*b[0]+a[1]*b[1]
  const extent=(box,axis)=>box.halfWidth*Math.abs(dot(axis,box.u))+box.halfDepth*Math.abs(dot(axis,box.v))
  for(let i=0;i<footprints.length;i++){
    const a=footprints[i]
    for(let j=i+1;j<footprints.length;j++){
      const b=footprints[j]
      const overlap=a.boxes.some(first=>b.boxes.some(second=>{
        if(Math.min(first.top,second.top)-Math.max(first.bottom,second.bottom)<=1e-6)return false
        const delta=[second.x-first.x,second.z-first.z]
        return [a.u,a.v,b.u,b.v].every(axis=>Math.abs(dot(delta,axis))<extent(first,axis)+extent(second,axis)-1e-6)
      }))
      if(overlap){
        found.add(a.item.id)
        found.add(b.item.id)
      }
    }
  }
  return found
}
export const furnitureCatalog = {
  airConditioner: { name: '壁挂空调', category: '设备', icon: 'cooling', detail: '温度 · 模式 · 风速', width: 42, height: 25 },
  light: { name: '智能吊灯', category: '设备', icon: 'light', detail: '开关 · 亮度 · 色温', width: 32, height: 32 },
  curtain: { name: '电动窗帘', category: '设备', icon: 'curtain', detail: '开合度', width: 42, height: 26 },
  sofa: { name: '双人沙发', category: '家具', icon: 'sofa', detail: '180 × 85 cm', width: 42, height: 82 },
  bed: { name: '双人床', category: '家具', icon: 'bed', detail: '200 × 150 cm', width: 79, height: 62 },
  table: { name: '餐桌', category: '家具', icon: 'table', detail: '120 × 75 cm', width: 62, height: 48 },
}

export const deviceLocations = {
  'ac-living': { roomId: 'living', x: .69, y: .24 },
  'light-living': { roomId: 'living', x: .44, y: .48 },
  'curtain-bedroom': { roomId: 'bedroom', x: .39, y: .24 },
  'light-study': { roomId: 'study', x: .34, y: .30 },
}

const inset = 6
export const snap = value => Math.round(value / 5) * 5
export const fitsCoordinates = (...values) => values.every(value => Number.isFinite(value) && Math.abs(value) <= coordinateLimit)

export function fitViewport(rooms, walls, draft) {
  const base = defaultViewport
  let left=base.x, top=base.y, right=base.width, bottom=base.height
  function include(x,y) {
    if (!fitsCoordinates(x,y)) return
    left=Math.min(left,x)
    top=Math.min(top,y)
    right=Math.max(right,x)
    bottom=Math.max(bottom,y)
  }
  const candidate = draft?.candidate
  const previewRoom = candidate && ['room','resize'].includes(draft.kind) ? [candidate] : []
  for (const room of [...rooms,...previewRoom]) {
    include(room.x,room.y)
    include(room.x+room.width,room.y+room.height)
  }
  const previewWall = candidate && draft.kind === 'wall' ? [candidate] : []
  for (const wall of [...walls,...previewWall]) {
    include(wall.x1,wall.y1)
    include(wall.x2,wall.y2)
  }
  if (left<base.x) left=Math.floor((left-30)/25)*25
  if (top<base.y) top=Math.floor((top-30)/25)*25
  if (right>base.width) right=Math.ceil((right+30)/25)*25
  if (bottom>base.height) bottom=Math.ceil((bottom+30)/25)*25
  return {x:left,y:top,width:right-left,height:bottom-top}
}

export function roomFits(candidate, rooms) {
  const { x, y, width, height } = candidate
  const epsilon = 1e-6
  return width >= 1 && height >= 1 && fitsCoordinates(x,y,x+width,y+height)
    && rooms.every(room => room.id === candidate.id
      || x + width <= room.x + epsilon || room.x + room.width <= x + epsilon
      || y + height <= room.y + epsilon || room.y + room.height <= y + epsilon)
}

export function locateFurniture(point, type, rooms) {
  const room = rooms.find(item => point.x >= item.x && point.x < item.x + item.width
    && point.y >= item.y && point.y < item.y + item.height)
  if (!room) return null

  const template = furnitureCatalog[type]
  const minX = template.width / 2 + inset
  const minY = template.height / 2 + inset
  if (room.width < minX * 2 || room.height < minY * 2) return null

  return {
    roomId: room.id,
    x: Math.max(minX, Math.min(room.width - minX, snap(point.x - room.x))),
    y: Math.max(minY, Math.min(room.height - minY, snap(point.y - room.y))),
  }
}

export function minimumRoomSize(roomId, furniture) {
  const contents = furniture.filter(item => item.roomId === roomId && !(item.type === curtainType && item.windowId))
  return {
    width: Math.max(90, ...contents.map(item => item.x + furnitureCatalog[item.type].width / 2 + inset)),
    height: Math.max(70, ...contents.map(item => item.y + furnitureCatalog[item.type].height / 2 + inset)),
  }
}
