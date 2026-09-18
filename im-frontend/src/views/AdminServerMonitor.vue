<template>
  <div class="srv-monitor">
    <div class="srv-toolbar">
      <span class="srv-updated" v-if="lastUpdated">更新于 {{ lastUpdated }}（每 5 秒自动刷新）</span>
      <button class="srv-btn srv-btn-primary" @click="refresh" :disabled="loading">刷新</button>
    </div>

    <div v-if="loading && !server" class="srv-loading">正在采集监控数据...</div>

    <template v-if="server">
      <!-- 系统状态：CPU / 内存 -->
      <div class="srv-card">
        <h3 class="srv-card-title">
          <i class="fas fa-server"></i> 系统资源
          <span class="srv-sub">{{ server.system.os }} · {{ server.system.arch }} · {{ server.system.availableProcessors }} 核</span>
        </h3>
        <div class="srv-grid srv-2col">
          <div class="srv-metric">
            <div class="srv-metric-label">CPU 负载（系统 / 进程）</div>
            <div class="srv-bar">
              <div class="srv-bar-fill" :class="barClass(server.system.cpu.systemLoad)" :style="{ width: pct(server.system.cpu.systemLoad) + '%' }"></div>
            </div>
            <div class="srv-metric-value">{{ fmt(server.system.cpu.systemLoad) }}% / {{ fmt(server.system.cpu.processLoad) }}%</div>
          </div>
          <div class="srv-metric">
            <div class="srv-metric-label">物理内存（已用 {{ fmtBytes(server.system.memory.used) }}）</div>
            <div class="srv-bar">
              <div class="srv-bar-fill memory" :class="barClass(server.system.memory.usedPercent)" :style="{ width: pct(server.system.memory.usedPercent) + '%' }"></div>
            </div>
            <div class="srv-metric-value">{{ fmt(server.system.memory.usedPercent) }}%（共 {{ fmtBytes(server.system.memory.total) }}，剩余 {{ fmtBytes(server.system.memory.free) }}）</div>
          </div>
        </div>
      </div>

      <!-- 磁盘 -->
      <div class="srv-card">
        <h3 class="srv-card-title"><i class="fas fa-hdd"></i> 磁盘使用</h3>
        <div v-for="disk in server.system.disk" :key="disk.path" class="srv-metric srv-disk">
          <div class="srv-metric-label">磁盘 {{ disk.path }}（已用 {{ fmtBytes(disk.used) }}）</div>
          <div class="srv-bar">
            <div class="srv-bar-fill" :class="barClass(disk.usedPercent)" :style="{ width: pct(disk.usedPercent) + '%' }"></div>
          </div>
          <div class="srv-metric-value">{{ fmt(disk.usedPercent) }}%（共 {{ fmtBytes(disk.total) }}，剩余 {{ fmtBytes(disk.free) }}）</div>
        </div>
      </div>

      <!-- JVM -->
      <div class="srv-card">
        <h3 class="srv-card-title"><i class="fas fa-coffee"></i> JVM 堆与 GC</h3>
        <div class="srv-grid srv-2col">
          <div class="srv-metric">
            <div class="srv-metric-label">堆内存（已用 {{ fmtBytes(server.jvm.heap.used) }}）</div>
            <div class="srv-bar">
              <div class="srv-bar-fill jvm" :class="barClass(server.jvm.heap.usedPercent)" :style="{ width: pct(server.jvm.heap.usedPercent) + '%' }"></div>
            </div>
            <div class="srv-metric-value">{{ fmt(server.jvm.heap.usedPercent) }}%（已提交 {{ fmtBytes(server.jvm.heap.committed) }} / 最大 {{ fmtBytes(server.jvm.heap.max) }}）</div>
          </div>
          <div class="srv-metric">
            <div class="srv-metric-label">GC</div>
            <div class="srv-metric-value">累计次数 {{ server.jvm.gc.collectionCount }}，耗时 {{ (server.jvm.gc.collectionTimeMs / 1000).toFixed(2) }}s</div>
          </div>
        </div>
      </div>

      <!-- WebSocket 连接 -->
      <div class="srv-card">
        <h3 class="srv-card-title">
          <i class="fas fa-plug"></i> WebSocket 连接数
          <span class="srv-sub">总计 {{ ws.total }} 条连接</span>
        </h3>
        <table class="srv-table">
          <thead>
            <tr>
              <th>通道</th>
              <th>端点</th>
              <th>连接数</th>
              <th>直播构成</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="ep in ws.endpoints" :key="ep.channel">
              <td>{{ ep.label }}</td>
              <td class="srv-mono">{{ ep.channel }}</td>
              <td><span class="srv-count" :class="{ zero: ep.count === 0 }">{{ ep.count }}</span></td>
              <td v-if="ep.channel === '/wss/live-stream'" class="srv-mono srv-live">主={{ ep.host ?? 0 }} / 观={{ ep.audience ?? 0 }}</td>
              <td v-else></td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const server = ref(null)
