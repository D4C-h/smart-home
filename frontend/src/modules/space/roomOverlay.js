import * as THREE from 'three'

export function roomOverlay(parent,rooms,layer,render){
  const group=new THREE.Group()
  parent.add(group)
  let frame
  function add(geometry,color,x,y,z,opacity=1){
    const material=new THREE.MeshBasicMaterial({color,transparent:true,opacity,depthWrite:false,side:THREE.DoubleSide})
    const mesh=new THREE.Mesh(geometry,material)
    mesh.position.set(x,y,z)
    group.add(mesh)
    return mesh
  }
  for(const row of layer.rows){
    const r=rooms.find(r=>r.id===row.id)
    if(!r)continue
    const x=r.x+r.width/2,z=r.y+r.height/2
    const tile=add(new THREE.PlaneGeometry(r.width,r.height),row.color,x,3,z,.72)
    tile.rotation.x=-Math.PI/2
    if(!layer.kind)continue
    const water=layer.kind==='漏水',fire=layer.kind==='火情'
    const ring=add(new THREE.RingGeometry(17,19,48),row.color,x,6,z)
    ring.rotation.x=-Math.PI/2
    const particles=Array.from({length:24},(_,i)=>add(fire?new THREE.ConeGeometry(6,22,8):new THREE.SphereGeometry(5,8,6),
      fire?(i%2?'#ffcd54':'#f44918'):row.color,x,5,z,.85))
    const path=layer.path
    const lights=[]
    if(layer.linked&&fire){
      for(const point of path||[]){
        if(lights.length>=4)break
        if(lights.some(light=>Math.hypot(light.position.x-point[0],light.position.z-point[1])<80))continue
        const light=new THREE.PointLight(0xa6ffba,1800,75)
        light.position.set(point[0],19,point[1])
        lights.push(light)
        group.add(light)
      }
    }
    if(path?.length){
      const points=path.map(([px,pz])=>new THREE.Vector3(px,8,pz))
      if(points.length>1){
        const line=new THREE.Line(new THREE.BufferGeometry().setFromPoints(points),new THREE.LineBasicMaterial({color:0x034e49}))
        group.add(line)
      }
      for(const [i,p] of points.entries())if(i%2===0||i===points.length-1)
        add(new THREE.SphereGeometry(i===0||i===points.length-1?6:3,10,8),i===0?0x154778:0x00da94,p.x,9,p.z)
    }
    let last=0
    function animate(now){
      frame=requestAnimationFrame(animate)
      if(now-last<50)return
      last=now
      const t=now/1400
      ring.scale.setScalar(1+t%1)
      ring.material.opacity=1-t%1
      particles.forEach((p,i)=>{
        const k=(i/24+t)%1,d=water?30*k:6+i%11
        p.position.set(x+d*Math.cos(i*4),water?5:12+k*55,z+d*Math.sin(i*4))
        p.material.opacity=1-k
        if(water)p.scale.y=.25
      })
      render()
    }
    frame=requestAnimationFrame(animate)
  }
  return ()=>{
    cancelAnimationFrame(frame)
    parent.remove(group)
    group.traverse(o=>{o.geometry?.dispose();o.material?.dispose()})
  }
}
