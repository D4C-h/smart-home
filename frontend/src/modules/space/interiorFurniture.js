import * as THREE from 'three'
import {RoundedBoxGeometry} from 'three/addons/geometries/RoundedBoxGeometry.js'
import {finish} from './interiorAssets.js'

// All details are local to the same selectable group as the original furniture.
export function furnish(group,item,template,device,window,assets,register,decor,room){
  const {width:w,height:d,icon}=template
  const state=device?.state||{}, on=device?.online&&state.power
  const wood=0xb48b65, linen=0xf7eee0, dark=0x343b40
  const add=(geometry,color,x,y,z,options={})=>{
    const mesh=new THREE.Mesh(geometry,new THREE.MeshStandardMaterial({color,roughness:.78,...options}))
    mesh.position.set(x,y,z)
    mesh.castShadow=mesh.receiveShadow=true
    group.add(mesh)
    register(mesh)
    return mesh
  }
  const box=(a,b,c,color,x,y,z,r=0)=>add(r?new RoundedBoxGeometry(a,b,c,2,r):new THREE.BoxGeometry(a,b,c),color,x,y,z)
  const oak=(...args)=>finish(box(...args),assets.texture('white_oak_veneer'))
  const disk=(r,h,color,y)=>add(new THREE.CylinderGeometry(r,r,h,40),color,0,y,0)
  const place=(type,width,depth,x,y,z)=>assets.place(group,type,width,depth,register,x,y,z)
  if(!['light','cooling','curtain'].includes(icon)){
    const rotated=icon==='bed'&&w>d
    assets.contact(group,(rotated?d:w)*1.65,(rotated?w:d)*1.65,.23)
  }
  if(place(item.type,w,d)){
    if(item.type==='sofa'&&decor){
      for(const side of [-1,1]){
        const pillow=box(w*.23,16,d*.2,side>0?0xc27c46:0xf0dfbb,-w*.12,24,d*.29*side,4.7)
        pillow.rotation.set(-side*.16,side*.18,.3)
      }
    }
    if(item.type==='tvConsole'){
      box(w*.32,1,d*.56,dark,0,25.6,0)
      box(4,5,3,dark,0,28,0)
      box(w*.9,w*.51,1.8,0x15181e,0,29+w*.255,0,.8)
      const screen=box(w*.87,w*.48,.18,on?0x79c6cb:0x26303b,0,29+w*.255,.96)
      screen.material.roughness=.15
      if(on)screen.material.emissive.setHex(0x216c80)
    }
    if(decor&&['table','coffeeTable','sideboard'].includes(item.type)){
      const y={table:37,coffeeTable:21,sideboard:38}[item.type]
      place('vase',5,5,-w*.22,y,0)
      for(let i=0;i<3;i++){
        const stem=add(new THREE.CylinderGeometry(.16,.16,10),0x52603b,-w*.22+i-1,y+16,0)
        stem.rotation.z=(1-i)*.24
        add(new THREE.SphereGeometry(1.7,10,8),[0xe9aa64,linen,0xb66343][i],-w*.22+(i-1)*2,y+21-i,0)
      }
      for(let i=0;i<2;i++)box(10,.9,7,i?linen:0x375850,w*.19,y+.6+i,1).rotation.y=.14*i
    }
    return true
  }
  if(icon==='bed'){
    // The original double bed runs along X, the single bed along Z.
    const a=Math.min(w,d),b=Math.max(w,d)
    if(w>d)group.rotation.y+=Math.PI/2
    oak(a-.4,12,b-5.5,wood,0,8,2.75,2)
    box(a,45,5,0xa9907b,0,23,-b/2+2.8,2)
    for(let i=0;i<6;i++)box(a/6-.25,34,4,0xd7bda0,(i-2.5)*a/6,28,-b/2+5,1.9)
    box(a*.94,9,b-8,linen,0,18,3,4)
    for(const side of (a<50?[0]:[-1,1])){
      const pillow=box(a<50?a*.78:a*.44,9,b*.21,0xfffcf4,side*a*.23,26,-b*.30,4.4)
      pillow.rotation.x=.22
      box(a*.28,9,b*.13,side<0?0xc38b60:0x748c88,side*a*.2,27,-b*.17,4).rotation.x=.4
    }
    // A continuous quilt with a rolled edge, irregular seams and a contrasting runner.
    const quilt=new THREE.PlaneGeometry(1,1,44,40), pos=quilt.attributes.position
    const colors=[]
    for(let i=0;i<pos.count;i++){
      const u=pos.getX(i),v=.5-pos.getY(i)
      const drop=8*Math.pow(Math.abs(2*u),24)+6*Math.pow(v,28)
      const folds=Math.sin(30*u+4*v)*.55+Math.sin(54*u-6*v)*.32+Math.cos(14*v+3*u)*.43
      pos.setXYZ(i,u*a,27+folds-drop+2*Math.exp(-((v-.055)**2)*650),b*(v*.63-.13))
      const c=new THREE.Color(v>.62&&v<.87?0x77938d:v<.09?0xfcf5e7:0xe9daca)
      colors.push(c.r,c.g,c.b)
    }
    quilt.setAttribute('color',new THREE.Float32BufferAttribute(colors,3))
    quilt.computeVertexNormals()
    add(quilt,0xffffff,0,0,0,{side:THREE.DoubleSide,vertexColors:true})
    return true
  }
  if(icon==='curtain'){
    const span=window?.span||w,panel=Math.max(span*.085,span*.5*(1-(state.opening||0)/100))
    box(span,1.4,1.4,0x7d6853,0,109,0,.6)
    for(const side of [-1,1]){
      const geo=new THREE.PlaneGeometry(panel,103,64,10)
      const pos=geo.attributes.position
      for(let i=0;i<pos.count;i++){
        const x=pos.getX(i),v=pos.getY(i)/103
        const wave=2*Math.PI*8*x/panel
        pos.setXYZ(i,x*(1-.05*(v+.5)),pos.getY(i)+Math.sin(wave)*.36,Math.cos(wave)*(1.4-v*.45))
      }
      geo.computeVertexNormals()
      add(geo,0xd0bda6,side*(span-panel)/2,56,0,{side:THREE.DoubleSide})
    }
    return true
  }
  if(icon==='light'){
    const color=state.colorTemp>4500?0xe1f2ff:0xffcd85
    if(!place('pendant',20,20,0,98,0)){
      disk(.42,23,dark,118)
      add(new THREE.CylinderGeometry(4,10,9,32),0xaf8852,0,103,0)
    }
    const bulb=disk(7,.9,on?color:linen,98)
    if(on)bulb.material.emissive.setHex(color)
    return true
  }
  if(icon==='cooling'){
    // Keep the 2D anchor and attach a short mounting bracket to the rear wall.
    const gap=[item.y,room.width-item.x,room.height-item.y,item.x][((item.angle||0)/90%4+4)%4]
    if(gap>6&&gap<=23){
      for(const side of [-1,1])box(1.3,1.8,gap-6,0xb6b8b1,side*w*.32,105,-(gap+6)/2)
    }
    if(gap>23)for(const side of [-1,1])box(.9,20,.9,0x897d6d,side*w*.32,119,-2)
    const body=box(w,15,12,device?.online?0xf9f8f2:0xbfc4c6,0,102,0,2.4)
    body.material.roughness=.34
    box(w*.87,2,1.5,dark,0,98,5.5,.7)
    box(w*.87,1,2.2,0xe3e6e4,0,98,6.2,.45).rotation.x=on ? .8 : 0
    box(5,1,.6,on?0x27dbac:0x8c9697,w*.3,104,6).material.emissive.setHex(on?0x1ac4ae:0)
    if(on)for(const x of [-1,0,1]){
      const curve=new THREE.QuadraticBezierCurve3(new THREE.Vector3(x*8,97,7),new THREE.Vector3(x*10,95,18),new THREE.Vector3(x*11,84,22))
      add(new THREE.TubeGeometry(curve,10,.4,5,false),0x75dafa,0,0,0,{transparent:true,opacity:.5,depthWrite:false})
    }
    return true
  }
  if(icon==='tv'){
    box(w*.44,1.6,d*.84,dark,0,.8,0,.8)
    box(4,10,3,dark,0,6,0,1)
    box(w,40,2,0x151b21,0,29,0,.9)
    const display=box(w-2,38,.3,on?0x4997bf:0x152334,0,29,1.14)
    display.material.roughness=.18
    if(on){
      display.material.emissive.setHex(0x134d69)
      const sun=add(new THREE.CircleGeometry(7,32),0xffd07b,14,34,1.4)
      sun.material.emissive.setHex(0xc16c29)
      for(const side of [-1,1]){
        const hill=add(new THREE.SphereGeometry(1,24,14),side<0?0x2d6871:0x174962,side*w*.17,17,1.5+side*.22)
        hill.scale.set(w*.30,7,.2)
      }
    }
    return true
  }
  if(icon==='fan'){
    disk(w*.42,2,linen,1)
    disk(1.3,42,0x9ca8a7,22)
    const head=new THREE.Group(),rotor=new THREE.Group()
    head.position.y=44
    group.add(head)
    head.add(rotor)
    for(let i=0;i<5;i++){
      const blade=add(new THREE.SphereGeometry(1,12,8),on?0x55aaa4:0x9fafb3,0,0,0)
      const angle=i*2*Math.PI/5
      blade.position.set(5*Math.cos(angle),5*Math.sin(angle),0)
      blade.rotation.z=angle+.32
      blade.scale.set(4.8,2,.65)
      rotor.add(blade)
    }
    for(const radius of [5,8,10])head.add(add(new THREE.TorusGeometry(radius,.35,6,36),linen,0,0,1.5))
    for(let i=0;i<6;i++){
      const bar=box(19,.35,.4,linen,0,0,1.6)
      bar.rotation.z=i*Math.PI/6
      head.add(bar)
    }
    head.add(add(new THREE.SphereGeometry(2.4,14,10),dark,0,0,1.4))
    if(on)group.userData.fan={head,rotor,speed:state.speed||1,swing:state.swing}
    return true
  }
  if(icon==='socket'){
    box(w,3,d,linen,0,1.5,0,1.4)
    for(const x of [-2,2])box(1,.25,3,dark,x,3,0)
    box(3,.25,.75,dark,0,3,-3).material.emissive.setHex(on?0x1df68d:0x783c25)
    return true
  }
  if(icon==='purifier'||icon==='humidifier'){
    const tall=icon==='purifier',h=tall?32:21
    disk(w*.48,h,linen,h/2)
    disk(w*.4,1,dark,h)
    disk(w*.29,1.3,on?0x39b6ae:dark,h+.25)
    if(tall)for(let y=3;y<=16;y+=1.6)disk(w*.49,.55,0x849698,y)
    else{
      disk(w*.49,9,0x8bcbd9,9)
      if(on)for(let i=0;i<4;i++)
        add(new THREE.SphereGeometry(2+i*.55,10,8),0xd6f6ff,Math.sin(i*2),h+4+i*3,0,{transparent:true,opacity:.38-i*.08,depthWrite:false})
    }
    return true
  }
  if(icon==='refrigerator'){
    box(w,88,d,0x85929a,0,44,0,2)
    const start=group.children.length
    for(const [y,height] of [[17,32],[61,54]]){
      const door=box(w-.5,height,4,0xd3dadb,0,y,d/2-1,1.6)
      door.material.metalness=.38
      door.material.roughness=.35
      box(1.2,height*.58,2,0x586673,-w*.36,y,d/2+1.6,.6)
    }
    box(9,12,.6,dark,5,66,d/2+1.1,.3)
    for(let i=0;i<2;i++)box(5-i,1,.4,on?0x8ef0eb:0x858585,5,68-i*3,d/2+1.6)
    if(state.doorOpen){
      const hinge=new THREE.Group()
      hinge.position.set(w/2,0,d/2)
      const panels=group.children.slice(start)
      group.add(hinge)
      for(const panel of panels){panel.position.sub(hinge.position);hinge.add(panel)}
      hinge.rotation.y=1.48
      box(w-4,83,1,on?0xc2e8ef:0x829198,0,44,d/2+.5)
      for(const y of [6,21,34,51,68,85])box(w-3,1.3,4,0xffffff,0,y,d/2+1.5)
      for(const [x,y,tint] of [[-8,57,0xffac54],[0,57,0x82bb84],[7,40,0xffd98e]])box(5,10,4,tint,x,y,d/2+2,1)
    }
    return true
  }
  if(icon==='vacuum'){
    const r=Math.min(w,d)/2
    disk(r,4,dark,2.1)
    disk(r*.97,1.4,0xf5f2ea,4.4)
    disk(r*.9,.4,0xe2e5e3,5.1)
    disk(r*.22,1.6,dark,6).position.z=-r*.35
    disk(r*.19,.5,0xa8bec4,7).position.z=-r*.35
    box(4,.4,1,device?.active?0x26d7aa:0x66757d,0,5.5,r*.42,.2)
    const brush=new THREE.Group()
    brush.position.set(r*.69,.6,r*.67)
    group.add(brush)
    if(device?.active)group.userData.brush=brush
    for(let i=0;i<3;i++){
      const blade=box(6,.5,.5,dark,0,0,0)
      blade.rotation.y=i*Math.PI/3
      brush.add(blade)
    }
    return true
  }
  if(icon==='wardrobe'||icon==='cabinet'||icon==='shelf'){
    const h=icon==='wardrobe'?98:icon==='shelf'?90:item.type==='nightstand'?25:43
    oak(w,h,d,0xf1dcc2,0,h/2,0,1.2)
    if(icon==='shelf'){
      for(let shelf=0;shelf<4;shelf++){
        const y=3+shelf*21
        box(w-4,19,1,0x73563a,0,y+9.5,d/2)
        for(let i=0;i<8;i++){
          const bh=10+(i*7+shelf)%8
          box((w-6)/9,bh,4,[0x597c79,linen,0xa05e41,0xd7b784][(i+shelf)%4],(i-3.5)*(w-5)/8,y+bh/2,d/2)
        }
      }
    }else{
      for(const side of [-1,1]){
        box(w*.48,h-3,1.5,linen,side*w*.248,h/2,d/2,.7)
        box(.9,Math.min(16,h*.25),1.2,0x77583e,side*2,h*.54,d/2+1.1,.4)
      }
      if(decor&&item.type==='nightstand')assets.place(group,'plant',12,12,register,0,h,0,15)
    }
    return true
  }
  return false
}
