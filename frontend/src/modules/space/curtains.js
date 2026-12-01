export const curtainType = 'curtain'

const inward = {north:[0,1],south:[0,-1],west:[1,0],east:[-1,0]}

export function curtainAnchor(window, inset) {
  const [dx,dy] = inward[window.side]
  return {x:window.x+dx*inset,y:window.y+dy*inset,angle:window.x1===window.x2?90:0}
}

export function nearestCurtainWindow(point, windows, limit = Infinity) {
  let closest = null
  for (const window of windows) {
    const x = Math.max(window.x1,Math.min(point.x,window.x2))
    const y = Math.max(window.y1,Math.min(point.y,window.y2))
    const distance = Math.hypot(point.x-x,point.y-y)
    if (distance < limit) {
      closest = window
      limit = distance
    }
  }
  return closest
}

export function curtainBinding(window, room) {
  const {x,y,angle} = curtainAnchor(window,4)
  return {windowId:window.id,roomId:window.roomId,x:x-room.x,y:y-room.y,angle}
}

export function syncCurtains(plan, windows) {
  const curtains = plan.furniture.filter(item=>item.type===curtainType)
  const rooms = new Map(plan.rooms.map(room=>[room.id,room]))
  const byId = new Map(windows.map(window=>[window.id,window]))
  const occupied = new Set(curtains.map(item=>item.windowId).filter(Boolean))
  let detached = 0
  for (const item of curtains) {
    const room = rooms.get(item.roomId)
    let window = byId.get(item.windowId)
    if (item.windowId === undefined && room) {
      window = nearestCurtainWindow({x:room.x+item.x,y:room.y+item.y},
        windows.filter(window=>window.roomId===room.id&&!occupied.has(window.id)))
      if (window) occupied.add(window.id)
    }
    if (window) {
      Object.assign(item,curtainBinding(window,rooms.get(window.roomId)))
    } else {
      if (item.windowId) detached++
      item.windowId = null
      if (room) {
        item.x = Math.min(item.x,room.width)
        item.y = Math.min(item.y,room.height)
      }
    }
  }
  return detached
}
