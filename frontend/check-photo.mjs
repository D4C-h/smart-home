import assert from 'node:assert/strict'
import {photoPlan} from './src/modules/space/photoPlan.js'
import {layoutDoors,layoutWindows} from './src/modules/space/doors.js'
const home={layout:{version:6,rooms:[{id:'one',name:'旧房间'}],
  furniture:[{id:'lamp1',type:'light',roomId:'one'},{id:'shade',type:'curtain',roomId:'one'}]},
  catalog:{light:{width:12,height:12,capabilities:{power:[false,true]}},
    curtain:{capabilities:{opening:[0,100]}},bed:{width:75,height:100,capabilities:{}}}}
const tree=[
  {name:'客厅',box:[0,0,545,1000]},
  {name:'主卧',box:[540,0,1000,570],items:[['bed',800,260,0]]},
  {name:'厨房',box:[550,580,1000,1000],items:[['unknown',750,800,0]]}]
const {plan}=photoPlan(tree,100,1.5,home)
assert.equal(plan.version,6)
const [living,bed,kitchen]=plan.rooms
assert.equal(living.x+living.width,bed.x)
assert.equal(bed.x,kitchen.x)
assert.equal(bed.y+bed.height,kitchen.y)
assert.equal(bed.height+kitchen.height,living.height)
assert.equal(plan.rooms[0].id,'one')
assert.equal(layoutDoors(plan).length,2)
assert.equal(layoutWindows(plan).length,3)
assert.equal(plan.furniture.length,3)
assert.ok(plan.furniture.find(i=>i.id==='shade').windowId)
assert.ok(plan.furniture.some(i=>i.id==='lamp1'))
assert.equal(home.layout.rooms[0].name,'旧房间')
assert.throws(()=>photoPlan([],100,1,home))
assert.throws(()=>photoPlan(['x',45,null,[]],100,1,home))
console.log('PASS photo geometry, device IDs, curtain, invalid replies and original layout')

const open=photoPlan([{name:'客厅',box:[0,0,1000,600]},
  {name:'厨房',box:[850,0,1000,600]},{name:'玄关',box:[0,600,500,1000]},
  {name:'卫生间',box:[500,600,1000,1000]}],20,1,home)
assert.deepEqual(open.plan.rooms.map(r=>r.name),['客厅','玄关','卫生间'])
assert.equal(open.plan.doors.length,2)
