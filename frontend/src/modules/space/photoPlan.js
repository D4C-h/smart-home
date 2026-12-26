import {sharedEdge,exteriorWalls,windowOpening} from './doors.js'
import {syncCurtains} from './curtains.js'

const id=()=>crypto.randomUUID()
const clamp=(v,min,max)=>Math.max(min,Math.min(v,max))
const types=new Set('sofa bed singleBed table diningChair desk wardrobe nightstand coffeeTable tvConsole plant bookshelf kitchenCounter sink bathtub refrigerator smartTV'.split(' '))

// Infer shared walls from noisy image coordinates. Choose the cut that crosses
// the least room area, preferring clear gaps and well separated centres.
function bounds(list){
  return [0,1,2,3].map(k=>(k<2?Math.min:Math.max)(...list.map(r=>r.box[k])))
}
function partition(list){
  if(list.length===1)return {...list[0],w:76,h:76}
  const frame=bounds(list)
  let best
  for(const axis of [0,1]){
    const center=r=>(r.box[axis]+r.box[axis+2])/2
    const sorted=[...list].sort((a,b)=>center(a)-center(b))
    const span=frame[axis+2]-frame[axis]
    for(let i=1;i<sorted.length;i++){
      const before=sorted.slice(0,i),after=sorted.slice(i)
      const end=bounds(before)[axis+2],start=bounds(after)[axis]
      const gap=(start-end)/span
      const separation=(center(sorted[i])-center(sorted[i-1]))/span
      if(separation<=0)continue
      const score=Math.min(.1,gap)+separation*.25
      if(best&&score<=best.score)continue
      // An L-shaped living room can enclose a small bathroom in its box.
      // Keep the smaller room's outer edge instead of bisecting it.
      let cut=(end+start)/2
      if(gap<-.1)cut=end-frame[axis]<frame[axis+2]-start?end:start
      const fraction=clamp((cut-frame[axis])/span,.1,.9)
      best={before,after,vertical:axis===0,fraction,score}
    }
  }
  if(!best)throw Error('房间中心重合，请换一张分区更清晰的图')
  const {before,after,vertical,fraction}=best
  const left=partition(before),right=partition(after)
  return {left,right,vertical,fraction,
    w:vertical?left.w+right.w:Math.max(left.w,right.w),
    h:vertical?Math.max(left.h,right.h):left.h+right.h}
}

