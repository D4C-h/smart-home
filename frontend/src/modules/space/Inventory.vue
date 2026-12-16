<script setup>
import {ref, computed, watch} from 'vue'
import {home,role,api,act,refresh,saving,deviceStatus} from '../../shared/home.js'
import AppIcon from '../../shared/AppIcon.vue'
import {icons} from '../../shared/icons.js'
import {robotType} from './floorPlan.js'
const emit=defineEmits(['open-device'])
const props=defineProps({layoutDirty:Boolean})

const room=ref(''), keyword=ref(''), category=ref('')
const uploadFile=ref(null), preview=ref(null), uploading=ref(false)
const activeTool=ref('')
const editor=ref(null), editing=ref(false), templateId=ref(''), sourceId=ref('light'), capabilityText=ref('')
const rows=computed(()=>home.value.layout.furniture.filter(item=>{
  const type=home.value.catalog[item.type]
  return (!room.value||item.roomId===room.value)&&(!category.value||type.category===category.value)
    &&(item.name||type.name).includes(keyword.value.trim())
}))
const roomNames=computed(()=>Object.fromEntries(home.value.layout.rooms.map(r=>[r.id,r.name])))
const deviceMap=computed(()=>Object.fromEntries(home.value.devices.map(d=>[d.id,d])))
const importBlocked=computed(()=>props.layoutDirty||saving.value||uploading.value)
const previewStale=computed(()=>preview.value!==null && preview.value.version!==home.value.layout.version)
watch(()=>home.value.catalog,catalog=>{
  if(!catalog[sourceId.value])sourceId.value=Object.keys(catalog)[0] || ''
},{immediate:true})

async function responseData(response) {
  if (!response.ok) {
    const error=await response.json().catch(()=>({}))
    throw Error(error.message || '请求失败 '+response.status)
  }
  return response
}

function download(format) {
  act(async()=>{
    const query=new URLSearchParams({format,roomId:room.value,keyword:keyword.value.trim(),category:category.value})
    const response=await responseData(await fetch('/api/furniture/export?'+query))
    const data=format==='csv'?'\uFEFF'+await response.text():JSON.stringify(await response.json(),null,2)
    const url=URL.createObjectURL(new Blob([data],{type:response.headers.get('content-type')}))
    const link=document.createElement('a')
    link.href=url
    link.download='家居物品.'+format
    link.click()
    setTimeout(()=>URL.revokeObjectURL(url),1000)
  })
}

async function sendFile(file,dryRun,version) {
  const body=new FormData()
  body.append('file',file)
  const query=new URLSearchParams({dryRun})
  if(version!==undefined)query.set('version',version)
  const response=await responseData(await fetch('/api/furniture/import?'+query,{method:'POST',body}))
  return response.json()
}
async function chooseFile(event) {
  const file=event.target.files[0]
  event.target.value=''
  if(!file||importBlocked.value)return
  clearImport()
  uploading.value=true
  try {
    await act(async()=>{
      const result=await sendFile(file,true)
      uploadFile.value=file
      preview.value=result
    })
  } finally { uploading.value=false }
}
function clearImport() {
  preview.value=null
  uploadFile.value=null
}
async function confirmImport() {
  if(importBlocked.value||previewStale.value||!preview.value)return
  saving.value=true
  uploading.value=true
  try {
    await act(async()=>{
      await sendFile(uploadFile.value,false,preview.value.version)
      clearImport()
      await refresh()
    })
  } finally {
    uploading.value=false
    saving.value=false
  }
}

function prepare(edit) {
  const original=home.value.catalog[sourceId.value] || {name:'',icon:'table',category:'家具',width:40,height:40,detail:'',capabilities:{}}
  editing.value=edit
  templateId.value=edit?sourceId.value:''
  editor.value=structuredClone(original)
  if(!edit)editor.value.name=''
  capabilityText.value=JSON.stringify(original.capabilities)
}
function saveType() {
  act(async()=>{
    await api('/furniture-types/'+encodeURIComponent(templateId.value),editing.value?'PUT':'POST',{
      ...editor.value, capabilities:JSON.parse(capabilityText.value)
    })
    sourceId.value=templateId.value
    editor.value=null
    await refresh()
  })
}
function deleteType() {
  act(async()=>{
    await api('/furniture-types/'+encodeURIComponent(sourceId.value),'DELETE')
    await refresh()
    sourceId.value=Object.keys(home.value.catalog)[0]
    editor.value=null
  })
}
</script>

