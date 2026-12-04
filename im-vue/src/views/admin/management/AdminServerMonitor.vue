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

      <!-- MQ 发送反压 -->
      <div v-if="mq" class="adm-card" style="--i: 4">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-arrows-up-down"></i> MQ 发送反压</h3>
          <span class="adm-card-sub">
            反压{{ mq.enabled ? '已启用' : '已关闭' }} · 消费 lag {{ mq.lagMonitoring ? '采集中' : '不可用' }}
          </span>
        </div>
        <div class="adm-table-wrap">
          <table class="adm-table">
            <thead>
              <tr>
                <th>通道</th>
                <th>在途 / 许可</th>
                <th>近期速率</th>
                <th>发送时延 p50 / p95 / p99</th>
                <th>累计（接受 / 失败 / 拒绝 / 节流）</th>
                <th>消费 lag</th>
                <th>准入档位</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(ch, key) in mq.channels" :key="key">
                <td>
                  <div class="adm-user-name">{{ ch.label }}</div>
                  <div class="adm-user-account adm-mono">{{ key }}</div>
                </td>
                <td>
                  <div class="adm-metric-value" style="margin-top: 0">
                    {{ fmtInt(ch.inFlight) }} / {{ fmtInt(ch.permits) }}（{{ fmt(ch.inFlightPercent) }}%）
                  </div>
                  <div class="adm-bar" style="margin-top: 6px">
                    <div
                      class="adm-bar-fill"
                      :class="barClass(ch.inFlightPercent)"
                      :style="{ width: pct(ch.inFlightPercent) + '%' }"
                    ></div>
                  </div>
                </td>
                <td>
                  <div>{{ fmtInt(ch.recent && ch.recent.acceptedPerSec) }} /s 接受</div>
                  <div class="adm-user-account">{{ fmtInt(ch.recent && ch.recent.succeededPerSec) }} /s 成功</div>
                </td>
                <td class="adm-mono">
                  {{ fmt(ch.recent && ch.recent.p50Ms) }} / {{ fmt(ch.recent && ch.recent.p95Ms) }} /
                  {{ fmt(ch.recent && ch.recent.p99Ms) }} ms
                </td>
                <td>
                  <div>
                    {{ fmtInt(ch.accepted) }} / {{ fmtInt(ch.failed) }} / {{ fmtInt(ch.rejected) }} /
                    {{ fmtInt(ch.throttled) }}
                  </div>
                  <div class="adm-user-account">
                    失败 {{ fmt(ch.failureRatePercent) }}% · 拒绝 {{ fmt(ch.rejectRatePercent) }}%
                  </div>
                </td>
                <td>
                  <span v-if="ch.consumeLag < 0" class="adm-tag adm-tag-gray">N/A</span>
                  <span v-else class="adm-mono">{{ fmtInt(ch.consumeLag) }}</span>
                </td>
                <td>
                  <span class="adm-tag" :class="lagModeClass(ch.lagMode)">{{ ch.lagMode }}</span>
                </td>
              </tr>
            </tbody>
          </table>
          <div v-if="!mq.channels || Object.keys(mq.channels).length === 0" class="adm-empty">暂无 MQ 通道数据</div>
        </div>
      </div>

      <!-- 扇出引擎 -->
      <div v-if="fanout" class="adm-card" style="--i: 5">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-share-nodes"></i> 扇出引擎</h3>
          <span class="adm-card-sub">
            {{ fmtInt(fanout.sinks) }} 个输出 · 已投递 {{ fmtInt(fanout.deliveredFrames) }} 帧
          </span>
        </div>

        <div class="adm-grid-2">
          <div class="adm-metric">
            <div class="adm-metric-label">待派发队列 / 容量</div>
            <div class="adm-bar">
              <div
                class="adm-bar-fill"
                :class="barClass(fanout.liveQueueCapacity ? fanout.readyQueueDepth * 100 / fanout.liveQueueCapacity : 0)"
                :style="{ width: pct(fanout.liveQueueCapacity ? fanout.readyQueueDepth * 100 / fanout.liveQueueCapacity : 0) + '%' }"
              ></div>
            </div>
            <div class="adm-metric-value">
              {{ fmtInt(fanout.readyQueueDepth) }} / {{ fmtInt(fanout.liveQueueCapacity) }}
            </div>
          </div>
          <div class="adm-metric">
            <div class="adm-metric-label">丢弃计数</div>
            <div class="adm-metric-value">
              发送队列溢出 <b>{{ fmtInt(fanout.sinkFramesDropped) }}</b>，分片任务溢出
              <b>{{ fmtInt(fanout.shardTasksDropped) }}</b>
            </div>
            <div style="margin-top: 7px">
              <span
                class="adm-tag"
                :class="fanout.sinkFramesDropped + fanout.shardTasksDropped > 0 ? 'adm-tag-danger' : 'adm-tag-ok'"
              >
                {{ fanout.sinkFramesDropped + fanout.shardTasksDropped > 0 ? '存在丢弃' : '链路健康' }}
              </span>
            </div>
          </div>
        </div>

        <div class="adm-table-wrap" style="margin-top: 16px">
          <table class="adm-table">
            <thead>
              <tr>
                <th>频道</th>
                <th>订阅连接数</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(count, channel) in fanout.channels" :key="channel">
                <td>
                  <div>{{ channelLabel(channel) }}</div>
                  <div class="adm-user-account adm-mono">{{ channel }}</div>
                </td>
                <td>
                  <span class="adm-tag" :class="count === 0 ? 'adm-tag-gray' : 'adm-tag-blue'">{{ count }}</span>
                </td>
              </tr>
            </tbody>
          </table>
          <div v-if="!fanout.channels || Object.keys(fanout.channels).length === 0" class="adm-empty">
            暂无频道订阅数据
          </div>
        </div>

        <div class="adm-table-wrap" style="margin-top: 16px">
          <table class="adm-table">
            <thead>
              <tr>
                <th>合批通道</th>
                <th>房间数</th>
                <th>输出帧数</th>
                <th>下发条数</th>
                <th>采样丢弃</th>
                <th>缓冲中</th>
                <th>淘汰房间</th>
                <th>合批参数</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in batchRows" :key="row.key">
                <td>
                  <div class="adm-user-name">{{ row.name }}</div>
                  <div class="adm-user-account adm-mono">{{ row.stats.frameType }}</div>
                </td>
                <td>{{ fmtInt(row.stats.rooms) }}</td>
                <td>{{ fmtInt(row.stats.frames) }}</td>
                <td>{{ fmtInt(row.stats.frameItems) }}</td>
                <td>{{ fmtInt(row.stats.sampledOut) }}</td>
                <td>{{ fmtInt(row.stats.buffered) }}</td>
                <td>{{ fmtInt(row.stats.roomsEvicted) }}</td>
                <td class="adm-mono">
                  {{ fmtInt(row.stats.flushIntervalMs) }}ms · {{ fmtInt(row.stats.perWindowBudget) }}/窗口 · 帧 ≤
                  {{ fmtInt(row.stats.maxPerFrame) }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import {
  getMonitorServer,
  getMonitorWs,
  getMonitorMq,
  getMonitorFanout
} from '@/api/admin/management/AdminServerMonitor.js'

const server = ref(null)
const ws = ref({ endpoints: [], total: 0 })
const mq = ref(null)
const fanout = ref(null)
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
function fmtInt(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return 'N/A'
  return Number(v).toLocaleString('zh-CN')
}
function lagModeClass(mode) {
  if (mode === 'HARD') return 'adm-tag-danger'
  if (mode === 'SOFT') return 'adm-tag-warn'
  return 'adm-tag-ok'
}
function channelLabel(channel) {
  const ep = (ws.value.endpoints || []).find((item) => item.channel === channel)
  return ep ? ep.label : channel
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

const batchRows = computed(() => {
  if (!fanout.value) return []
  return [
    { key: 'danmaku', name: '弹幕', stats: fanout.value.danmaku || {} },
    { key: 'chat', name: '直播聊天列表', stats: fanout.value.chat || {} }
  ]
})

async function refresh() {
  loading.value = true
  try {
    const [s, w, m, f] = await Promise.all([
      getMonitorServer().catch(() => null),
      getMonitorWs().catch(() => null),
      getMonitorMq().catch(() => null),
      getMonitorFanout().catch(() => null)
    ])
    if (s) server.value = s
    if (w) ws.value = w
    if (m) mq.value = m
    if (f) fanout.value = f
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