export function photoPlan(detections,area,aspect,home){
  const {catalog,layout:old}=home
  const rooms=[],furniture=[],doors=[],windows=[],leaves=[]
  if(!Array.isArray(detections)||!detections.length||detections.length>12)
    throw Error('请使用包含 1 至 12 个房间的清晰户型图')
  const detected=detections.map(row=>{
    const {name,box,items=[]}=row||{}
    if(typeof name!=='string'||!name.trim()||!Array.isArray(box)||box.length!==4||
       !box.every(Number.isFinite)||box[0]>=box[2]||box[1]>=box[3]||!Array.isArray(items))
      throw Error('房间坐标不完整，请重新识别')
    return {box,name:name.trim().slice(0,14),items:items.filter(Array.isArray).slice(0,6)}
  })
  // Counters within an open-plan living area and empty, overlapping entry
  // zones are not independent rooms. Keep enclosed bathrooms and bedrooms.
  const list=detected.filter(room=>{
    const [x,y,right,bottom]=room.box
    const kitchen=/厨房|厨区/.test(room.name)
    if(!kitchen&&!(room.name==='玄关'&&!room.items.length))return true
    const parent=detected.find(other=>{
      if(other===room||!/客厅|客餐厅|起居室/.test(other.name))return false
      const [l,t,r,b]=other.box
      const overlap=Math.max(0,Math.min(right,r)-Math.max(x,l))*Math.max(0,Math.min(bottom,b)-Math.max(y,t))
      return overlap>(right-x)*(bottom-y)*(kitchen ? .85 : .7)
    })
    if(!parent)return true
    parent.items.push(...room.items)
    return false
  }).map(({box,name,items})=>{
    const [x,y,right,bottom]=box
    const local=items.map(([type,cx,cy,angle])=>
      [type,Number.isFinite(cx)?100*(cx-x)/(right-x):NaN,Number.isFinite(cy)?100*(cy-y)/(bottom-y):NaN,angle])
    return {box,name,items:local}
  })
  function split(n,x,y,width,height){
    if(n.name){
      const room={id:id(),name:n.name,x,y,width,height,tone:['sand','sage','lilac'][rooms.length%3]}
      rooms.push(room)
      leaves.push([room,n.items])
      return
    }
    const {left:a,right:b,vertical,fraction}=n
    if(vertical){
      const w=clamp(Math.round(width*fraction),a.w,width-b.w)
      split(a,x,y,w,height)
      split(b,x+w,y,width-w,height)
    }else{
      const h=clamp(Math.round(height*fraction),a.h,height-b.h)
      split(a,x,y,width,h)
      split(b,x,y+h,width,height-h)
    }
  }
  const [x0,y0,x1,y1]=bounds(list)
  const root=partition(list),ratio=clamp(aspect*(x1-x0)/(y1-y0),.35,3)
  const w=Math.max(root.w,Math.round(50*Math.sqrt(area*ratio)))
  const h=Math.max(root.h,Math.round(50*Math.sqrt(area/ratio)))
  split(root,30,30,w,h)
  const used=new Set()
  for(const r of rooms){
    const match=old.rooms.find(o=>o.name===r.name&&!used.has(o.id))
    if(match){r.id=match.id;used.add(r.id)}
  }
  // Existing workspaces require an anchor room for connected additions.
  if(!used.size&&old.rooms.length)rooms[0].id=old.rooms[0].id
  const hub=rooms.find(r=>r.name.includes('客'))||rooms[0]
  const connected=new Set([hub])
  while(connected.size<rooms.length){
    let best
    for(const a of connected)for(const b of rooms){
      if(connected.has(b))continue
      const edge=sharedEdge(a,b)
      if(!edge||edge.end-edge.start<30)continue
      const score=edge.end-edge.start+(a===hub?500:0)
      if(!best||score>best.score)best={a,b,edge,score}
    }
    if(!best)break
    const {a,b,edge:e}=best,c=(e.start+e.end)/2
    doors.push({id:id(),roomA:a.id,roomB:b.id,width:Math.min(45,e.end-e.start),x:e.vertical?e.fixed:c,y:e.vertical?c:e.fixed})
    connected.add(b)
  }
  const outside=exteriorWalls(rooms)
  for(const r of rooms){
    const edge=outside.find(e=>e.roomId===r.id&&e.end-e.start>55)
    if(edge)windows.push({id:id(),roomId:r.id,side:edge.side,offset:(edge.start+edge.end)/2-edge.offsetBase,width:Math.min(85,Math.round((edge.end-edge.start)*.55))})
  }
  const occupied=[]
  function place(r,item,px,py,angle){
    const t=catalog[item.type],side=angle%180!==0
    const dx=(side?t.height:t.width)/2+2,dy=(side?t.width:t.height)/2+2
    if(dx*2>r.width||dy*2>r.height)return false
    const cx=clamp(px*r.width/100,dx,r.width-dx),cy=clamp(py*r.height/100,dy,r.height-dy)
    let best
    for(let i=0;i<=10;i++)for(let j=0;j<=10;j++){
      const x=i?dx+(i-1)*(r.width-2*dx)/9:cx,y=j?dy+(j-1)*(r.height-2*dy)/9:cy
      const cost=Math.hypot(x-cx,y-cy)
      if(best&&best.cost<=cost)continue
      if(occupied.some(o=>o.r===r&&Math.abs(o.x-x)<o.dx+dx&&Math.abs(o.y-y)<o.dy+dy))continue
      best={x,y,dx,dy,r,cost}
    }
    if(!best)return false
    occupied.push(best)
    furniture.push({...item,roomId:r.id,x:best.x,y:best.y,angle})
    return true
  }
  for(const door of doors)for(const r of rooms)if([door.roomA,door.roomB].includes(r.id))
    occupied.push({r,x:door.x-r.x,y:door.y-r.y,dx:23,dy:23})
  const existing=old.furniture.filter(i=>i.type==='cleaningRobot'||Object.keys(catalog[i.type].capabilities).length)
  const pending=new Map(existing.map(i=>[i.id,i]))
  let skipped=0
  for(const [r,items] of leaves)for(const entry of items){
    if(!Array.isArray(entry))continue
    const [type,x,y,angle]=entry
    if(!types.has(type)||!catalog[type]||!Number.isFinite(x)||!Number.isFinite(y))continue
    const prev=[...pending.values()].find(i=>i.type===type)
    if(place(r,prev||{id:id(),type},x,y,[0,90,180,270].includes(angle)?angle:0)){
      if(prev)pending.delete(prev.id)
    }else skipped++
  }
  const freeWindows=[...windows]
  for(const item of pending.values()){
    const r=rooms.find(r=>r.id===item.roomId)||hub
    if(item.type==='curtain'){
      const win=freeWindows.find(o=>o.roomId===r.id)||freeWindows[0]
      if(win)freeWindows.splice(freeWindows.indexOf(win),1)
      furniture.push({...item,roomId:win?.roomId||r.id,x:10,y:10,windowId:win?.id||null})
    }else if(![r,...rooms.filter(o=>o!==r)].some(o=>place(o,item,50,item.type==='light'?50:8,0))){
      furniture.push({...item,roomId:r.id,x:r.width/2,y:r.height/2})
    }
  }
  const plan={rooms,furniture,doors,windows,walls:[],version:old.version}
  syncCurtains(plan,windows.map(win=>windowOpening(win,rooms)))
  return {plan,viewport:{x:18,y:18,width:w+24,height:h+24},skipped,area:Math.round(w*h/2500),retained:existing.length}
}
