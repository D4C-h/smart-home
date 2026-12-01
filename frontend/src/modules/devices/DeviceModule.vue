<script setup>
import AppIcon from '../../shared/AppIcon.vue'

defineProps({
  devices: { type: Array, required: true },
  selectedDevice: { type: Object, required: true },
})

defineEmits(['select-device'])
</script>

<template>
  <section id="devices" class="panel device-module" aria-labelledby="devices-heading">
    <h2 id="devices-heading">设备控制</h2>
    <label class="device-select">
      <span>当前设备</span>
      <select :value="selectedDevice.id" @change="$emit('select-device', $event.target.value)">
        <option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}</option>
      </select>
    </label>

    <div class="device-summary" aria-live="polite">
      <span class="tile-icon"><AppIcon :name="selectedDevice.icon" /></span>
      <div>
        <h3>{{ selectedDevice.name }}</h3>
        <p>{{ selectedDevice.room }} · {{ selectedDevice.summary }}</p>
      </div>
      <span class="device-state" :class="{ offline: !selectedDevice.online }">
        <span class="status-dot" :class="{ offline: !selectedDevice.online }"></span>
        {{ selectedDevice.online ? '在线' : '离线' }}
      </span>
    </div>

    <dl class="properties">
      <div v-for="[label, value] in selectedDevice.properties" :key="label">
        <dt>{{ label }}</dt><dd>{{ value }}</dd>
      </div>
    </dl>
    <p class="updated-at">最近更新 <time>{{ selectedDevice.updatedAt }}</time></p>
  </section>
</template>

<style scoped>
.device-module { padding: 18px; }
.device-module > h2 { margin-bottom: 16px; }

.device-select { display: grid; gap: 5px; color: var(--muted); font-size: 12px; }
.device-select select { width: 100%; padding: 7px 9px; border: 1px solid var(--line); border-radius: 9px; color: #21322b; background: #f6f7f2; }
.device-summary { display: flex; align-items: center; gap: 9px; margin: 17px 0 13px; }
.device-summary h3 { font-size: 14px; }
.device-summary p { color: var(--muted); font-size: 11px; }
.device-state { margin-left: auto; display: inline-flex; align-items: center; gap: 4px; padding: 4px 6px; border-radius: 999px; white-space: nowrap; font-size: 10px; color: var(--accent); background: var(--tint); }
.device-state.offline { color: #705643; background: #f2ebe4; }
.properties { border-top: 1px solid var(--line); }
.properties div { display: flex; justify-content: space-between; gap: 8px; padding: 9px 0; border-bottom: 1px solid var(--line); font-size: 13px; }
.properties dt, .updated-at { color: var(--muted); }
.properties dd { font-weight: 650; }
.updated-at { display: flex; justify-content: space-between; margin-top: 12px; font-size: 11px; }
.updated-at time { font-variant-numeric: tabular-nums; }

@media (max-width: 1040px) {
  .device-module { padding: 13px; }
}
</style>
