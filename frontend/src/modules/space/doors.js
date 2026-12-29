import { roomFits, snap } from './floorPlan.js'

const width = 45
const entranceWidth = 50
const epsilon = 1e-6
const same = (a, b) => Math.abs(a - b) < epsilon

export function sharedEdge(a, b) {
  const rightA = a.x + a.width, rightB = b.x + b.width
  const bottomA = a.y + a.height, bottomB = b.y + b.height
  if (same(rightA, b.x) || same(rightB, a.x)) {
    return {vertical:true, fixed:Math.max(a.x,b.x), start:Math.max(a.y,b.y), end:Math.min(bottomA,bottomB)}
  }
  if (same(bottomA, b.y) || same(bottomB, a.y)) {
    return {vertical:false, fixed:Math.max(a.y,b.y), start:Math.max(a.x,b.x), end:Math.min(rightA,rightB)}
  }
  return null
}

function axisSegment(vertical, fixed, start, end) {
  return vertical ? {x1:fixed,y1:start,x2:fixed,y2:end} : {x1:start,y1:fixed,x2:end,y2:fixed}
}

function roomBorders(rooms) {
  return rooms.flatMap(room=>roomSides(room).map(edge=>axisSegment(edge.vertical,edge.fixed,edge.start,edge.end)))
}

function roomSides(room) {
  const right=room.x+room.width, bottom=room.y+room.height
  return [
    {side:'north',vertical:false,fixed:room.y,start:room.x,end:right},
    {side:'south',vertical:false,fixed:bottom,start:room.x,end:right},
    {side:'west',vertical:true,fixed:room.x,start:room.y,end:bottom},
    {side:'east',vertical:true,fixed:right,start:room.y,end:bottom}
  ]
}

export function exteriorWalls(rooms) {
  const result=[]
  for (const room of rooms) {
    const shared=rooms.filter(other=>other!==room).map(other=>sharedEdge(room,other)).filter(Boolean)
    for (const side of roomSides(room)) {
      const cuts=shared.filter(edge=>edge.vertical===side.vertical && same(edge.fixed,side.fixed) && edge.end>edge.start)
        .sort((a,b)=>a.start-b.start)
      let start=side.start
      function add(end) {
        result.push({...side,start,end,roomId:room.id,offsetBase:side.start,...axisSegment(side.vertical,side.fixed,start,end)})
      }
      for (const cut of cuts) {
        if (cut.start>start+epsilon) add(cut.start)
        start=Math.max(start,cut.end)
      }
      if (side.end>start+epsilon) add(side.end)
    }
  }
  return result
}

function openingOnEdge(edge,center,span,attributes) {
  const x=edge.vertical?edge.fixed:center, y=edge.vertical?center:edge.fixed
  return {...axisSegment(edge.vertical,edge.fixed,center-span/2,center+span/2),x,y,span,...attributes}
}

export function entranceOpening(entrance,rooms) {
  return exteriorOpening(entrance,rooms,entranceWidth,{entrance:true})
}

export function windowOpening(window,rooms) {
  return exteriorOpening(window,rooms,window.width,{window:true})
}

function exteriorOpening(item,rooms,span,kind) {
  if (!item) return null
  for (const edge of exteriorWalls(rooms)) {
    if (edge.roomId!==item.roomId || edge.side!==item.side) continue
    const center=edge.offsetBase+item.offset
    if (center-span/2>=edge.start-epsilon && center+span/2<=edge.end+epsilon)
      return openingOnEdge(edge,center,span,{...item,...kind})
  }
  return null
}

export function entranceAt(point,rooms,blocked=[]) {
  return exteriorAt(point,rooms,entranceWidth,blocked,{entrance:true})
}

export function windowAt(point,rooms,span,blocked) {
  return exteriorAt(point,rooms,span,blocked,{window:true,width:span})
}

function exteriorAt(point,rooms,span,blocked,kind) {
  let nearest=12, best=null
  for (const edge of exteriorWalls(rooms)) {
    if (edge.end-edge.start<span) continue
    const along=edge.vertical?point.y:point.x
    const center=Math.min(edge.end-span/2,Math.max(edge.start+span/2,snap(along)))
    const opening=openingOnEdge(edge,center,span,{roomId:edge.roomId,side:edge.side,offset:center-edge.offsetBase,...kind})
    const distance=Math.hypot(point.x-opening.x,point.y-opening.y)
    if (distance<nearest && !blocked.some(other=>overlapOpenings(opening,other))) {
      nearest=distance
      best=opening
    }
  }
  return best
}