<template>
  <section class="panel live">
    <h2>物品清单</h2>
    <div class="inventory-filters panel-fields">
      <label class="inventory-search full-width">
        <AppIcon name="search" />
        <input v-model="keyword" type="search" aria-label="按物品名称搜索" placeholder="按物品名称搜索">
      </label>
      <select v-model="room" aria-label="按房间筛选"><option value="">全部房间</option><option v-for="r in home.layout.rooms" :key="r.id" :value="r.id">{{r.name}}</option></select>
      <select v-model="category" aria-label="按类别筛选"><option value="">全部类别</option><option>设备</option><option>家具</option></select>
    </div>
    <div class="panel-actions inventory-actions">
      <template v-if="role==='admin'">
        <button type="button" aria-controls="inventory-import" :aria-expanded="activeTool==='import'" @click="activeTool=activeTool==='import'?'':'import'">批量导入</button>
        <button type="button" aria-controls="inventory-templates" :aria-expanded="activeTool==='templates'" @click="activeTool=activeTool==='templates'?'':'templates'">家具模板</button>
      </template>
      <button @click="download('json')">导出 JSON</button>
      <button @click="download('csv')">导出 CSV</button>
    </div>
    <div v-if="role==='admin' && activeTool==='import'" id="inventory-import" class="panel-inset inventory-tool">
      <p v-if="layoutDirty" role="status">请先保存或放弃布局草稿，再导入物品。</p>
      <label>选择 JSON 或 CSV 文件<input type="file" accept=".json,.csv" :disabled="importBlocked" @change="chooseFile"></label>
      <template v-if="preview">
        <p role="status">{{uploadFile.name}} · 已校验 {{preview.count}} 件</p>
        <p v-if="previewStale" role="status">布局已更新，请重新选择文件预检。</p>
        <div class="panel-actions">
          <button class="primary-button" :disabled="importBlocked||previewStale" @click="confirmImport">确认新增</button>
          <button :disabled="uploading" @click="clearImport">取消</button>
        </div>
      </template>
    </div>
    <div v-if="role==='admin' && activeTool==='templates'" id="inventory-templates" class="panel-inset inventory-tool">
      <label>选择模板<select v-model="sourceId" aria-label="选择家具模板" @change="editor=null"><option v-for="(t,id) in home.catalog" :key="id" :value="id">{{t.name}}</option></select></label>
      <div class="panel-actions">
        <button @click="prepare(false)">{{sourceId?'复制为新模板':'新增家具模板'}}</button><button :disabled="!sourceId" @click="prepare(true)">编辑模板</button>
      </div>
      <form v-if="editor" class="panel-fields template-form" @submit.prevent="saveType">
        <label>模板标识<input required :disabled="editing" v-model="templateId" pattern="[a-zA-Z][a-zA-Z0-9_\-]{0,40}"></label>
        <label>名称<input required v-model="editor.name"></label>
        <label>分类<select v-model="editor.category"><option>设备</option><option>家具</option></select></label>
        <label><span class="template-icon"><AppIcon :name="editor.icon"/>示意图</span><select v-model="editor.icon"><option v-for="(_,id) in icons" :value="id">{{id}}</option></select></label>
        <label>图上宽度<input type="number" required min="10" max="180" v-model.number="editor.width"></label>
        <label>图上深度<input type="number" required min="10" max="180" v-model.number="editor.height"></label>
        <label class="full-width">说明<input v-model="editor.detail"></label>
        <label class="full-width">能力配置 JSON<input v-model="capabilityText" required></label>
        <div class="panel-actions full-width">
          <button class="primary-button">保存模板</button><button type="button" @click="editor=null">取消</button>
          <button v-if="editing && sourceId!==robotType" type="button" :disabled="home.layout.furniture.some(f=>f.type===sourceId)" @click="deleteType">删除未使用模板</button>
        </div>
      </form>
    </div>
    <ul v-if="rows.length" class="inventory-list" aria-label="物品">
      <li v-for="item in rows" :key="item.id" class="inventory-item">
        <div class="inventory-item-heading">
          <div class="inventory-item-name">
            <strong>{{item.name||home.catalog[item.type].name}}</strong>
            <p>{{roomNames[item.roomId]}} · {{!item.name||home.catalog[item.type].name===item.name?home.catalog[item.type].category:home.catalog[item.type].name}}</p>
          </div>
          <button v-if="deviceMap[item.id] || item.type===robotType" :aria-label="'控制 '+(item.name||home.catalog[item.type].name)" @click="emit('open-device',item.id)">控制</button>
        </div>
        <div v-if="deviceMap[item.id]" class="device-status">
          <span v-for="status in deviceStatus(deviceMap[item.id])" :key="status">{{status}}</span>
        </div>
      </li>
    </ul>
    <p v-else class="panel-empty">没有符合筛选条件的物品。</p>
  </section>
</template>
<style scoped>
.inventory-filters {margin-top:14px;}
.inventory-search {position:relative;}
.inventory-search svg {position:absolute;top:50%;left:10px;transform:translateY(-50%);color:var(--muted);pointer-events:none;}
label.inventory-search input {padding-left:34px;}
.inventory-actions {margin:12px 0;}
.inventory-tool {display:grid;gap:12px;margin-bottom:12px;overflow-wrap:anywhere;}
.template-form {padding-top:12px;border-top:1px solid var(--line);}
.template-icon {display:flex;align-items:center;gap:5px;}
.inventory-list {margin:0;padding:0;list-style:none;border-top:1px solid var(--line);}
.inventory-item {display:grid;gap:6px;padding:11px 0;border-bottom:1px solid var(--line);}
.inventory-item-heading {display:flex;justify-content:space-between;align-items:center;gap:12px;min-width:0;}
.inventory-item-name {min-width:0;overflow-wrap:anywhere;}
.inventory-item-name strong {font-size:14px;}
.device-status {display:flex;flex-wrap:wrap;gap:4px 12px;color:var(--accent);font-size:12px;}
.inventory-actions{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:6px}
.inventory-actions button{min-width:0}
</style>
