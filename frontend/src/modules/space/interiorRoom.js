import * as THREE from 'three'
import {wallPieces, exteriorWalls} from './doors.js'
import {finish} from './interiorAssets.js'

const normals={north:[0,-1],south:[0,1],west:[-1,0],east:[1,0]}
const paint={sand:0xf2e5d3,sage:0xd9e3da,lilac:0xe4e1dd}
const trim=0xfbf3e7, frame=0x594a40

export function wallScale(side,camera,target,editing,full,focus){
  if(editing)return .18
  if(full)return 1
  const normal=normals[side]
  if(!normal)return .16
  const dx=camera.position.x-target.x,dz=camera.position.z-target.z
  const rear=normal[0]*dx+normal[1]*dz < -Math.hypot(dx,dz)*.12
  return rear?(focus?1:.8):.065
}

export function buildInterior({layout,devices,model,assets,openings,windows,markEditable,windowTargets,decor,night,focus,full,editing}){
  const walls=[],moving=[]
  function box(parent,x,y,z,w,h,d,color,cast=true){
    const mesh=new THREE.Mesh(new THREE.BoxGeometry(w,h,d),new THREE.MeshStandardMaterial({color,roughness:.83}))
    mesh.position.set(x,y,z)
    mesh.castShadow=cast
    mesh.receiveShadow=true
    parent.add(mesh)
    return mesh
  }
  const rooms=layout.rooms.filter(r=>!focus||focus===r.id)
  const outside=exteriorWalls(rooms)
  for(const r of rooms){
    const {x,y,width:w,height:d}=r
    const base=new THREE.Group()
    base.position.set(x+w/2,0,y+d/2)
    model.add(base)
    const tile=/厨|卫|浴|阳台|洗衣/.test(r.name)
    const parquet=/卧|书房/.test(r.name)
    const id=tile?'marble_tiles':parquet?'herringbone_parquet':'wooden_floor_02'
    const size=tile?112:145
    const floor=box(base,0,1,0,w,2,d,tile?0xfafafa:0xfffdfb,false)
    finish(floor,assets.texture(id),w/size,d/size)
    markEditable(floor,'room',r.id)
    box(base,0,-4,0,w+3,8,d+3,0x927c69,false)
    assets.contact(base,w*1.72,d*1.8,-8.2,.46)
    if(decor&&!editing){
      const sofa=layout.furniture.find(i=>i.roomId===r.id&&['bed','sofa','singleBed'].includes(i.type))
      if(sofa){
        const rw=Math.min(w-10,sofa.type==='sofa'?150:120),rd=Math.min(d-10,115)
        const cx=THREE.MathUtils.clamp(sofa.x+(sofa.type==='sofa'?30:0),rw/2+4,w-rw/2-4)
        const cz=THREE.MathUtils.clamp(sofa.y,rd/2+4,d-rd/2-4)
        const rug=box(base,cx-w/2,2.1,cz-d/2,rw,.18,rd,0xffffff,false)
        rug.material.color.setRGB(1.42,.97,.52)
        finish(rug,assets.texture('rough_linen'),3,3)
        for(const side of [-1,1])for(const offset of [4,6.5]){
          box(base,cx-w/2,2.21,cz-d/2+side*(rd/2-offset),rw,.04,offset===4?1.4:.55,0x697b75,false)
        }
      }
    }
    // Outer segments are rendered separately, leaving shared room edges only once.
    walls.push(...wallPieces([{x1:x,y1:y,x2:x+w,y2:y},{x1:x,y1:y,x2:x,y2:y+d}],outside))
  }
  for(const [wallIndex,wall] of (layout.walls||[]).entries()){
    const x=(wall.x1+wall.x2)/2,y=(wall.y1+wall.y2)/2
    if(!focus||rooms.some(r=>x>=r.x&&x<=r.x+r.width&&y>=r.y&&y<=r.y+r.height))walls.push({...wall,wallIndex})
  }
  function section(edge){
    const group=new THREE.Group()
    const dx=edge.x2-edge.x1,dz=edge.y2-edge.y1
    group.position.set((edge.x1+edge.x2)/2,2,(edge.y1+edge.y2)/2)
    group.rotation.y=-Math.atan2(dz,dx)
    model.add(group)
    const side=edge.side||outside.find(o=>o.vertical===(dx===0)&&
      Math.abs(o.fixed-(o.vertical?group.position.x:group.position.z))<.01&&
      (o.vertical?group.position.z:group.position.x)>=o.start&&(o.vertical?group.position.z:group.position.x)<=o.end)?.side
    moving.push({group,side})
    return group
  }
  const height=130
  const decorated=new Set()
  for(const wall of wallPieces([...walls,...outside],[...openings,...windows])){
    const g=section(wall),w=Math.hypot(wall.x2-wall.x1,wall.y2-wall.y1),d=wall.thickness||5
    const tone=rooms.find(r=>r.id===wall.roomId)?.tone
    const body=box(g,0,65,0,w,height,d,paint[tone]||0xeee7db)
    if(wall.wallIndex!==undefined)markEditable(body,'wall',wall.wallIndex)
    box(g,0,130,0,w+.2,1.6,d+.65,trim)
    box(g,0,3,0,w,6,d+1.3,0xbda891,false)
    box(g,0,126,0,w,3,d+1.1,trim,false)
    if(decor&&!editing&&wall.side&&w>102&&!decorated.has(wall.roomId)){
      decorated.add(wall.roomId)
      const sign=['west','north'].includes(wall.side)?1:-1
      const art=new THREE.Group()
      g.add(art)
      art.position.set(0,66,sign*(d/2+.5))
      if(sign<0)art.rotation.y=Math.PI
      for(const i of [-1,1]){
        box(art,16*i,0,0,27,37,1,frame,false)
        box(art,16*i,0,.62,25,35,.4,trim,false)
        const disc=new THREE.Mesh(new THREE.CircleGeometry(8,28),new THREE.MeshStandardMaterial({color:i<0?0xc47851:0x56817c}))
        disc.position.set(16*i,4*i,.9)
        art.add(disc)
        box(art,16*i,-8*i,.95,18,3,.18,0xc3a372,false)
      }
      moving.at(-1).art=art
    }
  }
  const plants=new Set()
  let daylight=0
  for(const win of windows){
    if(focus&&win.roomId!==focus)continue
    const g=section(win),w=win.span
    const curtain=layout.furniture.find(i=>i.windowId===win.id)
    if(curtain&&!night&&daylight<3){
      const open=devices.find(d=>d.id===curtain.id)?.state.opening||0
      const sunbeam=new THREE.PointLight(0xffefd7,open*62,148)
      const [x,z]=normals[win.side]
      sunbeam.position.set(win.x-x*10,66,win.y-z*10)
      model.add(sunbeam)
      daylight++
    }
    box(g,0,17,0,w,34,5,0xede4d6)
    box(g,0,121,0,w,18,5,0xede4d6)
    box(g,0,34,0,w+3,2,7,trim)
    const glass=box(g,win.open ? -w/4 : 0,73,0,win.open ? w/2 : w,77,1,night?0x305276:0x99ccde,false)
    Object.assign(glass.material,{transparent:true,opacity:.48,roughness:.14,depthWrite:false})
    glass.material.emissive.setHex(night?0x102749:0x426077)
    for(const x of [1-w/2,0,w/2-1])box(g,x,73,0,1.6,78,3,frame,false)
    for(const y of [35,94,111])box(g,0,y,0,w,1.7,3,frame,false)
    if(decor&&!editing&&w>=40&&!plants.has(win.roomId)&&!layout.furniture.some(i=>i.windowId===win.id||i.roomId===win.roomId&&i.type==='curtain')){
      const sign=['west','north'].includes(win.side)?1:-1
      plants.add(win.roomId)
      box(g,0,34,sign*4,w+3,2,12,trim)
      assets.place(g,'plant',12,12,mesh=>{mesh.castShadow=false},w*.29,35,sign*6,13)
    }
    markEditable(glass,'window',win.id)
    glass.userData.window=win
    windowTargets.push(glass)
    // Keep the open half clickable after the glass slides aside.
    if(win.open && !editing){
      const opening=box(g,w/4,73,0,w/2,77,1,0xffffff,false)
      opening.visible=false
      opening.userData.window=win
      windowTargets.push(opening)
    }
  }
  for(const door of openings){
    const w=Math.hypot(door.x2-door.x1,door.y2-door.y1)
    if(focus&&!rooms.some(r=>door.x>=r.x&&door.x<=r.x+r.width&&door.y>=r.y&&door.y<=r.y+r.height))continue
    const g=section(door)
    const threshold=box(g,0,.4,0,w,.7,8,0xb6916a,false)
    markEditable(threshold,door.entrance?'entrance':'door',door.entrance?'entrance':door.id)
    for(const x of [-1,1])box(g,x*(w/2-1),50,0,2,100,7,0x9d7151)
    if(full&&!editing){
      box(g,0,100,0,w,3,7,0x9d7151)
      box(g,0,116,0,w,29,5,0xede4d6)
    }
  }
  return (camera,target)=>{
    for(const {group,side,art} of moving){
      const scale=wallScale(side,camera,target,editing,full,focus)
      group.scale.y=scale
      if(art)art.visible=scale>.5
    }
  }
}