export function overlapOpenings(a,b) {
  const vertical=same(a.x1,a.x2)
  if(vertical!==same(b.x1,b.x2))return false
  if(vertical)return same(a.x1,b.x1)&&Math.min(a.y2,b.y2)-Math.max(a.y1,b.y1)>epsilon
  return same(a.y1,b.y1)&&Math.min(a.x2,b.x2)-Math.max(a.x1,b.x1)>epsilon
}

export function layoutWindows(layout,entrance) {
  return layout.windows ? layout.windows.map(item=>windowOpening(item,layout.rooms)).filter(Boolean)
    : exampleWindows(layout.rooms,entrance)
}

// Use the same numbering for saved and generated windows across views.
export function windowControls(layout,env) {
  const open=new Set(env.openWindows || [])
  return layoutWindows(layout,entranceOpening(layout.entrance,layout.rooms)).map((win,i)=>({
    id:win.id,roomId:win.roomId,name:'窗户 '+(i+1),open:open.has(win.id)
  }))
}

export function exampleWindows(rooms,entrance) {
  const outside=exteriorWalls(rooms)
  const result=[]
  for (const room of rooms.filter(room=>['living','bedroom','study'].includes(room.id))) {
    const walls=outside.filter(edge=>edge.roomId===room.id && edge.side==='north')
    const segments=wallPieces(walls,entrance?[entrance]:[])
    const span=Math.max(20,Math.min(70,room.width*.4))
    const wall=segments.find(segment=>segment.x2-segment.x1>=span+12)
    if (wall) {
      const center=(wall.x1+wall.x2)/2
      result.push(openingOnEdge({vertical:false,fixed:wall.y1},center,span,
        {id:'sample-window-'+room.id,roomId:room.id,side:'north',offset:center-room.x,width:span,window:true}))
    }
  }
  return result
}

export function attachRoom(candidate, rooms, walls, tolerance = 12) {
  if (!rooms.length) return roomFits(candidate,rooms) ? candidate : null
  let nearest = tolerance + epsilon, result = null
  for (const wall of [...roomBorders(rooms), ...walls]) {
    const vertical = same(wall.x1,wall.x2)
    if (!vertical && !same(wall.y1,wall.y2)) continue
    const fixed = vertical ? wall.x1 : wall.y1
    const along = vertical ? [wall.y1,wall.y2] : [wall.x1,wall.x2]
    const start = vertical ? candidate.y : candidate.x
    const end = start + (vertical ? candidate.height : candidate.width)
    if (Math.min(end,Math.max(...along))-Math.max(start,Math.min(...along)) <= epsilon) continue
    const normal = vertical ? candidate.x : candidate.y
    const span = vertical ? candidate.width : candidate.height
    for (const position of [fixed,fixed-span]) {
      const distance = Math.abs(normal-position)
      if (distance >= nearest) continue
      const adjusted = {...candidate,[vertical?'x':'y']:position}
      if (roomFits(adjusted,rooms)) {
        nearest = distance
        result = adjusted
      }
    }
  }
  return result
}

export function doorOpening(door, rooms) {
  const a = rooms.find(room => room.id === door.roomA)
  const b = rooms.find(room => room.id === door.roomB)
  if (!a || !b || a === b) return null
  const edge = sharedEdge(a,b)
  if (!edge) return null
  const center = edge.vertical ? door.y : door.x
  const fixed = edge.vertical ? door.x : door.y
  const width=door.width??30
  if (!same(fixed,edge.fixed) || center - width/2 < edge.start - epsilon
      || center + width/2 > edge.end + epsilon) return null
  return openingOnEdge(edge,center,width,{id:door.id,roomA:door.roomA,roomB:door.roomB,width:door.width})
}

