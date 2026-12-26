import {walkMap} from './walk.js'
import {entranceOpening} from './doors.js'

// The route stops on the indoor side of the entrance. Never cross the hazard.
export function drillRoute(plan,catalog,hazard,from){
  const exit=entranceOpening(plan.entrance,plan.rooms)
  if(!exit)return {status:'无入户门'}
  if(!from||from===hazard)return {status:'未设置起点'}
  const map=walkMap(plan,catalog),start=map.spawn(from)
  if(!start||map.roomAt(start.x,start.z)?.id!==from)return {status:'不可达'}
  const queue=[start],seen=new Set([start.x+','+start.z])
  const safe=(x,z)=>map.roomAt(x,z)?.id!==hazard&&map.free(x,z)
  for(let i=0;i<queue.length&&i<30000;i++){
    const p=queue[i]
    if(map.roomAt(p.x,p.z)?.id===exit.roomId&&Math.hypot(p.x-exit.x,p.z-exit.y)<21){
      const path=[]
      for(let q=p;q;q=q.prev)path.push([q.x,q.z])
      return {status:'可达',path:path.reverse()}
    }
    for(const [dx,dz] of [[6,0],[-6,0],[0,6],[0,-6]]){
      const x=p.x+dx,z=p.z+dz,key=x+','+z
      if(seen.has(key)||!safe(x,z)||!safe(x-dx/2,z-dz/2))continue
      seen.add(key)
      queue.push({x,z,prev:p})
    }
  }
  return {status:'不可达'}
}

export const metrics={
  indoor:['温度','°C',16,34],humidity:['湿度','%',25,85],lux:['光照',' lx',0,800],watts:['功率',' W',0,1200]
}
export const palette=['#3974d4','#1dadbf','#63bb83','#e9b23c','#d74b32']
export function readings(plan,home,key){
  const [,unit,low,high]=metrics[key]
  const watts={}
  for(const item of plan.furniture)watts[item.roomId]=(watts[item.roomId]||0)+(home.energy?.devices?.[item.id]?.watts||0)
  return plan.rooms.map(r=>{
    const value=key==='watts'?(home.energy?.devices?watts[r.id]||0:null):home.env.rooms?.[r.id]?.[key]
    const index=Math.max(0,Math.min(4,Math.floor((value-low)*5/(high-low))))
    return {id:r.id,name:r.name,text:Number.isFinite(value)?value+unit:'暂无数据',color:Number.isFinite(value)?palette[index]:'#929792'}
  })
}
