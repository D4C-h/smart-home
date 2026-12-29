<script setup>
import {ref,watch,onMounted,onBeforeUnmount} from 'vue'
const weatherDialog=ref(null)
import Weather from '../frontend/src/Weather.vue'
import TimerPanel from '../frontend/src/TimerPanel.vue'
import Assistant from '../frontend/src/Assistant.vue'
import Dashboard from './Dashboard.vue'
import {notices,toast,clearNotices} from '../frontend/src/shared/notices.js'
import SpaceModule from '../frontend/src/modules/space/SpaceModule.vue'
import Inventory from '../frontend/src/modules/space/Inventory.vue'
import LiveDevices from '../frontend/src/modules/devices/LiveDevices.vue'
import AutomationPanel from '../frontend/src/modules/scenes/AutomationPanel.vue'
import RoomEnvironment from '../frontend/src/modules/scenes/RoomEnvironment.vue'
import LiveScenes from '../frontend/src/modules/scenes/LiveScenes.vue'
import AppIcon from '../frontend/src/shared/AppIcon.vue'
import {home,role,account,error,selected,api,refresh,act} from '../frontend/src/shared/home.js'
const username=ref(''),password=ref(''),starting=ref(true)
const registering=ref(false),submitting=ref(false),confirm=ref(''),invite=ref(''),needsInvite=ref(false)
const editingLayout=ref(false)
const layoutDirty=ref(false)
const inbox=ref(false),chat=ref(false),timers=ref(false)
let timer,active=true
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
function confirmExit(){return window.confirm('退出会放弃未保存的户型修改，是否继续？')}
function logout(){if(layoutDirty.value&&!confirmExit())return;act(async()=>{await api('/session','DELETE');role.value='';home.value=null;editingLayout.value=false;layoutDirty.value=false;chat.value=false;inbox.value=false;timers.value=false})}

import FamilyMembers from './FamilyMembers.vue'

const pages={profile:['个人主页','home'],overview:['家庭总览','home'],devices:['设备中心','grid'],space:['户型空间','layout'],inventory:['物品清单','sofa'],scenes:['场景管理','moon'],automation:['自动化','scenes'],environment:['房间环境','plant'],energy:['用电统计','light']}
const page=ref('overview'),roomId=ref(''),detail=ref(false),visited=ref(false)
function syncPage(){
 const id=location.hash.slice(2)
 page.value=Object.hasOwn(pages,id)?id:'overview'
 if(page.value==='space')visited.value=true
 chat.value=timers.value=inbox.value=detail.value=false
 window.scrollTo(0,0)
}
function locationProfile(){location.hash='/profile'}
function openDevice(id){selected.value=id;detail.value=true}
function openRoom(id){roomId.value=id;location.hash='/environment'}
watch(role,r=>{if(!r){detail.value=false;layoutDirty.value=false;editingLayout.value=false}})
function toggle(id){const next=!id.value;chat.value=inbox.value=timers.value=false;id.value=next}
const action={chat,inbox,timers}
</script>
<template>
  <div v-if="role&&toast" role="status" class="toast" :class="{warn:toast.warn,above:chat}" @click="toast=null">{{toast.text}}</div>
  <aside v-if="role&&inbox" class="drawer panel live">
    <div class="panel-actions"><h2>通知</h2><button @click="notices.forEach(n=>n.read=true)">全部已读</button><button @click="clearNotices">清除</button><button @click="inbox=false">关闭</button></div>
    <p v-if="!notices.length">暂无消息</p>
    <button v-for="n in notices" :key="n.id" class="notice" @click="n.read=true">{{n.read?'':'● '}}{{n.time}} · {{n.text}}</button>
  </aside>
  <TimerPanel v-if="role&&home&&timers" @close="timers=false"/>
  <Assistant v-if="role&&home" :open="chat" @close="chat=false"/>
<div v-if="!role||!home" class="entry workspace"><div class="cover"><b>栖居</b><span>智能家居</span></div><div>    <p v-if="role&&error" role="alert" class="error">{{error}} <button @click="error=''">关闭</button></p>
    <p v-if="starting||role">正在连接工作台…</p>
    <form v-else-if="!role" class="panel live login" :class="{registering}" @submit.prevent="login">
      <div class="login-art" aria-hidden="true">
        <svg viewBox="0 0 360 128" fill="none" stroke="currentColor">
          <path d="M0 112H360M24 112V64L122 16l95 48v48M48 112V67h138v45M80 67v45m62 0V67m19 45V67M122 16v51M186 67l80-24 76 24v45M217 79h102v33M238 79v33m20-33v33m20-33v33m20-33v33"/>
          <path d="M48 67h32v45H48zM142 67h44v45h-44zM217 79h102v33H217z" fill="currentColor" opacity=".22"/>
          <circle cx="293" cy="27" r="13" fill="#dbad73" stroke="none"/>
        </svg>
      </div>
      <h1>{{registering?'注册家庭成员':'欢迎回家'}}</h1>
      <p v-if="registering" class="auth-hint">加入当前家庭，共享户型和设备控制权限。</p>
      <label>账号<input v-model="username" name="username" required maxlength="24" autocomplete="username" autocapitalize="none" :placeholder="registering?'2～24 位汉字、字母、数字或下划线':'输入账号'"></label>
      <label>密码<input type="password" name="password" required :placeholder="registering?'至少 8 位':'输入密码'" :autocomplete="registering?'new-password':'current-password'" v-model="password"></label>
      <label v-if="registering">确认密码<input type="password" required autocomplete="new-password" v-model="confirm" placeholder="再次输入密码"></label>
      <label v-if="registering&&needsInvite">家庭邀请码<input required autocomplete="off" v-model="invite" placeholder="由家庭管理员提供"></label>
      <p v-if="error" role="alert" class="auth-error">{{error}}</p>
      <button type="submit" class="primary-button" :disabled="submitting">{{submitting?'请稍候…':registering?'注册并登录':'登录'}}</button>
      <button type="button" class="auth-switch" :disabled="submitting" @click="switchForm">{{registering?'已有账号，返回登录':'没有账号？注册家庭成员'}}</button>
    </form>