// Enlarge legacy openings only where both jambs fit without touching another door.
export function layoutDoors(layout){
  const list=(layout.doors||[]).map(d=>doorOpening(d,layout.rooms)).filter(Boolean)
  return list.map(d=>{
    if(d.width)return d
    const wider=doorOpening({...d,width},layout.rooms)
    if(!wider)return d
    return list.some(other=>other!==d&&Math.hypot(other.x-d.x,other.y-d.y)<width)?d:wider
  })
}

export function doorAt(point, rooms, doors) {
  let nearest = 12
  let best = null
  for (let i = 0; i < rooms.length; i++) {
    const a = rooms[i]
    for (const b of rooms.slice(i + 1)) {
      const edge = sharedEdge(a,b)
      if (!edge || edge.end - edge.start < width) continue
      const along = edge.vertical ? point.y : point.x
      const center = Math.min(edge.end-width/2,Math.max(edge.start+width/2,snap(along)))
      const x = edge.vertical ? edge.fixed : center
      const y = edge.vertical ? center : edge.fixed
      const distance = Math.hypot(point.x-x,point.y-y)
      if (distance > nearest) continue
      const overlaps = doors.some(door => {
        const segment = doorOpening(door,rooms)
        return segment && (edge.vertical
          ? same(segment.x1,segment.x2) && same(segment.x1,x) && Math.abs(door.y-y) < width
          : same(segment.y1,segment.y2) && same(segment.y1,y) && Math.abs(door.x-x) < width)
      })
      if (!overlaps) {
        nearest = distance
        best = doorOpening({roomA:a.id,roomB:b.id,x,y,width},rooms)
      }
    }
  }
  return best
}

export function wallPieces(walls, openings) {
  return walls.flatMap(wall => {
    const vertical = same(wall.x1,wall.x2)
    if (!vertical && !same(wall.y1,wall.y2)) return [wall]
    const fixed = vertical ? wall.x1 : wall.y1
    const coordinates = vertical ? [wall.y1,wall.y2] : [wall.x1,wall.x2]
    let start = Math.min(...coordinates)
    const end = Math.max(...coordinates)
    const cuts = openings.filter(door => vertical
      ? same(door.x1,door.x2) && same(door.x1,fixed)
      : same(door.y1,door.y2) && same(door.y1,fixed))
      .map(door => ({left:vertical?door.y1:door.x1,right:vertical?door.y2:door.x2}))
      .sort((a,b) => a.left-b.left)
    const pieces = []
    for (const {left,right} of cuts) {
      if (right <= start || left >= end) continue
      if (left > start) pieces.push({...wall,...axisSegment(vertical,fixed,start,left)})
      start = Math.max(start,right)
    }
    if (start < end) pieces.push({...wall,...axisSegment(vertical,fixed,start,end)})
    return pieces
  })
}

export function nearestWallPoint(point, rooms, walls, openings) {
  let nearest = 12, match = null
  for (const wall of wallPieces([...walls,...roomBorders(rooms)],openings)) {
    const dx = wall.x2-wall.x1, dy = wall.y2-wall.y1
    if (!dx && !dy) continue
    const ratio = Math.max(0,Math.min(1,((point.x-wall.x1)*dx+(point.y-wall.y1)*dy)/(dx*dx+dy*dy)))
    const projected = {x:wall.x1+ratio*dx,y:wall.y1+ratio*dy}
    const distance = Math.hypot(point.x-projected.x,point.y-projected.y)
    if (distance < nearest) {
      nearest = distance
      match = {
        x: same(dy,0) ? Math.max(wall.x1,Math.min(wall.x2,snap(projected.x))) : projected.x,
        y: same(dx,0) ? Math.max(wall.y1,Math.min(wall.y2,snap(projected.y))) : projected.y
      }
    }
  }
  return match
}

export function roomGroups(rooms, doors) {
  const unvisited = new Set(rooms)
  const groups = []
  while (unvisited.size) {
    const head = unvisited.values().next().value
    const group = [head]
    unvisited.delete(head)
    for (const a of group) {
      for (const b of unvisited) {
        const edge = doors ? null : sharedEdge(a,b)
        const connected = doors
          ? doors.some(door => (door.roomA===a.id && door.roomB===b.id) || (door.roomB===a.id && door.roomA===b.id))
          : edge && edge.end-edge.start>epsilon
        if (connected) {
          unvisited.delete(b)
          group.push(b)
        }
      }
    }
    groups.push(group)
  }
  return groups
}

