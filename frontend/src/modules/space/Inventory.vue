<script setup>
import {ref, computed, watch} from 'vue'
import {home,role,api,act,refresh} from '../../shared/home.js'
import AppIcon from '../../shared/AppIcon.vue'
import {icons} from '../../shared/icons.js'
import {robotType} from './floorPlan.js'
const emit=defineEmits(['open-device'])
defineProps({layoutEditing:Boolean})

const room=ref(''), keyword=ref(''), category=ref('')
const uploadFile=ref(null), preview=ref(null), uploading=ref(false)
const editor=ref(null), editing=ref(false), templateId=ref(''), sourceId=ref('light'), capabilityText=ref('')
const rows=computed(()=>home.value.layout.furniture.filter(item=>{
  const type=home.value.catalog[item.type]
  return (!room.value||item.roomId===room.value)&&(!category.value||type.category===category.value)
    &&(item.name||type.name).includes(keyword.value.trim())
}))
const roomNames=computed(()=>Object.fromEntries(home.value.layout.rooms.map(r=>[r.id,r.name])))
const deviceMap=computed(()=>Object.fromEntries(home.value.devices.map(d=>[d.id,d])))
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

async function sendFile(file,dryRun) {
  const body=new FormData()
  body.append('file',file)
  const response=await responseData(await fetch('/api/furniture/import?dryRun='+dryRun,{method:'POST',body}))
  return response.json()
}
async function chooseFile(event) {
  const file=event.target.files[0]
  event.target.value=''
  preview.value=null
  if(!file)return
  uploading.value=true
  try {
    await act(async()=>{
      const result=await sendFile(file,true)
      uploadFile.value=file
      preview.value=result
    })
  } finally { uploading.value=false }
}
async function confirmImport() {
  uploading.value=true
  try {
    await act(async()=>{
      await sendFile(uploadFile.value,false)
      preview.value=null
      uploadFile.value=null
      await refresh()
    })
  } finally {uploading.value=false}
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
    <div class="controls">
      <input v-model="keyword" aria-label="按物品名称搜索" placeholder="按物品名称搜索">
      <select v-model="room" aria-label="按房间筛选"><option value="">全部房间</option><option v-for="r in home.layout.rooms" :key="r.id" :value="r.id">{{r.name}}</option></select>
      <select v-model="category" aria-label="按类别筛选"><option value="">全部类别</option><option>设备</option><option>家具</option></select>
      <button @click="download('json')">导出 JSON</button><button @click="download('csv')">导出 CSV</button>
    </div>
    <div class="inventory-table"><table><thead><tr><th>物品</th><th>房间</th><th>坐标</th><th>设备状态</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td>{{item.name||home.catalog[item.type].name}}</td><td>{{roomNames[item.roomId]}}</td><td>{{item.x}}, {{item.y}}</td>
        <td><button v-if="deviceMap[item.id]" @click="emit('open-device',item.id)">{{deviceMap[item.id].online?'在线':'离线'}} · 控制</button><span v-else>—</span></td>
      </tr></tbody>
    </table></div>
    <p v-if="!rows.length">没有符合筛选条件的物品。</p>
    <template v-if="role==='admin' && layoutEditing">
      <label>批量导入 JSON / CSV<input type="file" accept=".json,.csv" :disabled="uploading" @change="chooseFile"></label>
      <div v-if="preview" class="controls" role="status">
        <span>{{uploadFile.name}} · 已校验 {{preview.count}} 件</span>
        <button :disabled="uploading" @click="confirmImport">确认新增</button>
        <button :disabled="uploading" @click="preview=null;uploadFile=null">取消</button>
      </div>
      <h3>家具模板</h3>
      <div class="controls">
        <select v-model="sourceId" aria-label="选择家具模板" @change="editor=null"><option v-for="(t,id) in home.catalog" :key="id" :value="id">{{t.name}}</option></select>
        <button @click="prepare(false)">{{sourceId?'复制为新模板':'新增家具模板'}}</button><button :disabled="!sourceId" @click="prepare(true)">编辑模板</button>
      </div>
      <form v-if="editor" class="controls" @submit.prevent="saveType">
        <label>模板标识<input required :disabled="editing" v-model="templateId" pattern="[a-zA-Z][a-zA-Z0-9_\-]{0,40}"></label>
        <label>名称<input required v-model="editor.name"></label>
        <label>分类<select v-model="editor.category"><option>设备</option><option>家具</option></select></label>
        <label>说明<input v-model="editor.detail"></label>
        <AppIcon :name="editor.icon"/><label>示意图<select v-model="editor.icon"><option v-for="(_,id) in icons" :value="id">{{id}}</option></select></label>
        <label>图上宽度<input type="number" required min="10" max="180" v-model.number="editor.width"></label>
        <label>图上深度<input type="number" required min="10" max="180" v-model.number="editor.height"></label>
        <label>能力配置 JSON<input v-model="capabilityText" required></label>
        <button>保存模板</button><button type="button" @click="editor=null">取消</button>
        <button v-if="editing && sourceId!==robotType" type="button" :disabled="home.layout.furniture.some(f=>f.type===sourceId)" @click="deleteType">删除未使用模板</button>
      </form>
    </template>
  </section>
</template>
<style scoped>
.inventory-table {overflow-x:auto;}
</style>
