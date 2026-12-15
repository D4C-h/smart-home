import {ref} from 'vue'

export const notices=ref([]), toast=ref(null)
let timer, sequence=0
export function notify(text,warn=false){
  const row={text,warn,id:++sequence,time:new Date().toLocaleTimeString(),read:false}
  notices.value=[row,...notices.value.slice(0,49)]
  toast.value=row
  clearTimeout(timer)
  timer=setTimeout(()=>toast.value=null,4500)
}
export function clearNotices(){
  notices.value=[]
  toast.value=null
}
function abnormal(room){
  return room && (room.indoor>=35 || room.indoor<=5 || room.humidity>=90 || room.humidity<15)
}
export function changes(next,old){
  if(old)for(const task of next.timers||[]){
    const prev=old.timers?.find(t=>t.id===task.id)
    if(task.lastAt&&(prev?.lastAt!==task.lastAt||prev?.status!==task.status))
      notify('定时 · '+task.name+' · '+task.result,!['SUCCEEDED','RUNNING'].includes(task.status))
  }
  for(const d of next.devices)
    if(!d.online && old?.devices.find(x=>x.id===d.id)?.online!==false)notify(d.name+' 已离线',true)
  for(const room of next.layout.rooms){
    const env=next.env.rooms?.[room.id]
    if(abnormal(env)&&!abnormal(old?.env.rooms?.[room.id]))
      notify(room.name+' 环境异常 · '+env.indoor+'°C / '+env.humidity+'%',true)
  }
  for(const [id,job] of Object.entries(next.robots)){
    const prev=old?.robots?.[id]
    const name=next.layout.furniture.find(x=>x.id===id)?.name||'扫地机器人'
    if(job.routeStale&&!prev?.routeStale)notify(name+' · '+(job.reason||'路径失效，请重新规划'),true)
    else if(prev && prev.status!==job.status && ['已完成','已归位'].includes(job.status))
      notify(name+(job.status==='已完成'?' 清扫完成':' 归位完成'))
  }
}
