<script setup>
import {ref,nextTick,onMounted,onBeforeUnmount} from 'vue'
import Weather from './Weather.vue'
import TimerPanel from './TimerPanel.vue'
import Assistant from './Assistant.vue'
import QuickHome from './QuickHome.vue'
import {notices,toast,clearNotices} from './shared/notices.js'
import SpaceModule from './modules/space/SpaceModule.vue'
import Inventory from './modules/space/Inventory.vue'
import LiveDevices from './modules/devices/LiveDevices.vue'
import AutomationPanel from './modules/scenes/AutomationPanel.vue'
import RoomEnvironment from './modules/scenes/RoomEnvironment.vue'
import LiveScenes from './modules/scenes/LiveScenes.vue'
import AppIcon from './shared/AppIcon.vue'
import {home,role,account,error,selected,api,refresh,act} from './shared/home.js'
const username=ref(''),password=ref(''),starting=ref(true)
const registering=ref(false),submitting=ref(false),confirm=ref(''),invite=ref(''),needsInvite=ref(false)
const pages={space:'户型与家具',devices:'设备详情',scenes:'场景策略',environment:'房间环境',automation:'设备控制'}
const page=ref('space')
const roomId=ref('')
const editingLayout=ref(false)
const layoutDirty=ref(false)
const toolPanel=ref(null)
const toolBody=ref(null)
const simple=ref(localStorage.getItem('home.mode')==='simple')
const inbox=ref(false),chat=ref(false),timers=ref(false)
function toggleMode(){
  simple.value=!simple.value
  localStorage.setItem('home.mode',simple.value?'simple':'advanced')
}
let timer,active=true
function syncPage(showPanel=false) {
  const path=window.location.hash.replace(/^#\/?/,'')
  const section=path.split('/')[0]
  page.value=Object.hasOwn(pages,section)?section:'space'
  if(showPanel && section!=='automation')nextTick(()=>{
    if(toolBody.value)toolBody.value.scrollTop=0
    if(window.matchMedia('(max-width: 1100px)').matches)toolPanel.value?.scrollIntoView({block:'start'})
  })
}
async function poll(){
  try{if(role.value)await refresh()}catch(e){if(role.value)error.value=e.message}
  finally{if(active)timer=setTimeout(poll,1500)}
}
onMounted(async()=>{
  syncPage()
  window.addEventListener('hashchange',syncPage)
  try{setSession(await api('/session'))}catch{}finally{starting.value=false;poll()}
})
onBeforeUnmount(()=>{active=false;clearTimeout(timer);window.removeEventListener('hashchange',syncPage)})
function setSession(session){
  account.value=session.username
  role.value=session.role
  password.value=confirm.value=invite.value=''
  registering.value=false
}
async function switchForm(){
  if(submitting.value)return
  error.value=''
  password.value=confirm.value=invite.value=''
  if(!registering.value){
    submitting.value=true
    const config=await act(()=>api('/register'))
    submitting.value=false
    if(!config)return
    needsInvite.value=config.needsInvite
    username.value=''
  }
  registering.value=!registering.value
}
async function login(){
  if(submitting.value)return
  if(registering.value&&password.value!==confirm.value){error.value='两次输入的密码不一致';return}
  submitting.value=true
  await act(async()=>{
    const body={username:username.value.trim(),password:password.value}
    if(registering.value&&needsInvite.value)body.invite=invite.value
    setSession(await api(registering.value?'/register':'/session','POST',body))
    await refresh()
  })
  submitting.value=false
}
function logout(){act(async()=>{await api('/session','DELETE');role.value='';home.value=null;editingLayout.value=false;layoutDirty.value=false;chat.value=false;inbox.value=false;timers.value=false})}
function openRoom(id){
  roomId.value=id
  if(window.location.hash==='#/environment')syncPage(true)
  else window.location.hash='/environment'
}
function openDevice(id){
  selected.value=id
  if (window.location.hash==='#/devices') syncPage(true)
  else window.location.hash='/devices'
}
</script>
<template>
  <header class="topbar"><div class="topbar-inner">
    <a class="brand" href="#/space"><span class="brand-mark"><AppIcon name="mark"/></span>智能家居</a>
    <nav v-if="role&&!simple" class="navigation" aria-label="工作区">
      <a v-for="(name,id) in pages" :key="id" :href="'#/'+id" :aria-current="page===id?'page':undefined">{{name}}</a>
    </nav>
    <div v-if="role" class="actions panel-actions">
      <Weather v-if="home" :key="account" :account="account"/>
      <button class="preview-label mode" @click="toggleMode">{{simple?'高级':'简易'}}模式</button>
      <button class="preview-label" @click="timers=!timers;chat=false;inbox=false"><AppIcon name="clock"/>定时任务</button>
      <button class="preview-label assistant" @click="chat=!chat;inbox=false;timers=false"><AppIcon name="voice"/>AI 管家</button>
      <button class="preview-label" @click="inbox=!inbox;chat=false;timers=false"><AppIcon name="bell"/>通知 <b v-if="notices.some(n=>!n.read)">{{notices.filter(n=>!n.read).length}}</b></button>
      <button class="preview-label logout" :title="account+' · 退出'" @click="logout"><span class="account-name">{{role==='admin'?'管理员':account==='member'?'家庭成员':account}}</span> · 退出</button>
    </div>
  </div></header>
  <div v-if="role&&toast" role="status" class="toast" :class="{warn:toast.warn,above:chat}" @click="toast=null">{{toast.text}}</div>
  <aside v-if="role&&inbox" class="drawer panel live">
    <div class="panel-actions"><h2>通知</h2><button @click="notices.forEach(n=>n.read=true)">全部已读</button><button @click="clearNotices">清除</button><button @click="inbox=false">关闭</button></div>
    <p v-if="!notices.length">暂无消息</p>
    <button v-for="n in notices" :key="n.id" class="notice" @click="n.read=true">{{n.read?'':'● '}}{{n.time}} · {{n.text}}</button>
  </aside>
  <TimerPanel v-if="role&&home&&timers" @close="timers=false"/>
  <Assistant v-if="role&&home" :open="chat" @close="chat=false"/>
  <main id="main" class="workspace">
    <p v-if="role&&error" role="alert" class="error">{{error}} <button @click="error=''">关闭</button></p>
    <p v-if="starting">正在连接工作台…</p>
    <form v-else-if="!role" class="panel live login" :class="{registering}" @submit.prevent="login">
      <div class="login-art" aria-hidden="true">
        <svg viewBox="0 0 360 128" fill="none" stroke="currentColor">
          <path d="M0 112H360M24 112V64L122 16l95 48v48M48 112V67h138v45M80 67v45m62 0V67m19 45V67M122 16v51M186 67l80-24 76 24v45M217 79h102v33M238 79v33m20-33v33m20-33v33m20-33v33"/>
          <path d="M48 67h32v45H48zM142 67h44v45h-44zM217 79h102v33H217z" fill="currentColor" opacity=".22"/>
          <circle cx="293" cy="27" r="13" fill="#dbad73" stroke="none"/>
        </svg>
      </div>
      <h1>{{registering?'注册家庭成员':'登录家居工作台'}}</h1>
      <p v-if="registering" class="auth-hint">加入当前家庭，共享户型和设备控制权限。</p>
      <label>账号<input v-model="username" name="username" required maxlength="24" autocomplete="username" autocapitalize="none" :placeholder="registering?'2～24 位汉字、字母、数字或下划线':'输入账号'"></label>
      <label>密码<input type="password" name="password" required :placeholder="registering?'至少 8 位':'输入密码'" :autocomplete="registering?'new-password':'current-password'" v-model="password"></label>
      <label v-if="registering">确认密码<input type="password" required autocomplete="new-password" v-model="confirm" placeholder="再次输入密码"></label>
      <label v-if="registering&&needsInvite">家庭邀请码<input required autocomplete="off" v-model="invite" placeholder="由家庭管理员提供"></label>
      <p v-if="error" role="alert" class="auth-error">{{error}}</p>
      <button type="submit" class="primary-button" :disabled="submitting">{{submitting?'请稍候…':registering?'注册并登录':'登录'}}</button>
      <button type="button" class="auth-switch" :disabled="submitting" @click="switchForm">{{registering?'已有账号，返回登录':'没有账号？注册家庭成员'}}</button>
    </form>
    <template v-else-if="home">
      <QuickHome v-if="simple" :dirty="layoutDirty"/>
      <div v-show="!simple">
      <template v-if="page==='automation'&&!simple">
        <QuickHome dashboard :dirty="layoutDirty"/>
      </template>
      <details v-show="page==='automation'" class="rules"><summary>自动化规则 · {{home.env.auto&&home.env.sampling?'已开启':'已暂停'}}</summary>
          <AutomationPanel v-model="roomId"/>
      </details>

      <div v-show="page!=='automation'" class="workspace-layout">
        <SpaceModule @open-room="openRoom" :viewed-room="page==='environment'?roomId:''" v-model:editing="editingLayout" @layout-dirty="layoutDirty=$event" @open-device="openDevice"/>
        <aside ref="toolPanel" class="panel workspace-tools" :aria-label="pages[page]">
          <div ref="toolBody" class="workspace-tools-body">
            <div v-show="page==='space'"><Inventory :layout-dirty="layoutDirty" @open-device="openDevice"/></div>
            <div v-show="page==='devices'"><LiveDevices :layout-dirty="layoutDirty"/></div>
            <div v-show="page==='scenes'"><LiveScenes v-model="roomId"/></div>
            <RoomEnvironment v-if="page==='environment'||page==='scenes'" v-model="roomId"/>
          </div>
        </aside>
      </div>
      </div>
    </template>
  </main>
</template>
<style>
.actions .preview-label {font-size:13px;border-radius:9px}
.actions .assistant,.toast {color:white;background:var(--accent)}
.rules{margin-top:20px}
.rules summary{cursor:pointer;padding:14px;background:white;border-radius:12px;color:var(--accent);font-weight:bold}
.drawer,.toast {position:fixed;right:16px;z-index:32;width:min(410px,calc(100vw - 32px));overflow:auto;overflow-wrap:anywhere;box-shadow:0 12px 50px #122c4430}
.drawer {top:76px;max-height:calc(100dvh - 94px)}
.toast {bottom:18px;border-radius:12px;padding:13px 18px;max-height:120px;z-index:34;cursor:pointer;white-space:pre-line}
.toast.above {bottom:auto;top:8px;max-height:62px}
.toast.warn {background:#984817}
.live button.notice {display:block;text-align:left;white-space:normal;width:100%;margin-top:10px}
@media(max-width:1150px){.navigation{order:3;flex-basis:100%}.actions{gap:4px}.actions .preview-label{padding:6px}}
.live {padding:20px;}
.live h2 {font-size:19px;}
.live p {color:var(--muted);font-size:13px;}
.live input,.live select,.selection-tools input {min-width:0;max-width:100%;padding:6px;border:1px solid var(--line);border-radius:6px;background:white;}
.live button,.controls button,.selection-tools button,.error button {padding:6px 10px;border:1px solid var(--line);border-radius:7px;background:var(--tint);color:var(--accent);}
.live input:not([type=checkbox]),.live select {width:100%;min-height:36px;padding:7px 9px;border-radius:8px;}
.live button {min-height:34px;background:var(--surface);font-size:13px;white-space:nowrap;}
.live button:hover:not(:disabled),.live button[aria-expanded=true] {border-color:#b4cbb9;background:var(--tint);}
.live button.primary-button {background:var(--accent);border-color:var(--accent);color:white;}
.live button.primary-button:hover:not(:disabled) {background:#194c38;border-color:#194c38;}
.live label {display:grid;min-width:0;gap:5px;font-size:13px;}
.live summary {cursor:pointer;font-weight:600;}
.panel-actions {display:flex;align-items:center;flex-wrap:wrap;gap:8px;}
.panel-fields {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px 12px;}
.panel-fields .full-width {grid-column:1 / -1;}
.live .check-field {display:flex;align-items:center;gap:7px;}
.check-field input {flex:none;margin:0;accent-color:var(--accent);}
.panel-inset {min-width:0;padding:13px;border:1px solid var(--line);border-radius:10px;background:#f8faf6;}
.live .panel-empty {padding:12px 0;}
.controls {display:flex;gap:6px;align-items:center;flex-wrap:wrap;margin-block:7px;}
.login {max-width:390px;margin:10vh auto;display:grid;gap:12px;}
.workspace .login.registering{margin:clamp(0px,3vh,36px) auto;gap:13px}
@media(max-height:850px){
  .workspace .login.registering{margin:0 auto;gap:10px;padding-block:20px 14px}
  .registering .login-art{display:none}
}
.login label{display:grid;gap:7px}
.login input{width:100%;min-width:0}
.workspace .login .auth-switch{border:0;background:transparent;color:#275a49;min-height:32px}
.login .auth-switch:hover{text-decoration:underline}
.login .auth-hint,.login .auth-error{margin:0;font-size:13px;color:#686c62}
.login .auth-error{color:#a63626}
.account-name{max-width:8em;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;display:inline-block;vertical-align:bottom}
.error {position:sticky;top:0;z-index:8;background:#fff0db;padding:12px;border-radius:8px;}
</style>
<style scoped>
.workspace-layout {display:grid;grid-template-columns:minmax(0,1fr) clamp(334px,26vw,395px);gap:14px;align-items:stretch;}
.workspace-tools {position:relative;min-height:0;scroll-margin-top:12px;}
.workspace-tools-body {position:absolute;inset:0;overflow:auto;border-radius:inherit;overscroll-behavior:contain;scrollbar-gutter:stable;}
.workspace-tools :deep(.live) {border:0;border-radius:0;box-shadow:none;background:transparent;margin:0;}
.workspace-tools :deep(.live + .live) {border-top:1px solid var(--line);}
@media (max-width:1100px) {
  .workspace-layout {grid-template-columns:minmax(0,1fr);}
  .workspace-tools-body {position:static;overflow:visible;scrollbar-gutter:auto;}
}
</style>
