import assert from 'node:assert/strict'
import {walkMap} from './src/modules/space/walk.js'

const plan={
  rooms:[{id:'a',x:0,y:0,width:150,height:150},{id:'b',x:150,y:0,width:150,height:150}],
  doors:[{id:'door',roomA:'a',roomB:'b',x:150,y:75}],
  walls:[{x1:210,y1:30,x2:270,y2:30}],
  furniture:[{type:'bed',roomId:'a',x:75,y:75,angle:90},{type:'lamp',roomId:'b',x:75,y:75}]
}
const catalog={bed:{width:65,height:26,icon:'bed'},lamp:{width:30,height:30,icon:'light'}}
const map=walkMap(plan,catalog)
const p=map.spawn('a')
assert.ok(map.free(p.x,p.z))
assert.ok(!map.free(75,107)&&map.free(110,75))
assert.ok(!map.free(150,25)&&!map.free(0,75)&&!map.free(240,35))
for(let x=112;x<=220;x++)assert.ok(map.free(x,75))
assert.equal(map.roomAt(220,75).id,'b')
assert.ok(!walkMap({...plan,doors:[]},catalog).free(150,75))
console.log('PASS spawn, rotated furniture, boundaries, partition, door and room crossing')

import {Group,Box3} from 'three'
import {furnish} from './src/modules/space/interiorFurniture.js'
import {layoutDoors} from './src/modules/space/doors.js'
assert.equal(layoutDoors(plan)[0].span,45)
assert.equal(layoutDoors({...plan,doors:[{...plan.doors[0],y:16}]})[0].span,30)
function fridgeDepth(doorOpen){
  const group=new Group()
  furnish(group,{type:'refrigerator'},{icon:'refrigerator',width:35,height:34},
    {state:{doorOpen,power:true},online:true},null,{place(){},contact(){}},()=>{})
  return new Box3().setFromObject(group).max.z
}
assert.ok(fridgeDepth(true)>fridgeDepth(false)+25)
console.log('PASS door widths and fridge hinge')