</div></div>
<div v-else class="shell" @keydown.esc="detail=false">
 <aside class="rail">
  <a href="#/overview" class="logo"><AppIcon name="mark"/>栖居</a>
  <nav><template v-for="([title,icon],id) in pages" :key="id">
   <small v-if="id==='overview'||id==='scenes'">{{id==='overview'?'我的家庭':'智能管理'}}</small>
   <a v-if="id!=='profile'" :href="'#/'+id" :class="{active:page===id}"><AppIcon :name="icon"/>{{title}}</a>
  </template></nav>
  <button class="user" @click="locationProfile" title="个人主页"><i>{{account[0].toUpperCase()}}</i><span>{{account}}<small>{{role==='admin'?'家庭管理员':'家庭成员'}}</small></span><span aria-hidden="true" style="flex:none">›</span></button>
 </aside>
 <main class="content">
  <header class="head"><h1>{{pages[page][0]}}</h1>
   <Weather v-if="home" ref="weatherDialog"/>
   <button class="alarm" aria-label="通知" @click="toggle(action.inbox)"><AppIcon name="bell"/><i v-if="notices.some(n=>!n.read)"/></button>
   <button class="alarm" title="定时任务" aria-label="定时任务" @click="toggle(action.timers)"><AppIcon name="clock"/></button>
   <button class="ai" @click="toggle(action.chat)"><AppIcon name="voice"/>AI 管家</button>
  </header>
  <div v-if="error" class="error" @click="error=''">{{error}}　×</div>
  <section class="two profile" v-if="page==='profile'">
   <div class="panel"><i>{{account[0].toUpperCase()}}</i><h2>{{account}}</h2><p>{{role==='admin'?'家庭管理员 · 可管理户型、场景和设备':'家庭成员 · 可使用设备和已启用的场景'}}</p><button @click="logout">退出登录</button></div>
   <FamilyMembers/>
  </section>
  <Dashboard :key="page" v-if="['overview','devices','energy'].includes(page)" :page="page" :dirty="layoutDirty" @open="openDevice" @window="weatherDialog.showWindow($event)" @timers="toggle(action.timers)"/>
  <SpaceModule v-if="visited" v-show="page==='space'" v-model:editing="editingLayout" @open-device="openDevice" @open-room="openRoom" @layout-dirty="layoutDirty=$event"/>
  <Inventory v-if="page==='inventory'" class="panel" :layout-dirty="layoutDirty" @open-device="openDevice"/>
  <AutomationPanel v-if="page==='automation'" v-model="roomId"/>
  <div v-if="page==='environment'||page==='scenes'" class="two">
   <LiveScenes v-if="page==='scenes'" class="panel" v-model="roomId"/>
   <div v-else class="panel roomlist"><h2>房间概况</h2><button v-for="r in home.layout.rooms" :class="{chosen:r.id===roomId}" @click="roomId=r.id"><AppIcon name="home"/>{{r.name}}<span>{{home.env.rooms[r.id]?.indoor}} °C　 {{home.env.rooms[r.id]?.humidity}}%</span></button>
    <div class="wind"><h2>全国风场 <a href="https://www.windy.com/?35,105,4" target="_blank" rel="noopener">打开大图 ↗</a></h2>
    <iframe title="中国区域天气与动态风场" loading="lazy" referrerpolicy="no-referrer" src="https://embed.windy.com/embed.html?type=map&amp;location=coordinates&amp;metricTemp=°C&amp;metricWind=m%2Fs&amp;zoom=3&amp;overlay=wind&amp;product=ecmwf&amp;level=surface&amp;lat=35&amp;lon=105"></iframe></div></div>
   <RoomEnvironment class="panel" v-model="roomId"/>
  </div>
 </main>
 <div v-if="detail" class="veil" @click.self="detail=false"><aside><button class="back" @click="detail=false">←　返回</button><LiveDevices :layout-dirty="layoutDirty"/></aside></div>
</div>
</template>