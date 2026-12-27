import * as THREE from 'three'
import {GLTFLoader} from 'three/addons/loaders/GLTFLoader.js'

// Height in plan units (2 cm). Width and depth always come from the saved plan.
const models={
  sofa:['sofa_02',39,90], armchair:['modern_arm_chair_01',42],
  diningChair:['dining_chair_02',46], table:['dining_table',37],
  coffeeTable:['modern_coffee_table_01',21,90], sideTable:['modern_coffee_table_01',25,90],
  plant:['potted_plant_02',32], sideboard:['modern_wooden_cabinet',38],
  tvConsole:['modern_wooden_cabinet',25], shoeCabinet:['modern_wooden_cabinet',42],
  vase:['ceramic_vase_03',13], pendant:['modern_ceiling_lamp_01',32]
}
const root=(import.meta.env?.BASE_URL||'/')+'interior/'

function release(source){
  source.traverse(mesh=>{
    mesh.geometry?.dispose()
    if(!mesh.material)return
    for(const prop of Object.values(mesh.material))if(prop?.isTexture){
      prop.dispose()
      prop.image?.close?.()
    }
    mesh.material.dispose()
  })
}

export function interiorAssets(redraw){
  const loader=new GLTFLoader(), sources=new Map(), maps=new Map()
  let disposed=false,frame
  function ready(){
    if(disposed||frame)return
    frame=requestAnimationFrame(()=>{frame=null;redraw()})
  }
  function texture(id){
    if(maps.has(id))return maps.get(id)
    const map=new THREE.TextureLoader().load(root+id+'.jpg',ready,undefined,()=>{
      maps.set(id,null)
      map.dispose()
      ready()
    })
    map.colorSpace=THREE.SRGBColorSpace
    map.wrapS=map.wrapT=THREE.RepeatWrapping
    map.anisotropy=4
    maps.set(id,map)
    return map
  }
  function place(parent,type,w,d,register,x=0,y=0,z=0,height){
    if(!Object.hasOwn(models,type))return false
    const [name,h,rotation=0]=models[type]
    if(!sources.has(name)){
      sources.set(name,null)
      loader.load(root+name+'.glb',({scene})=>{
        if(disposed)return release(scene)
        scene.rotation.y=THREE.MathUtils.degToRad(rotation)
        const box=new THREE.Box3().setFromObject(scene,true)
        const size=box.getSize(new THREE.Vector3())
        if(Math.min(size.x,size.y,size.z)<=0)return release(scene)
        const center=box.getCenter(new THREE.Vector3())
        scene.position.set(-center.x,-box.min.y,-center.z)
        sources.set(name,{scene,size})
        ready()
      },undefined,()=>console.warn('家具资源不可用，使用基础模型',name))
    }
    const source=sources.get(name)
    if(!source)return false
    const group=new THREE.Group(), size=source.size
    group.position.set(x,y,z)
    group.scale.set(w/size.x,(height??h)/size.y,d/size.z)
    group.add(source.scene.clone())
    group.traverse(mesh=>{
      if(!mesh.isMesh)return
      mesh.userData.sharedGeometry=true
      mesh.material=mesh.material.clone()
      if(type==='table'){
        for(const tex of [mesh.material.map,mesh.material.normalMap,mesh.material.roughnessMap]){
          if(tex)tex.anisotropy=8
        }
      }
      if(type==='sofa')mesh.material.color.setRGB(2.4,5.6,5.3)
      mesh.castShadow=mesh.receiveShadow=true
      register(mesh)
    })
    parent.add(group)
    return true
  }
  const canvas=document.createElement('canvas')
  canvas.width=canvas.height=128
  const ctx=canvas.getContext('2d')
  const grad=ctx.createRadialGradient(64,64,0,64,64,64)
  grad.addColorStop(0,'#372417bb')
  grad.addColorStop(.52,'#37241770')
  grad.addColorStop(1,'#37241700')
  ctx.fillStyle=grad
  ctx.fillRect(0,0,128,128)
  const shadow=new THREE.CanvasTexture(canvas)
  function contact(parent,w,d,y=.12,opacity=.56){
    const plane=new THREE.Mesh(new THREE.PlaneGeometry(w,d),new THREE.MeshBasicMaterial({
      map:shadow,transparent:true,opacity,depthWrite:false
    }))
    plane.rotation.x=-Math.PI/2
    plane.position.y=y
    parent.add(plane)
  }
  return {place,texture,contact,dispose(){
    disposed=true
    cancelAnimationFrame(frame)
    for(const source of sources.values())if(source)release(source.scene)
    for(const map of maps.values())map?.dispose()
    shadow.dispose()
  }}
}

// Store tiling on the individual mesh, so rooms share a single texture.
export function finish(mesh,map,u=1,v=1){
  if(!map)return mesh
  mesh.material.map=map
  const uv=mesh.geometry.attributes.uv
  for(let i=0;i<uv.count;i++)uv.setXY(i,uv.getX(i)*u,uv.getY(i)*v)
  return mesh
}
