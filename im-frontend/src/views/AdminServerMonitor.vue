<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>服务监控</h2>
        <span class="adm-page-hint">数据每 5 秒自动刷新</span>
      </div>

      <div class="adm-toolbar">
        <span class="adm-page-hint" v-if="lastUpdated">
          <i class="fas fa-clock"></i> 更新于 {{ lastUpdated }}
        </span>
        <button class="adm-btn adm-btn-primary" @click="refresh" :disabled="loading">
          <i class="fas fa-rotate-right"></i> 刷新
        </button>
      </div>

      <div v-if="loading && !server" class="adm-card">
        <div class="adm-loading">
          <span class="adm-spinner"></span>
          <span>正在采集监控数据...</span>
        </div>
      </div>

      <template v-if="server">
        <!-- 系统资源 -->
        <div class="adm-card" style="--i: 0">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-server"></i> 系统资源</h3>
            <span class="adm-card-sub">{{ server.system.os }} · {{ server.system.arch }} · {{ server.system.availableProcessors }} 核</span>
          </div>
          <div class="adm-grid-2">
            <div class="adm-metric">
              <div class="adm-metric-label">CPU 负载（系统 / 进程）</div>
              <div class="adm-bar">
                <div
                  class="adm-bar-fill"
                  :class="barClass(server.system.cpu.systemLoad)"
                  :style="{ width: pct(server.system.cpu.systemLoad) + '%' }"
                ></div>
              </div>
              <div class="adm-metric-value">{{ fmt(server.system.cpu.systemLoad) }}% / {{ fmt(server.system.cpu.processLoad) }}%</div>
            </div>
            <div class="adm-metric">
              <div class="adm-metric-label">物理内存（已用 {{ fmtBytes(server.system.memory.used) }}）</div>
              <div class="adm-bar">
                <div
                  class="adm-bar-fill"
                  :class="barClass(server.system.memory.usedPercent)"
                  :style="{ width: pct(server.system.memory.usedPercent) + '%' }"
                ></div>
              </div>
              <div class="adm-metric-value">{{ fmt(server.system.memory.usedPercent) }}%（共 {{ fmtBytes(server.system.memory.total) }}，剩余 {{ fmtBytes(server.system.memory.free) }}）</div>
            </div>
          </div>
        </div>

        <!-- 磁盘 -->
        <div class="adm-card" style="--i: 1">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-hdd"></i> 磁盘使用</h3>
          </div>
          <div class="adm-metric-stack">
            <div v-for="disk in server.system.disk" :key="disk.path" class="adm-metric">
              <div class="adm-metric-label">磁盘 {{ disk.path }}（已用 {{ fmtBytes(disk.used) }}）</div>
              <div class="adm-bar">
                <div
                  class="adm-bar-fill"
                  :class="barClass(disk.usedPercent)"
                  :style="{ width: pct(disk.usedPercent) + '%' }"
                ></div>
              </div>
              <div class="adm-metric-value">{{ fmt(disk.usedPercent) }}%（共 {{ fmtBytes(disk.total) }}，剩余 {{ fmtBytes(disk.free) }}）</div>
            </div>
          </div>
        </div>

        <!-- JVM -->
        <div class="adm-card" style="--i: 2">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-mug-hot"></i> JVM 堆与 GC</h3>
          </div>
          <div class="adm-grid-2">
            <div class="adm-metric">
              <div class="adm-metric-label">堆内存（已用 {{ fmtBytes(server.jvm.heap.used) }}）</div>
              <div class="adm-bar">
                <div
                  class="adm-bar-fill"
                  :class="barClass(server.jvm.heap.usedPercent)"
                  :style="{ width: pct(server.jvm.heap.usedPercent) + '%' }"
                ></div>
              </div>
              <div class="adm-metric-value">{{ fmt(server.jvm.heap.usedPercent) }}%（已提交 {{ fmtBytes(server.jvm.heap.committed) }} / 最大 {{ fmtBytes(server.jvm.heap.max) }}）</div>
            </div>
            <div class="adm-metric">
              <div class="adm-metric-label">GC</div>
              <div class="adm-metric-value">
                累计次数 <b>{{ server.jvm.gc.collectionCount }}</b>，耗时 <b>{{ (server.jvm.gc.collectionTimeMs / 1000).toFixed(2) }}s</b>
              </div>
            </div>
          </div>
        </div>

        <!-- WebSocket 连接 -->
        <div class="adm-card" style="--i: 3">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-plug"></i> WebSocket 连接数</h3>
            <span class="adm-card-sub">总计 {{ ws.total }} 条连接</span>
          </div>
          <div class="adm-table-wrap">
            <table class="adm-table">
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
                  <td class="adm-mono">{{ ep.channel }}</td>
                  <td>
                    <span class="adm-tag" :class="ep.count === 0 ? 'adm-tag-gray' : 'adm-tag-blue'">{{ ep.count }}</span>
                  </td>
                  <td v-if="ep.channel === '/wss/live-stream'" class="adm-mono">主={{ ep.host ?? 0 }} / 观={{ ep.audience ?? 0 }}</td>
                  <td v-else>—</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </template>
    </div>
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
      api.get('/admin/monitor/server'),
      api.get('/admin/monitor/ws')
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