const ws = ref({ endpoints: [], total: 0 })
const loading = ref(false)
const lastUpdated = ref('')
let timer = null

function fmt(v) {
  if (v === null || v === undefined || v === -1 || Number.isNaN(Number(v))) return 'N/A'
  return Number(v)
}
function pct(v) {
  if (v < 0 || Number.isNaN(Number(v))) return 0
  return Math.min(Number(v), 100)
}
function barClass(v) {
  if (v < 0 || Number.isNaN(Number(v))) return ''
  const n = Number(v)
  if (n >= 90) return 'danger'
  if (n >= 70) return 'warn'
  return ''
}
function fmtBytes(bytes) {
  if (bytes === null || bytes === undefined || bytes < 0) return 'N/A'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let i = 0
  let v = Number(bytes)
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i++
  }
  return v.toFixed(v >= 100 ? 0 : 1) + ' ' + units[i]
}

async function refresh() {
  loading.value = true
  try {
    const [s, w] = await Promise.all([
      api.get('/monitor/server'),
      api.get('/monitor/ws')
    ])
    if (s.ok) server.value = await s.json()
    if (w.ok) ws.value = await w.json()
    lastUpdated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (e) {
    console.error('加载监控数据失败:', e)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  refresh()
  timer = setInterval(refresh, 5000)
})
onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<style scoped>
.srv-monitor {
  padding: 20px;
  background: #f5f5f5;
  height: 100%;
  box-sizing: border-box;
  overflow-y: auto;
}
.srv-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.srv-updated {
  color: #64748b;
  font-size: 13px;
}
.srv-btn {
  padding: 8px 16px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  transition: background 0.3s;
}
.srv-btn-primary {
  background: #3498db;
  color: #fff;
}
.srv-btn-primary:hover {
  background: #2980b9;
}
.srv-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.srv-loading {
  text-align: center;
  color: #64748b;
  padding: 60px 0;
}
.srv-card {
  background: #fff;
  border-radius: 8px;
  padding: 18px 20px;
  margin-bottom: 16px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08);
}
.srv-card-title {
  margin: 0 0 16px;
  font-size: 16px;
  color: #2c3e50;
  display: flex;
  align-items: center;
  gap: 8px;
}
.srv-card-title i {
  color: #3498db;
}
.srv-sub {
  font-size: 12px;
  color: #94a3b8;
  font-weight: 400;
}
.srv-grid {
  display: grid;
  row-gap: 16px;
}
.srv-2col {
  grid-template-columns: 1fr 1fr;
  column-gap: 32px;
}
.srv-metric-label {
  font-size: 13px;
  color: #475569;
  margin-bottom: 6px;
}
.srv-metric-value {
  font-size: 13px;
  color: #334155;
  margin-top: 6px;
}
.srv-bar {
  height: 10px;
  background: #e2e8f0;
  border-radius: 5px;
  overflow: hidden;
}
.srv-bar-fill {
  height: 100%;
  background: #2ecc71;
  border-radius: 5px;
  transition: width 0.5s;
}
.srv-bar-fill.memory {
  background: #3498db;
}
.srv-bar-fill.jvm {
  background: #9b59b6;
}
.srv-bar-fill.warn {
  background: #f39c12;
}
.srv-bar-fill.danger {
  background: #e74c3c;
}
.srv-disk {
  margin-bottom: 14px;
}
.srv-disk:last-child {
  margin-bottom: 0;
}
.srv-table {
  width: 100%;
  border-collapse: collapse;
}
.srv-table th,
.srv-table td {
  text-align: left;
  padding: 10px 12px;
  border-bottom: 1px solid #eef2f7;
  font-size: 14px;
}
.srv-table th {
  color: #64748b;
  font-weight: 500;
  background: #f8fafc;
}
.srv-mono {
  font-family: 'Courier New', monospace;
  color: #334155;
}
.srv-count {
  font-weight: 600;
  color: #2ecc71;
}
.srv-count.zero {
  color: #94a3b8;
}
.srv-live {
  color: #e67e22;
  font-weight: 600;
}
@media (max-width: 900px) {
  .srv-2col {
    grid-template-columns: 1fr;
  }
}
</style>