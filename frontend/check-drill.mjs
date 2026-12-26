import assert from 'node:assert/strict'
import {drillRoute,readings} from './src/modules/space/drill.js'

const rooms=['a','b','c'].map((id,i)=>({id,x:i*120,y:0,width:120,height:120}))
const doors=[{roomA:'a',roomB:'b',x:120,y:60,width:45},{roomA:'b',roomB:'c',x:240,y:60,width:45}]
const plan={rooms,doors,furniture:[],entrance:{roomId:'a',side:'west',offset:60}}
assert.equal(drillRoute(plan,{},'c','b').status,'可达')
assert.equal(drillRoute(plan,{},'b','c').status,'不可达')
assert.equal(drillRoute({...plan,doors:[]},{},'c','b').status,'不可达')
assert.equal(drillRoute({...plan,entrance:null},{},'c','b').status,'无入户门')
assert.equal(drillRoute(plan,{},'b','b').status,'未设置起点')
const home={env:{rooms:{a:{indoor:20},b:{indoor:35}}},energy:{devices:{d:{watts:110}}}}
const temp=readings(plan,home,'indoor')
assert.notEqual(temp[0].color,temp[1].color)
assert.equal(temp[2].text,'暂无数据')
plan.furniture.push({id:'d',roomId:'a'})
assert.equal(readings(plan,home,'watts')[0].text,'110 W')
console.log('PASS simulated route, hazard, disconnected rooms, missing entrance, heat and power')
