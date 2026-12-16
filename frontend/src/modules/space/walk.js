import {layoutDoors,wallPieces} from './doors.js'

const radius=9
function distance(x,z,w){
  const dx=w.x2-w.x1,dz=w.y2-w.y1
  const t=Math.max(0,Math.min(1,((x-w.x1)*dx+(z-w.y1)*dz)/(dx*dx+dz*dz||1)))
  return Math.hypot(x-w.x1-t*dx,z-w.y1-t*dz)
}
export function walkMap(plan,catalog){
  const borders=plan.rooms.flatMap(({x,y,width:w,height:h})=>[
    {x1:x,y1:y,x2:x+w,y2:y},{x1:x,y1:y+h,x2:x+w,y2:y+h},
    {x1:x,y1:y,x2:x,y2:y+h},{x1:x+w,y1:y,x2:x+w,y2:y+h}
  ])
  const doors=layoutDoors(plan)
  const walls=wallPieces([...borders,...(plan.walls||[])],doors)
  const roomAt=(x,z)=>plan.rooms.find(r=>x>=r.x&&x<=r.x+r.width&&z>=r.y&&z<=r.y+r.height)
  const blocks=plan.furniture.flatMap(i=>{
    const t=catalog[i.type],r=plan.rooms.find(room=>room.id===i.roomId)
    if(!r||!t||['vacuum','light','curtain','cooling','socket'].includes(t.icon))return []
    const a=(i.angle||0)*Math.PI/180,c=Math.cos(a),s=Math.sin(a)
    return [(x,z)=>{
      const dx=x-r.x-i.x,dz=z-r.y-i.y
      return Math.abs(dx*c+dz*s)<t.width/2+radius&&Math.abs(dz*c-dx*s)<t.height/2+radius
    }]
  })
  const free=(x,z)=>roomAt(x,z)&&!walls.some(w=>distance(x,z,w)<radius+(w.thickness||5)/2)&&!blocks.some(b=>b(x,z))
  function spawn(id){
    for(const r of plan.rooms.filter(r=>!id||id===r.id)){
      const cx=r.x+r.width/2,cz=r.y+r.height/2
      if(free(cx,cz))return {x:cx,z:cz}
      for(let dist=12;dist<96;dist+=8)for(let k=0;k<16;k++){
        const x=cx+Math.sin(k*Math.PI/8)*dist,z=cz+Math.cos(k*Math.PI/8)*dist
        if(roomAt(x,z)===r&&free(x,z))return {x,z}
      }
      for(let z=r.y+13;z<r.y+r.height;z+=Math.max(6,r.height/80))
        for(let x=r.x+13;x<r.x+r.width;x+=Math.max(6,r.width/80))
          if(free(x,z))return {x,z}
    }
  }
  return {roomAt,free,spawn}
}

export function startWalk({camera,host,origin,map,point,frame,leave,paused,interact}){
  const room=map.roomAt(point.x,point.z)
  const dx=point.x-room.x-room.width/2,dz=point.z-room.y-room.height/2
  let yaw=dx||dz?Math.atan2(dx,dz):Math.PI/2
  let dirty=true,checked=0,pitch=-.32,last=performance.now(),raf,locked=false
  const keys=new Set(),events=new AbortController()
  function listen(el,name,fn){el.addEventListener(name,fn,{signal:events.signal})}
  listen(window,'keydown',e=>{
    if(paused()){
      if(e.code==='Escape'){e.preventDefault();interact()}
      return
    }
    if(e.code==='Escape')leave()
    else if(e.code==='KeyE'&&!e.repeat&&interact()){
      keys.clear()
      locked=false
      if(document.pointerLockElement===host)document.exitPointerLock()
    }
    else if(['KeyW','KeyA','KeyS','KeyD'].includes(e.code)){keys.add(e.code);e.preventDefault()}
  })
  listen(window,'keyup',e=>keys.delete(e.code))
  listen(window,'blur',()=>keys.clear())
  listen(document,'pointerlockchange',()=>{
    if(document.pointerLockElement===host)locked=true
    else if(locked)leave()
  })
  listen(host,'mousemove',e=>{
    if(paused()||(!locked&&!e.buttons))return
    dirty=true
    yaw-=e.movementX*.003
    pitch=Math.max(-1.35,Math.min(1.35,pitch-e.movementY*.003))
  })
  listen(host,'click',()=>!paused()&&host.requestPointerLock?.()?.catch(()=>{}))
  camera.fov=72
  camera.updateProjectionMatrix()
  function step(now){
    const forward=keys.has('KeyW')-keys.has('KeyS'),right=keys.has('KeyD')-keys.has('KeyA')
    const pace=Math.min(.05,(now-last)/1000)*78/Math.max(1,Math.hypot(forward,right))
    last=now
    if(!dirty&&!keys.size){
      if(now-checked>400){checked=now;frame(point,map.roomAt(point.x,point.z),false)}
      raf=requestAnimationFrame(step)
      return
    }
    dirty=false
    const x=point.x+pace*(right*Math.cos(yaw)-forward*Math.sin(yaw))
    const z=point.z-pace*(forward*Math.cos(yaw)+right*Math.sin(yaw))
    if(map.free(x,point.z))point.x=x
    if(map.free(point.x,z))point.z=z
    camera.position.set(point.x+origin.x,82,point.z+origin.z)
    camera.rotation.set(pitch,yaw,0,'YXZ')
    frame(point,map.roomAt(point.x,point.z))
    raf=requestAnimationFrame(step)
  }
  raf=requestAnimationFrame(step)
  return ()=>{
    events.abort()
    cancelAnimationFrame(raf)
    if(document.pointerLockElement===host)document.exitPointerLock()
    camera.fov=42
    camera.updateProjectionMatrix()
  }
}
