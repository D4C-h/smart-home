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
