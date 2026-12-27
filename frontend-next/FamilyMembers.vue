<script setup>
import {ref,watch} from 'vue'
import {account,role,act,api} from '../frontend/src/shared/home.js'
import {notify} from '../frontend/src/shared/notices.js'
const members=ref([]),busy=ref(false),adding=ref(false)
const name=ref(''),password=ref(''),level=ref('member')
function close(){
  adding.value=false
  name.value=password.value=''
  level.value='member'
}
watch(role,async r=>{
  close()
  if(r) members.value=await act(()=>api('/members'))||[]
},{immediate:true})
async function save(member){
  if(busy.value||role.value!=='admin')return
  const target=member?member.username:name.value.trim()
  const next=member?(member.role==='member'?'admin':'member'):level.value
  if((member||next==='admin')&&!window.confirm('确定将「'+target+'」设为'+(next==='admin'?'管理员？该账号将能管理其他成员、户型和场景。':'普通成员？')))return
  busy.value=true
  try{
    const rows=await act(()=>member
      ?api('/members/'+encodeURIComponent(target)+'/role','PUT',{role:next})
      :api('/members','POST',{username:target,password:password.value,role:next}))
    if(rows){
      members.value=rows
      if(!member)close()
      notify(target+(member?' 的权限已更新':' 已加入家庭'))
    }
  }finally{busy.value=false}
}
</script>
<template>
 <div class="panel family">
  <header><h2>家庭成员 · {{members.length}}</h2>
   <button v-if="role==='admin'&&!adding" class="primary" @click="adding=true">＋ 添加成员</button>
  </header>
  <form v-if="adding&&role==='admin'" @submit.prevent="save()">
   <label>成员账号<input required v-model.trim="name" autocomplete="off" minlength="2" maxlength="24" placeholder="2～24 位汉字、字母、数字或下划线"></label>
   <label>登录密码<input required type="password" v-model="password" autocomplete="new-password" minlength="8" maxlength="128" placeholder="至少 8 位"></label>
   <label>成员权限<select v-model="level"><option value="member">普通成员</option><option value="admin">管理员</option></select></label>
   <footer><button type="button" :disabled="busy" @click="close">取消</button><button class="primary" :disabled="busy">创建账号</button></footer>
  </form>
  <div class="person" v-for="m in members" :key="m.username">
   <b>{{m.username}}{{m.username===account?'（我）':''}}</b>
   <small>{{m.role==='admin'?'管理员':'普通成员'}}</small>
   <button v-if="role==='admin'&&m.username!==account&&m.username!=='admin'" :disabled="busy" @click="save(m)">{{m.role==='admin'?'设为成员':'设为管理员'}}</button>
  </div>
 </div>
</template>
<style scoped>
.family header,.person,footer{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.family h2,.person b{margin:0 auto 0 0}
.person{padding:16px 0;border-bottom:1px solid var(--line)}
.person:last-child{border:0;padding-bottom:0}
.person small{color:var(--muted)}
.family button{font-size:13px;font-weight:500;padding:8px 12px;color:var(--accent);background:var(--tint);white-space:nowrap}
.family .primary{background:var(--accent);color:white}
.family form{display:grid;gap:14px;background:#f5f8f6;padding:16px;border-radius:12px;margin:18px 0 0}
.family label{display:grid;gap:6px;font-size:13px}
.family input,.family select{width:100%;min-width:0;background:white;border:1px solid var(--line);border-radius:8px;padding:10px;font:inherit}
footer{justify-content:flex-end}
@media(max-width:600px){.profile .family{padding:16px}.family h2{font-size:17px}}
</style>
