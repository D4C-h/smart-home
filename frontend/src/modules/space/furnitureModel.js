// All model sizes are expressed in plan units. The room floor top is at y=2.
export const floorLevel = 2
const ceiling = 132

export function furnitureParts(template,device,windowSpan) {
  const {width:w,height:d,icon}=template
  const darkBase=0x354858
  const wood=0x996c50
  const parts=[]
  const box=(width,height,depth,color,x,y,z)=>parts.push({kind:'box',size:[width,height,depth],color,x,y,z})
  const cylinder=(top,bottom,height,color,y,segments=16)=>{
    const diameter=2*Math.max(top,bottom)
    parts.push({kind:'cylinder',size:[diameter,height,diameter],geometry:[top,bottom,height,segments],color,x:0,y,z:0})
  }
  const state=device?.state||{}
  const on=device?.online && state.power
  const soft=(...args)=>{box(...args);parts.at(-1).rounded=true}
  switch(icon){
    case 'tv':
      box(w*.4,2,d,darkBase,0,1,0)
      box(4,9,3,darkBase,0,6,0)
      box(w,40,2,darkBase,0,29,0)
      box(w*.95,37,1,on?0x59bad1:0x18202d,0,29,1)
      break
    case 'fan':
      cylinder(w*.44,w*.45,3,darkBase,1.5)
      cylinder(1,1,43,0x899aa3,22)
      box(w,22,6,on?0x6ab5b8:0x818e95,0,44,0)
      break
    case 'socket':
      box(w,3,d,0xf6f1e9,0,1.5,0)
      for(const x of [-2,2])box(1,.4,3,darkBase,x,3,0)
      break
    case 'purifier':
    case 'humidifier': {
      const h=icon==='purifier'?32:21
      cylinder(w*.45,w*.48,h,0xd7e3ed,h/2)
      cylinder(w*.33,w*.33,1,on?0x47c9a8:darkBase,h)
      break
    }
    case 'sofa':
      soft(w,6,d,0x32565b,0,5,0)
      for(const row of [-1,0,1]){
        soft(w*.78,6,d*.266,0x78aaa4,w*.08,10,row*d*.27)
        soft(w*.2,18,d*.267,0x4a817e,-w*.39,13,row*d*.27)
      }
      for(const side of [-1,1]){
        soft(w,13,d*.09,0x528883,0,10,side*d*.45)
        soft(w*.16,10,d*.17,side>0?0xf0af6c:0xffe6c6,-w*.19,16,side*d*.30)
      }
      break
    case 'bed':
      box(w,6,d,wood,0,3,0)
      soft(w,21,d*.065,0x514b49,0,11,-d*.46)
      soft(w*.97,6,d*.91,0xfff6e8,0,8,d*.02)
      soft(w*.99,4,d*.62,0x7292ad,0,12,d*.18)
      soft(w,2,d*.11,0xf5dfc2,0,14,-d*.06)
      box(w,1,d*.14,0x395875,0,14,d*.35)
      for(const side of [-1,1])soft(w*.38,5,d*.19,0xfff8ea,side*w*.23,13,-d*.29)
      break
    case 'table':
      for(const x of [-1,1])for(const z of [-1,1])box(3,16,3,0x404952,x*w*.39,8,z*d*.38)
      soft(w,4,d,0xd3a576,0,18,0)
      box(w*.23,.45,d*.96,0x567b79,0,20.32,0)
      cylinder(4,2,6,0xfff2d6,23)
      break
    case 'chair':
      for(const x of [-1,1])for(const z of [-1,1])box(2,10,2,wood,x*w*.36,5,z*d*.36)
      soft(w,4,d,0xdb985a,0,11,0)
      for(const x of [-1,1])box(2,13,2,wood,x*w*.36,17,-d*.43)
      soft(w,8,4,0xe3aa71,0,22,-d*.43)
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
      box(w*.36,1,d*.55,0x263244,0,12.5,0)
      box(4,5,3,0x263244,0,15,0)
      soft(w*.9,21,3,0x192331,0,26,0)
      box(w*.84,18,.5,on?0x55c5df:0x314158,0,26,1.6)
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
      for(const side of [-1,1])for(let i=0;i<6;i++)
        box(panel/6,windowSpan?18:96,i%2?4:3,i%2?0x849ab5:0xb1c3d6,side*(span/2-(i+.5)*panel/6),windowSpan?12:60,0)
      break
    }
    case 'cooling':
      soft(w,12,d*.45,device?.online?0xe4e9e6:0xada6a2,0,105,0)
      box(w*.15,1.6,1,on?0x22e7bf:0x899aa3,w*.31,107,d*.23)
      box(w*.83,2,2,on?0x4cafa9:0x7b8882,0,102,d*.22)
      break
    case 'vacuum':
      cylinder(w/2,w/2,4,0x526862,2,24)
      cylinder(w*.48,w*.48,1,0xf1f4f6,4.4,24)
      cylinder(w*.16,w*.16,2,0x354858,5.6,20)
      box(w*.21,.6,1.5,device?.active?0x19ddab:0xe49352,0,5,w*.29)
      break
    case 'refrigerator':
      soft(w,35,d,0x778893,0,17.5,0)
      soft(w*.98,20,3,0xdbe6ee,0,10.5,d*.46)
      soft(w*.98,13,3,0xb6c8d6,0,28,d*.46)
      box(w*.25,4,1,0x274551,w*.2,27,d*.5+1)
      box(w*.9,1,1,0x789597,0,21,d/2)
      for(const height of [14,25])box(2,5,2,0x637c81,-w*.31,height,d/2)
      break
    default:
      box(w,14,d,device?0x799c8d:wood,0,7,0)
  }
  return parts
}
