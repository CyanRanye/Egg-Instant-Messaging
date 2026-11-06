<template>
  <div class="danmaku-stage" ref="stageRef" aria-hidden="true">
    <div
      v-for="item in items"
      :key="item.id"
      class="danmaku-item"
      :class="{ 'is-host': item.isHost }"
      :style="{
        top: item.top + 'px',
        '--travel': item.travel + 'px',
        animationDuration: item.duration + 's',
      }"
      @animationend="remove(item.id)"
    >
      {{ item.text }}
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'

/**
 * 弹幕飘屏层：白色粗体、从右向左匀速飞过视频画面。
 *
 * 只暴露两个可调项（按需求精简）：
 * - maxOnScreen：同屏上限，满了挤掉最早的一条 —— 保证弹幕持续流动，而不是整帧被丢；
 * - speed：飞行速度（px/秒），越大越快。
 *
 * 弹幕内容只有正文，不挂任何昵称 / 账户号（与 B 站一致）：
 * 发送者是谁由聊天列表承载，飘屏只负责「话」本身。
 *
 * 按 clientId 去重：自己发的消息会在本地先飘一条，服务端帧回显同一条时直接跳过，
 * 避免「本地一条 + 回显一条」的重复。
 */
const props = defineProps({
  /** 同屏最多同时存在的弹幕条数 */
  maxOnScreen: { type: Number, default: 20 },
  /** 飞行速度，像素/秒 */
  speed: { type: Number, default: 120 },
  /** 轨道高度（像素），决定垂直方向能排几条 */
  trackHeight: { type: Number, default: 34 },
})

const items = ref([])
const stageRef = ref(null)

let seq = 0
let trackCount = 8
/** 每条轨道的「空闲时间点」（performance.now() 基准） */
let tracks = new Array(trackCount).fill(0)
let measureCtx = null
/** 每条弹幕的兜底定时器：id → timerId；弹幕移除时同步清理，避免长直播下句柄只增不减 */
const timers = new Map()
/** 已上屏的 clientId，用于去重；Map 保证插入顺序，超量时淘汰最早的 */
const seenClients = new Map()

const FONT = 'bold 16px "PingFang SC", "Microsoft YaHei", system-ui, sans-serif'

function measure(text) {
  if (!text) return 0
  if (!measureCtx) {
    measureCtx = document.createElement('canvas').getContext('2d')
  }
  measureCtx.font = FONT
  return measureCtx.measureText(text).width
}

/** 同一个 clientId 只上屏一次 */
function acceptClientId(clientId) {
  if (!clientId) return true
  if (seenClients.has(clientId)) return false
  seenClients.set(clientId, true)
  if (seenClients.size > 300) {
    const oldest = seenClients.keys().next().value
    seenClients.delete(oldest)
  }
  return true
}

/** 舞台高度变化时重建轨道；已有弹幕让它自然飞完，不清空 */
function syncTracks() {
  const height = stageRef.value ? stageRef.value.clientHeight : 0
  // 轨道数跟着可用高度走，最少 3 条、最多 20 条，避免竖屏或小窗时挤成一团
  const next = Math.max(3, Math.min(20, Math.floor(height / props.trackHeight)))
  if (next !== trackCount) {
    trackCount = next
    const previous = tracks
    tracks = new Array(trackCount).fill(0)
    for (let i = 0; i < Math.min(previous.length, tracks.length); i++) {
      tracks[i] = previous[i]
    }
  }
}

/**
 * 投递一条弹幕。调用方无需判重 —— clientId 去重、同屏上限与轨道占用都在这里处理。
 * @param {{text?:string, message?:string, clientId?:string, isHost?:boolean}} message
 */
function push(message) {
  const text = String(message?.text || message?.message || '').trim()
  if (!text) return
  if (!stageRef.value) return
  if (!acceptClientId(message?.clientId)) return

  // 同屏上限：满了挤掉最早的一条，保证新弹幕还能进来。
  // 直接丢弃新消息会让洪峰下的飘屏整体卡住（一帧 20 条全被丢），反而更糟。
  // 走 remove() 而不是 shift()，顺便把该条的兜底定时器一起清掉
  while (items.value.length >= props.maxOnScreen) {
    const oldest = items.value[0]
    if (!oldest) break
    remove(oldest.id)
  }

  const now = performance.now()
  let track = 0
  for (let i = 0; i < trackCount; i++) {
    if (tracks[i] <= now) {
      track = i
      break
    }
    if (tracks[i] < tracks[track]) {
      track = i
    }
  }

  const stageWidth = stageRef.value.clientWidth || 640
  const width = measure(text) + 20
  // 起点在舞台右边界外，终点在左边界外，总距离即两者之和
  const travel = stageWidth + width
  const duration = travel / Math.max(20, props.speed)

  const id = ++seq
  items.value.push({
    id,
    text,
    isHost: !!message?.isHost,
    top: track * props.trackHeight,
    travel,
    duration,
  })
  tracks[track] = now + duration * 1000

  // 后台标签页动画可能被节流、animationend 不触发，定时器兜底清理
  timers.set(id, setTimeout(() => remove(id), duration * 1000 + 300))
}

/**
 * 移除一条弹幕：先清理它的兜底定时器，再从列表摘除。
 * 幂等 —— animationend 与兜底定时器同时触发时，第二次找不到 id 直接返回。
 */
function remove(id) {
  const timer = timers.get(id)
  if (timer !== undefined) {
    clearTimeout(timer)
    timers.delete(id)
  }
  const index = items.value.findIndex((item) => item.id === id)
  if (index >= 0) {
    items.value.splice(index, 1)
  }
}

/** 关闭弹幕时立即清场，避免残留的弹幕继续飞 */
function clear() {
  items.value = []
  tracks = new Array(trackCount).fill(0)
  timers.forEach((timer) => clearTimeout(timer))
  timers.clear()
}

function onResize() {
  syncTracks()
}

onMounted(() => {
  syncTracks()
  window.addEventListener('resize', onResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', onResize)
  timers.forEach((timer) => clearTimeout(timer))
  timers.clear()
})

defineExpose({ push, clear })
</script>

<style scoped>
.danmaku-stage {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  z-index: 5;
}

.danmaku-item {
  position: absolute;
  left: 100%;
  padding: 2px 8px;
  white-space: nowrap;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.4;
  color: #fff;
  /* 白字在亮画面上会糊掉，描边 + 投影保证任何背景都可读 */
  text-shadow:
    0 1px 2px rgba(0, 0, 0, 0.95),
    0 0 5px rgba(0, 0, 0, 0.75),
    0 0 1px rgba(0, 0, 0, 0.9);
  animation-name: danmaku-fly;
  animation-timing-function: linear;
  animation-fill-mode: forwards;
  will-change: transform;
}

.danmaku-item.is-host {
  color: #ffd54f;
}

@keyframes danmaku-fly {
  from {
    transform: translateX(0);
  }
  to {
    transform: translateX(calc(-1 * var(--travel)));
  }
}
</style>
