// 平面图和设备面板共用此快照，联调后由设备模块提供服务端确认状态。
export const demoDevices = [
  {
    id: 'ac-living', name: '客厅空调', room: '客厅', icon: 'cooling',
    online: true, summary: '制冷 · 26°C',
    properties: [['电源', '开启'], ['模式', '制冷'], ['目标温度', '26°C'], ['风速', '自动']],
    updatedAt: '18:34:07',
  },
  {
    id: 'light-living', name: '客厅主灯', room: '客厅', icon: 'light',
    online: true, summary: '开启 · 亮度 70%',
    properties: [['电源', '开启'], ['亮度', '70%'], ['色温', '4000 K']],
    updatedAt: '18:34:02',
  },
  {
    id: 'curtain-bedroom', name: '主卧窗帘', room: '主卧', icon: 'curtain',
    online: true, summary: '打开 · 开合度 100%',
    properties: [['开合度', '100%'], ['状态', '打开']],
    updatedAt: '18:33:55',
  },
  {
    id: 'light-study', name: '次卧灯', room: '次卧', icon: 'light',
    online: false, summary: '末次状态 · 关闭',
    properties: [['电源', '关闭'], ['亮度', '0%']],
    updatedAt: '18:30:16',
  },
]
