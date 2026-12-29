import assert from 'node:assert/strict'
import {Group,Raycaster,Vector3} from 'three'
import {buildInterior} from './src/modules/space/interiorRoom.js'

for (const open of [false,true]) {
  const model=new Group(),windowTargets=[]
  const win={id:'w1',side:'north',x1:0,x2:60,y1:0,y2:0,span:60,open}
  buildInterior({layout:{rooms:[],furniture:[]},devices:[],model,openings:[],
    windows:[win],windowTargets,markEditable(){}})
  model.updateMatrixWorld(true)
  for (const x of [15,45,70]) {
    const ray=new Raycaster(new Vector3(x,75,100),new Vector3(0,0,-1))
    const hit=ray.intersectObjects(windowTargets)[0]
    assert.equal(hit?.object.userData.window.id,x<60?'w1':undefined)
  }
}
console.log('PASS open and closed window hit areas')
