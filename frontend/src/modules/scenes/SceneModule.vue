<script setup>
import { ref } from 'vue'
import AppIcon from '../../shared/AppIcon.vue'

const scenes = [
  { id: 'home', name: '回家', icon: 'home', description: '开启客厅灯，按环境调温', actions: ['开启客厅灯', '按室内外温度与湿度计算空调目标温度'] },
  { id: 'away', name: '离家', icon: 'door', description: '关闭配置内的灯和空调', actions: ['关闭配置内的灯', '关闭配置内的空调'] },
  { id: 'sleep', name: '睡眠', icon: 'moon', description: '调节卧室温度，延时合帘', actions: ['关闭客厅灯', '按卧室环境调温', '延时关闭主卧窗帘'] },
]
const activeScene = ref(null)
</script>

<template>
  <section id="scenes" class="panel scenes-module" aria-labelledby="scenes-heading">
    <div class="panel-heading">
      <h2 id="scenes-heading">一键场景</h2>
      <p>动作预览</p>
    </div>
    <div class="scene-grid">
      <button v-for="scene in scenes" :key="scene.id" type="button" class="scene-card"
        :aria-expanded="activeScene?.id === scene.id"
        aria-controls="scene-details"
        @click="activeScene = activeScene?.id === scene.id ? null : scene">
        <span class="tile-icon" :class="'scene-icon-' + scene.id"><AppIcon :name="scene.icon" /></span>
        <span><strong>{{ scene.name }}</strong><small>{{ scene.description }}</small></span>
        <AppIcon name="arrow" class="scene-arrow" />
      </button>
    </div>
    <div v-show="activeScene" id="scene-details" class="scene-details" aria-live="polite">
      <template v-if="activeScene">
        <h3>{{ activeScene.name }} · 动作顺序</h3>
        <ol><li v-for="action in activeScene.actions" :key="action">{{ action }}</li></ol>
      </template>
    </div>
  </section>
</template>

<style scoped>
.scene-card strong { display: block; font-size: 13px; }
.scene-card small { display: block; margin-top: 2px; color: var(--muted); font-size: 11px; }

.scenes-module { margin-top: 16px; padding: 15px 17px 17px; }
.scene-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 11px; }
.scene-card { display: grid; grid-template-columns: auto 1fr auto; align-items: center; gap: 10px; text-align: left; padding: 9px 10px; min-width: 0; border: 1px solid var(--line); border-radius: 10px; background: #fafbf6; }
.scene-card:hover, .scene-card[aria-expanded="true"] { background: #eef4eb; border-color: #a8bfad; }
.scene-icon-away { background: #f3e9d7; color: #70552b; }
.scene-icon-sleep { background: #eae6f1; color: #5e5075; }
.scene-arrow { color: var(--muted); }
.scene-details { margin-top: 12px; border-top: 1px solid var(--line); padding-top: 12px; }
.scene-details ol { margin: 5px 0 0; padding-left: 24px; color: var(--muted); font-size: 13px; }

@media (max-width: 600px) {
  .scene-grid { grid-template-columns: minmax(0, 1fr); }
}
</style>
