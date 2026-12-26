<script setup>
import {ref,nextTick,onBeforeUnmount,watch} from 'vue'
import {api,act,role,followScene,refresh} from './shared/home.js'
import {notify} from './shared/notices.js'
import recorderUrl from './shared/recorder-worklet.js?url'
const props=defineProps({open:Boolean})
const emit=defineEmits(['close'])
const text=ref(''),messages=ref([]),busy=ref(''),token=ref(''),list=ref(null)
let stream,context,recorder,disposed=false,deadline
const speaking=ref(null)
let player
function stopSpeech(){
  speaking.value=null
  if(player){player.pause();URL.revokeObjectURL(player.src);player=null}
}
async function speak(m){
  if(speaking.value){stopSpeech();return}
  speaking.value=m
  try{
    const blob=await api('/ai/speak','POST',{text:m.content})
    if(speaking.value!==m||disposed)return
    player=new Audio(URL.createObjectURL(blob))
    player.onended=stopSpeech
    await player.play()
  }catch(e){
    if(speaking.value===m){stopSpeech();notify('朗读失败 · '+e.message,true)}
  }
}
function add(content,mine=false){
  messages.value.push({content,mine})
  if(messages.value.length>40)messages.value.shift()
  nextTick(()=>{if(list.value)list.value.scrollTop=list.value.scrollHeight})
}
function fail(e){
  add(e.message)
  notify('AI 管家 · '+e.message,true)
}
async function send(confirm=false){
  if(busy.value||(!confirm&&!text.value.trim()))return
  const body=confirm?{token:token.value}:{text:text.value.trim()}
  add(confirm?'确认执行':body.text,true)
  token.value=''
  text.value=''
  busy.value=confirm?'正在执行':'正在理解…'
  try{
    const out=await api('/ai/chat','POST',body)
    if(disposed)return
    add(out.answer)
    messages.value.at(-1).readable=true
    token.value=out.token||''
    if('warning' in out){
      notify('AI 管家 · '+out.answer,out.warning)
      if(out.run)act(()=>followScene(out.run))
      await act(refresh)
    }
  }catch(e){if(!disposed){fail(e);text.value=body.text||''}}
  finally{busy.value=''}
}
function release(){
  clearTimeout(deadline)
  if(recorder){recorder.port.onmessage=null;recorder.disconnect();recorder=null}
  stream?.getTracks().forEach(t=>t.stop())
  stream=null
  context?.close()
  context=null
}
watch(()=>props.open,open=>{
  if(open)return
  stopSpeech()
  release()
  if(['录音中','等待麦克风'].includes(busy.value))busy.value=''
})
onBeforeUnmount(()=>{disposed=true;release();stopSpeech()})
async function transcribe(frames){
  release()
  busy.value='语音识别中…'
  try{
    const data=new FormData()
    data.append('audio',new Blob(frames,{type:'application/octet-stream'}),'speech.pcm')
    const result=await api('/ai/transcribe','POST',data)
    text.value=(text.value+result.text).slice(0,500)
  }catch(e){if(!disposed&&role.value)fail(e)}
  finally{busy.value=''}
}
async function record(){
  stopSpeech()
  if(recorder){recorder.port.postMessage('finish');return}
  if(!navigator.mediaDevices?.getUserMedia||!window.AudioWorkletNode)return fail(new Error('请用 HTTPS 或 localhost 下的现代浏览器录音'))
  busy.value='等待麦克风'
  try{
    const mic=await navigator.mediaDevices.getUserMedia({audio:{channelCount:1,echoCancellation:true}})
    if(disposed||busy.value!=='等待麦克风'){mic.getTracks().forEach(t=>t.stop());return}
    stream=mic
    const ctx=context=new AudioContext()
    await ctx.audioWorklet.addModule(recorderUrl)
    if(ctx!==context)return
    await ctx.resume()
    if(ctx!==context)return
    const frames=[]
    recorder=new AudioWorkletNode(ctx,'voice-recorder',{channelCount:1})
    recorder.port.onmessage=({data})=>data==='finished'?transcribe(frames):frames.push(data)
    ctx.createMediaStreamSource(stream).connect(recorder)
    recorder.connect(ctx.destination)
    busy.value='录音中'
    deadline=setTimeout(()=>recorder?.port.postMessage('finish'),30000)
  }catch{
    release();busy.value=''
    fail(new Error('无法录音，请检查麦克风权限和音频设备'))
  }
}
</script>
<template>
  <aside v-show="open" class="drawer panel live chat" aria-label="AI 智能管家">
    <div class="panel-heading"><h2>AI 智能管家</h2><button @click="emit('close')">关闭</button></div>
    <p>文字和必要的家居状态将交给百炼处理。录音最长 30 秒，转写后可修改再发送。</p>
    <div ref="list" class="messages" aria-live="polite">
      <p v-if="!messages.length">可以问我哪些设备开着，或说“打开客厅的灯”。</p>
      <div v-for="(m,i) in messages" :key="i" :class="{mine:m.mine}">{{m.content}}<button
        v-if="m.readable&&m.content.length<=500" class="speak" :disabled="!!busy||!!speaking&&speaking!==m"
        @click="speak(m)">{{speaking===m?'停止朗读':'朗读'}}</button></div>
      <p v-if="busy">{{busy}}</p>
    </div>
    <div v-if="token" class="panel-actions"><button class="primary-button" @click="send(true)">确认执行</button><button @click="token='';add('已取消')">取消</button></div>
    <form v-else @submit.prevent="send()">
      <input v-model="text" maxlength="500" :disabled="!!busy" placeholder="输入需求或点击录音" aria-label="管家指令">
      <button type="button" :disabled="!!busy&&busy!=='录音中'" @click="record">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="9" y="2" width="6" height="13" rx="3"/><path d="M5 10a7 7 0 0 0 14 0M12 17v5"/></svg>{{busy==='录音中'?'停止':'录音'}}
      </button>
      <button class="primary-button" :disabled="!!busy||!text.trim()">发送</button>
    </form>
  </aside>
</template>
<style scoped>
.chat{display:grid;grid-template-rows:auto auto minmax(0,1fr) auto;gap:14px;height:min(570px,75dvh)}
.messages{overflow:auto;display:flex;flex-direction:column;gap:12px}
.messages .speak{margin-left:8px;color:var(--accent);border:0;background:transparent;min-height:0;padding:2px;font-size:12px}
.messages div{align-self:flex-start;border-radius:12px 12px 12px 2px;padding:10px 13px;background:#eff4f7;max-width:92%;white-space:pre-line;font-size:14px}
.messages .mine{align-self:flex-end;background:var(--tint);border-radius:12px 12px 2px;color:var(--accent)}
form{display:flex;gap:6px}
svg{vertical-align:middle}
</style>
