<script setup>
import {onMounted,ref,shallowRef} from 'vue'
import {api,home} from '../../shared/home.js'
import {photoPlan} from './photoPlan.js'
import {layoutDoors,layoutWindows} from './doors.js'
import PlanDrawing from './PlanDrawing.vue'

const emit=defineEmits(['close','apply'])
const dialog=ref(),area=ref(100),source=ref(''),busy=ref(false),message=ref('')
const result=shallowRef(null)
let detections,aspect,blob
onMounted(()=>dialog.value.showModal())

async function choose(event){
  const file=event.target.files[0]
  if(!file)return
  event.target.value=''
  source.value=message.value=''
  detections=result.value=blob=null
  busy.value=true
  try{
    if(!['image/jpeg','image/png','image/webp'].includes(file.type)||file.size>12*1024*1024)
      throw Error('请选择 12 MB 以内的 JPG、PNG 或 WebP 图片')
    const image=await createImageBitmap(file)
    aspect=image.width/image.height
    const scale=Math.min(1,1536/Math.max(image.width,image.height))
    const canvas=document.createElement('canvas')
    canvas.width=Math.max(1,Math.round(image.width*scale))
    canvas.height=Math.max(1,Math.round(image.height*scale))
    const ctx=canvas.getContext('2d')
    ctx.fillStyle='white'
    ctx.fillRect(0,0,canvas.width,canvas.height)
    ctx.drawImage(image,0,0,canvas.width,canvas.height)
    image.close()
    for(const quality of [.91,.78,.56]){
      blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/jpeg',quality))
      if(blob&&blob.size<=950000)break
    }
    if(!blob||blob.size>950000)throw Error('图片过大，请裁剪后重试')
    source.value=canvas.toDataURL('image/jpeg',.78)
  }catch(e){message.value=e.name==='Error'?e.message:'图片读取失败，请更换文件'}
  finally{busy.value=false}
}
function rebuild(){
  result.value=null
  message.value=''
  if(!detections)return
  if(!(area.value>=20&&area.value<=600)){message.value='请输入 20 至 600 平方米的面积';return}
  try{result.value=photoPlan(detections,area.value,aspect,home.value)}
  catch(e){message.value=e.message}
}
async function recognize(){
  busy.value=true
  message.value=''
  result.value=detections=null
  try{
    const body=new FormData()
    body.append('image',blob,'plan.jpg')
    detections=await api('/ai/floorplan','POST',body)
    rebuild()
  }catch(e){message.value=e.message}
  finally{busy.value=false}
}
</script>
<template>
  <dialog ref="dialog" class="live photo" aria-label="图片导入户型" @cancel.prevent="emit('close')" @keydown.stop>
    <header><h2>从图片生成户型</h2><button @click="emit('close')">关闭</button></header>
    <div class="compare">
      <section>
        <h3>原始图纸</h3>
        <label class="paper upload">
          <img v-if="source" :src="source" alt="上传的户型图">
          <span v-else>＋ 选择户型图</span>
          <input type="file" accept="image/png,image/jpeg,image/webp" :disabled="busy" @change="choose">
        </label>
        <p>{{source?'点击图片可更换':'JPG、PNG 或 WebP · 最大 12 MB'}}</p>
      </section>
      <section>
        <h3>布局预览</h3>
        <div class="paper">
          <PlanDrawing v-if="result" v-bind="result.plan" preview-only :viewport="result.viewport"
            :openings="layoutDoors(result.plan)" :windows="layoutWindows(result.plan)" :overlap-ids="new Set()"/>
          <span v-else-if="busy" role="status">正在处理图纸，请稍候…</span>
          <span v-else>识别后可调整面积</span>
        </div>
        <p v-if="result">{{result.plan.rooms.map(r=>r.name).join(" · ")}}<br>{{result.plan.rooms.length}} 个房间 · {{result.plan.furniture.length}} 件物品 · 约 {{result.area}} ㎡
          <span v-if="result.skipped"> · 空间不足，略过 {{result.skipped}} 件家具</span></p>
      </section>
    </div>
    <p>点击识别会将压缩图片发送到百炼 DeepSeek。请先裁去地址、姓名等隐私信息。</p>
    <p v-if="result">房间按矩形近似，门窗自动布置。保存布局后会替换原户型和普通家具，保留并重新安置 {{result.retained}} 台设备，请核对房间与场景。</p>
    <p v-if="message" role="alert">{{message}}</p>
    <footer>
      <label>参考面积（㎡）<input type="number" v-model.number="area" min="20" max="600" @input="result=null" @change="rebuild"></label>
      <button :disabled="busy||!source||!(area>=20&&area<=600)" @click="recognize">{{detections?'重新识别':'开始识别'}}</button>
      <button class="primary-button" :disabled="!result||busy" @click="emit('apply',result.plan)">导入为草稿</button>
    </footer>
  </dialog>
</template>
<style scoped>
.photo{width:min(980px,94vw);padding:24px;border:0;border-radius:12px;color:inherit;max-height:92dvh;overflow:auto}
.photo::backdrop{background:#15231db0}
header,footer,.compare{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
header,footer{justify-content:space-between}
.compare{margin:18px 0;align-items:flex-start}
section{flex:1 1 310px;min-width:0}
.paper{position:relative;display:grid;place-items:center;height:clamp(200px,38vh,385px);background:#f6f5f0;color:var(--muted);margin:8px 0;overflow:hidden;border-radius:8px}
.upload{cursor:pointer;border:1px dashed #abaea4}
.upload input,.paper img,.paper :deep(svg.plan-drawing){position:absolute;inset:0;width:100%;height:100%;object-fit:contain}
.upload input{opacity:0;cursor:pointer}
.upload:focus-within{outline:2px solid var(--accent)}
.paper :deep(svg){pointer-events:none}
footer{padding-top:16px;margin-top:16px;border-top:1px solid var(--line)}
footer label{margin-right:auto;grid-template-columns:auto 90px;align-items:center}
.photo [role=alert]{color:#a03920}
</style>
