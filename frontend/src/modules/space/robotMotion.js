import { computed, shallowRef, watch } from 'vue'
import { home } from '../../shared/home.js'

export function canClearTrail(job) {
  return ['已完成','已归位'].includes(job.status) && !job.routeStale && !job.trailCleared
}

export function canResume(job) {
  return !job.routeStale && ['已暂停','已停止'].includes(job.status)
}

export function robotLabel(job, start='启动清扫') {
  if(job.status==='归位中')return '归位中'
  if(job.status==='清扫中')return '暂停清扫'
  return canResume(job)?'继续清扫':start
}

// Interpolate on each route segment, including corners between two snapshots.
function pose(job, time) {
  const {route}=job
  const returning=job.status==='归位中'
  const speed=returning || job.status==='清扫中' ? job.speed || 0 : 0
  const elapsed=Math.max(0,Math.min(3000,time-(job.motionAt ?? time)))
  const cursor=Math.min(route.length-1,Math.max(0,(job.cursor ?? job.index)+speed*elapsed/1000))
  const index=Math.floor(cursor)
  const a=route[index], b=route[index+1] || a
  const x=a.x+(b.x-a.x)*(cursor-index), y=a.y+(b.y-a.y)*(cursor-index)
  const from=route[index+1]?a:route[index-1] || a
  const angle=Math.atan2(b.y-from.y,b.x-from.x)*180/Math.PI+(returning?180:0)
  return {x,y,index,angle}
}

export function useRobotMotion(props) {
  const time=shallowRef(0)
  const jobs=computed(()=>(props.previewOnly || props.editable)?[]:Object.entries(home.value?.robots || {})
    .filter(([,job])=>job.route?.length && !job.routeStale))
  watch(jobs,(entries,_,onCleanup)=>{
    const received=performance.now()
    const server=home.value?.serverTime ?? Date.now()
    const moving=entries.some(([,job])=>['清扫中','归位中'].includes(job.status))
    let frame
    function update(){
      const elapsed=performance.now()-received
      time.value=server+elapsed
      if(moving && elapsed<3000)frame=requestAnimationFrame(update)
    }
    update()
    onCleanup(()=>cancelAnimationFrame(frame))
  },{immediate:true,flush:'sync'})
  return computed(()=>Object.fromEntries(jobs.value.map(([id,job])=>[id,pose(job,time.value)])))
}
