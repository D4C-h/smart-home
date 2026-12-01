// All model sizes are expressed in plan units. The room floor top is at y=2.
export const floorLevel = 2
const ceiling = 132

export function furnitureParts(template,device,windowSpan) {
  const {width:w,height:d,icon}=template
  const wood=0xa78265
  const parts=[]
  const box=(width,height,depth,color,x,y,z)=>parts.push({kind:'box',size:[width,height,depth],color,x,y,z})
  const cylinder=(top,bottom,height,color,y,segments=16)=>{
    const diameter=2*Math.max(top,bottom)
    parts.push({kind:'cylinder',size:[diameter,height,diameter],geometry:[top,bottom,height,segments],color,x:0,y,z:0})
  }
  const state=device?.state||{}
  switch(icon){
    case 'sofa':
      box(w,6,d,wood,0,4,0)
      box(w*.82,6,d*.92,0x95ad99,1,9,0)
      box(w*.16,18,d,0x698774,-w*.42,10,0)
      for(const side of [-1,1])box(w,11,d*.09,0x789382,0,8,side*d*.46)
      break
    case 'bed':
      box(w,6,d,wood,0,3,0)
      box(w*.97,5,d*.96,0xf7eee1,0,8,0)
      box(w*.99,2,d*.62,0x839ca9,0,11,d*.18)
      for(const side of [-1,1])box(w*.36,3,d*.19,0xe8e2cd,side*w*.23,12,-d*.32)
      break
    case 'table':
      for(const x of [-1,1])for(const z of [-1,1])box(4,16,4,wood,x*w*.39,8,z*d*.38)
      box(w,4,d,0xc39d72,0,18,0)
      break
    case 'chair':
      for(const x of [-1,1])for(const z of [-1,1])box(3,10,3,wood,x*w*.36,5,z*d*.36)
      box(w,3,d,wood,0,11,0)
      box(w,12,3,0x829e8c,0,17,-d*.43)
      break
    case 'cabinet':
    case 'wardrobe': {
      const height=icon==='wardrobe'?34:17
      box(w,height,d,wood,0,height/2,0)
      for(const side of [-1,1])box(w*.44,height*.82,1,0xcab597,side*w*.24,height/2,d/2)
      break
    }
    case 'shelf':
      for(const side of [-1,1])box(2,34,d,wood,side*(w-2)/2,17,0)
      for(const height of [2,12,22,32])box(w,2,d,wood,0,height,0)
      break
    case 'screen':
      box(w,12,d,wood,0,6,0)
      box(w*.8,16,2,0x42545a,0,22,-d*.15)
      break
    case 'plant':
      cylinder(w*.28,w*.21,11,0xa87a61,5.5,12)
      parts.push({kind:'sphere',size:[w*.76,w*.76,w*.76],geometry:[w*.38,10,8],color:0x6a9375,x:0,y:17,z:0})
      break
    case 'sink':
    case 'bath': {
      const height=icon==='bath'?10:22
      box(w,height,d,0xe5e7db,0,height/2,0)
      box(w*.79,1,d*.72,0xa0b9bd,0,height+.5,0)
      break
    }
    case 'light': {
      const lit=device?.online && state.power
      const tint=state.colorTemp>4500?0xe5f2ff:0xffcb75
      cylinder(1,1,13,0x788681,ceiling-6.5)
      cylinder(w*.23,w*.43,6,lit?tint:0x82938b,ceiling-16,14)
      if(lit)parts.push({kind:'glow',geometry:[w*(.52+(state.brightness||0)/160),24],color:tint,x:0,y:.4,z:0})
      break
    }
    case 'curtain': {
      const span=windowSpan??w
      const panel=Math.max(span*.09,span*.5*(1-(state.opening||0)/100))
      box(span,2,3,wood,0,windowSpan?22:109,0)
      for(const side of [-1,1])box(panel,windowSpan?18:96,4,0x9daec7,side*(span-panel)/2,windowSpan?12:60,0)
      break
    }
    case 'cooling':
      box(w,12,d*.45,device?.online?0xe4e9e6:0xada6a2,0,105,0)
      box(w*.83,2,2,state.power?0x4cafa9:0x7b8882,0,102,d*.22)
      break
    case 'vacuum':
      cylinder(w/2,w/2,4,0x526862,2,24)
      cylinder(w*.14,w*.14,2,0xa7cec0,5,12)
      break
    case 'refrigerator':
      box(w,31,d,0xd4e1e2,0,15.5,0)
      box(w*.9,1,1,0x789597,0,21,d/2)
      for(const height of [14,25])box(2,5,2,0x637c81,-w*.31,height,d/2)
      break
    default:
      box(w,14,d,device?0x799c8d:wood,0,7,0)
  }
  return parts
}
