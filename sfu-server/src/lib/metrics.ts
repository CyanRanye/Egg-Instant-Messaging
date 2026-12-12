/**
 * 健康快照 / Prometheus 指标的纯渲染逻辑。
 *
 * server.ts 只负责采集运行期数据，这里负责「数据 -> 状态 / 文本」的换算，
 * 便于直接断言状态机（down / degraded / ok）与指标文本格式。
 */

/**
 * 状态推导：
 *  - down：没有任何存活 worker，媒体面彻底不可用 → 编排层应重启容器
 *  - degraded：还能服务存量房间，但已无法接新房间（端口耗尽 / worker 重建放弃 / 正在下线）
 *  - ok：正常
 */
export function deriveHealthStatus(input: {
  aliveWorkers: number
  gaveUp: boolean
  draining: boolean
  shuttingDown: boolean
  noCapacity: boolean
}): 'down' | 'degraded' | 'ok' {
  if (input.aliveWorkers === 0) return 'down'
  const degraded = input.draining || input.shuttingDown || input.gaveUp || input.noCapacity
  return degraded ? 'degraded' : 'ok'
}

/** 单 worker 在容量上的饱和判断：达到 transportsPerWorker 即视为满 */
export function hasPortCapacity(workers: readonly { alive: boolean; transports: number }[], capacity: number): boolean {
  const alive = workers.filter((w) => w.alive)
  if (alive.length === 0) return false
  return alive.some((w) => w.transports < capacity)
}

export interface MetricsInput {
  draining: boolean
  workersTotal: number
  workersAlive: number
  rooms: number
  sessions: number
  transports: number
  producers: number
  consumers: number
  signalingTotal: number
  signalingErrors: number
  rateLimited: number
  malformed: number
  deniedAdmin: number
  rejectedDraining: number
  uptimeSec: number
}

/**
 * Prometheus 文本格式指标。
 * 只输出计数与容量，不含房间名、用户名、token 等敏感信息；
 * 目的是让「限速丢信令 / worker 降级 / 房间数」可以被告警，而不是只能盯日志。
 */
export function renderMetrics(m: MetricsInput): string {
  const lines = [
    '# HELP sfu_up 进程是否可服务（1=是）',
    '# TYPE sfu_up gauge',
    `sfu_up ${m.workersAlive > 0 ? 1 : 0}`,
    '# HELP sfu_draining 是否处于下线流程',
    '# TYPE sfu_draining gauge',
    `sfu_draining ${m.draining ? 1 : 0}`,
    '# HELP sfu_workers_total worker 总数',
    '# TYPE sfu_workers_total gauge',
    `sfu_workers_total ${m.workersTotal}`,
    '# HELP sfu_workers_alive 存活 worker 数',
    '# TYPE sfu_workers_alive gauge',
    `sfu_workers_alive ${m.workersAlive}`,
    '# HELP sfu_rooms 当前房间数',
    '# TYPE sfu_rooms gauge',
    `sfu_rooms ${m.rooms}`,
    '# HELP sfu_sessions 当前内部会话数',
    '# TYPE sfu_sessions gauge',
    `sfu_sessions ${m.sessions}`,
    '# HELP sfu_transports 当前 transport 数（约等于占用的端口对数）',
    '# TYPE sfu_transports gauge',
    `sfu_transports ${m.transports}`,
    '# HELP sfu_producers 当前 producer 数',
    '# TYPE sfu_producers gauge',
    `sfu_producers ${m.producers}`,
    '# HELP sfu_consumers 当前 consumer 数',
    '# TYPE sfu_consumers gauge',
    `sfu_consumers ${m.consumers}`,
    '# HELP sfu_signaling_total 收到的信令总数',
    '# TYPE sfu_signaling_total counter',
    `sfu_signaling_total ${m.signalingTotal}`,
    '# HELP sfu_signaling_errors 处理失败的信令数',
    '# TYPE sfu_signaling_errors counter',
    `sfu_signaling_errors ${m.signalingErrors}`,
    '# HELP sfu_rate_limited 被限速丢弃的消息数',
    '# TYPE sfu_rate_limited counter',
    `sfu_rate_limited ${m.rateLimited}`,
    '# HELP sfu_malformed 非法 JSON 消息数',
    '# TYPE sfu_malformed counter',
    `sfu_malformed ${m.malformed}`,
    '# HELP sfu_denied_admin 被拒绝的伪造管理指令数',
    '# TYPE sfu_denied_admin counter',
    `sfu_denied_admin ${m.deniedAdmin}`,
    '# HELP sfu_rejected_draining 下线期间被拒绝的请求数',
    '# TYPE sfu_rejected_draining counter',
    `sfu_rejected_draining ${m.rejectedDraining}`,
    '# HELP sfu_uptime_seconds 进程运行秒数',
    '# TYPE sfu_uptime_seconds gauge',
    `sfu_uptime_seconds ${m.uptimeSec}`,
  ]
  return `${lines.join('\n')}\n`
}
