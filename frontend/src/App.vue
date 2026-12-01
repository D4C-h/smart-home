<script setup>
import {ref,nextTick,onMounted,onBeforeUnmount} from 'vue'
import SpaceModule from './modules/space/SpaceModule.vue'
import Inventory from './modules/space/Inventory.vue'
import LiveDevices from './modules/devices/LiveDevices.vue'
import LiveScenes from './modules/scenes/LiveScenes.vue'
import AppIcon from './shared/AppIcon.vue'
import {home,role,error,selected,api,refresh,act} from './shared/home.js'
const username=ref('admin'),password=ref(''),starting=ref(true)
const pages={space:'户型与家具',devices:'设备控制',scenes:'场景策略'}
const page=ref('space')
const editingLayout=ref(false)
const toolPanel=ref(null)
const toolBody=ref(null)
let timer,active=true
function syncPage(showPanel=false) {
  const path=window.location.hash.replace(/^#\/?/,'')
  const section=path.split('/')[0]
  page.value=Object.hasOwn(pages,section)?section:'space'
  if(showPanel)nextTick(()=>{
    if(toolBody.value)toolBody.value.scrollTop=0
    if(window.matchMedia('(max-width: 960px)').matches)toolPanel.value?.scrollIntoView({block:'start'})
  })
}
async function poll(){
  try{if(role.value)await refresh()}catch(e){if(role.value)error.value=e.message}
  finally{if(active)timer=setTimeout(poll,1500)}
}
onMounted(async()=>{
  syncPage()
  window.addEventListener('hashchange',syncPage)
  try{role.value=(await api('/session')).role}catch{}finally{starting.value=false;poll()}
})
onBeforeUnmount(()=>{active=false;clearTimeout(timer);window.removeEventListener('hashchange',syncPage)})
function login(){act(async()=>{role.value=(await api('/session','POST',{username:username.value,password:password.value})).role;password.value='';await refresh()})}
function logout(){act(async()=>{await api('/session','DELETE');role.value='';home.value=null;editingLayout.value=false})}
function openDevice(id){
  selected.value=id
  window.location.hash='/devices'
}
</script>
<template>
  <header class="topbar"><div class="topbar-inner">
    <a class="brand" href="#/space"><span class="brand-mark"><AppIcon name="home"/></span>智能家居</a>
    <nav v-if="role" class="navigation" aria-label="工作区">
      <a v-for="(name,id) in pages" :key="id" :href="'#/'+id" :aria-current="page===id?'page':undefined">{{name}}</a>
    </nav>
    <button v-if="role" class="preview-label" @click="logout">{{role==='admin'?'管理员':'家庭成员'}} · 退出</button>
  </div></header>
  <main id="main" class="workspace">
    <p v-if="error" role="alert" class="error">{{error}} <button @click="error=''">关闭</button></p>
    <p v-if="starting">正在连接工作台…</p>
    <form v-else-if="!role" class="panel live login" @submit.prevent="login">
      <h1>登录家居工作台</h1>
      <label>账号<select v-model="username"><option value="admin">家庭管理员</option><option value="member">家庭成员</option></select></label>
      <label>密码<input type="password" required autocomplete="current-password" v-model="password"></label>
      <button>登录</button>
    </form>
    <template v-else-if="home">
      <div class="workspace-heading">
        <div><h1>家居工作台</h1><p>{{home.layout.rooms.length}} 个房间 · {{home.layout.furniture.length}} 件物品</p></div>
      </div>
      <div class="workspace-layout">
        <SpaceModule v-model:editing="editingLayout" @open-device="openDevice"/>
        <aside ref="toolPanel" class="panel workspace-tools" :aria-label="pages[page]">
          <div ref="toolBody" class="workspace-tools-body">
            <div v-show="page==='space'"><Inventory :layout-editing="editingLayout" @open-device="openDevice"/></div>
            <div v-show="page==='devices'"><LiveDevices/></div>
            <div v-show="page==='scenes'"><LiveScenes/></div>
          </div>
        </aside>
      </div>
    </template>
  </main>
</template>
<style>
.live{padding:18px;margin-block:12px}.device-workspace{max-width:840px}.live h2,.live h3{margin-bottom:10px}.live p{color:var(--muted);font-size:13px;margin-block:8px}.live input,.live select,.selection-tools input{min-width:0;max-width:100%;padding:6px;border:1px solid var(--line);border-radius:6px;background:white}.live button,.controls button,.selection-tools button,.error button{padding:6px 10px;border:1px solid var(--line);border-radius:7px;background:var(--tint);color:var(--accent)}.live label{display:inline-grid;gap:3px;font-size:13px;margin:4px}.control,.controls{display:flex;gap:6px;align-items:center;flex-wrap:wrap;margin-block:7px}.control label{flex:1}.live summary{cursor:pointer;font-weight:600}.live table{width:100%;font-size:13px;text-align:left}.live td{border-bottom:1px solid var(--line);padding:5px}.scene-cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:10px}.scene-cards article{padding:12px;background:#f5f6ef;border-radius:9px}.login{max-width:390px;margin:10vh auto;display:grid;gap:12px}.error{position:sticky;top:0;z-index:8;background:#fff0db;padding:12px;border-radius:8px}.live input[type=number]{width:85px}
</style>
<style scoped>
.workspace-layout {display:grid;grid-template-columns:minmax(0,1fr) clamp(280px,25vw,365px);gap:16px;align-items:stretch;}
.workspace-tools {position:relative;min-height:0;scroll-margin-top:12px;}
.workspace-tools-body {position:absolute;inset:0;overflow:auto;overscroll-behavior:contain;}
.workspace-tools :deep(.live) {border:0;border-radius:0;box-shadow:none;background:transparent;margin:0;}
.workspace-tools :deep(.live + .live) {border-top:1px solid var(--line);}
@media (max-width:960px) {
  .workspace-layout {grid-template-columns:minmax(0,1fr);}
  .workspace-tools-body {position:static;overflow:visible;}
}
</style>
