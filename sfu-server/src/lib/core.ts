/**
 * SFU 纯逻辑内核
 *
 * server.ts 负责 mediasoup / ws / http 的生命周期，这里只放「输入 -> 输出」的判定逻辑：
 * 环境参数解析、监听地址选择、端口切分、worker 选路、信封鉴权、配额计数、令牌桶。
 * 抽出来的目的是让这些「出错就黑屏 / 出错就被绕过鉴权」的规则可以直接单测，
 * 本模块不引入 mediasoup、不读全局状态、不启动定时器，因此可以安全地被测试直接 import。
 */
import os from 'node:os'
import { timingSafeEqual } from 'node:crypto'

export interface ListenIp {
  ip: string
  announcedIp?: string
}

/** 环境变量数值解析：非法 / 非正数一律回退，避免 0、NaN、负值把端口段算废 */
export function positiveInt(raw: unknown, fallback: number): number {
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback
}

/**
 * 管理信封判定：Spring 侧的 user 信封固定带 sessionId，浏览器 payload 只落进 payload 字段，
 * 无法伪造顶层 channel/sessionId。因此「channel=admin 且无 sessionId」即代表服务端内部调用。
 * ping 不需要 roomId，其余管理指令必须指定目标房间。
 */
export function isAdminEnvelope(msg: any, adminTypes: ReadonlySet<string>): boolean {
  if (!msg || typeof msg !== 'object') return false
  if (msg.channel !== 'admin' || msg.sessionId != null) return false
  if (!adminTypes.has(msg.type)) return false
  if (msg.type === 'ping') return true
  return msg.roomId != null && msg.roomId !== ''
}

/** 常量时间比较，避免通过响应耗时侧信道逐字节猜测密钥 */
export function safeEqual(a: unknown, b: unknown): boolean {
  const bufA = Buffer.from(String(a ?? ''))
  const bufB = Buffer.from(String(b ?? ''))
  if (bufA.length !== bufB.length) return false
  return timingSafeEqual(bufA, bufB)
}

/**
 * 选择一个可用的局域网 IPv4。
 * 跳过 Docker/虚拟网卡，避免把 172.17.x（容器内地址）或 WSL/VMware 地址当成对外 IP。
 */
export function detectLanIpv4(interfaces: NodeJS.Dict<os.NetworkInterfaceInfo[]>): {
  ip: string
  all: string[]
} {
  const virtualName = /(loopback|docker|veth|br-|virbr|vmnet|vbox|vEthernet|hyper-?v|wsl|tailscale|zerotier|utun|tun|tap|ppp)/i
  const preferred: string[] = []
  const all: string[] = []
  for (const [name, addrs] of Object.entries(interfaces)) {
    for (const addr of addrs || []) {
      if (addr.family !== 'IPv4' || addr.internal) continue
      all.push(`${addr.address}(${name})`)
      if (!virtualName.test(name)) preferred.push(addr.address)
    }
  }
  return { ip: preferred[0] || '', all }
}

/**
 * mediasoup 的 listenIps：
 *  - 显式配置 SFU_LISTEN_IP 时以配置为准
 *  - 只配 announcedIp 时用本机局域网 IP 监听、announcedIp 对外通告
 *  - 都不配时同时监听回环与局域网
 * 配了 0.0.0.0 却没配 announcedIp 属于无效组合（浏览器拿不到可用候选），回退回环并给出提示。
 */
export function buildListenIps(env: {
  listenIp?: string
  announcedIp?: string
  lanIp?: string
}): { listenIps: ListenIp[]; notice?: string } {
  const listenIp = env.listenIp || ''
  const announcedIp = env.announcedIp || ''
  const lanIp = env.lanIp || ''

  if (listenIp) {
    if (listenIp === '0.0.0.0' && !announcedIp) {
      return {
        listenIps: [{ ip: '127.0.0.1' }],
        notice: '[sfu] SFU_LISTEN_IP=0.0.0.0 但未设置 SFU_ANNOUNCED_IP，拿不到可用候选，回退 127.0.0.1',
      }
    }
    const item: ListenIp = { ip: listenIp }
    if (announcedIp) item.announcedIp = announcedIp
    return { listenIps: [item] }
  }
  if (announcedIp) {
    return { listenIps: [{ ip: lanIp || '127.0.0.1', announcedIp }] }
  }
  const items: ListenIp[] = [{ ip: '127.0.0.1' }]
  if (lanIp) items.push({ ip: lanIp })
  return { listenIps: items }
}

/**
 * 「候选地址全是回环」= 只有同一台机器上的浏览器能连上媒体。
 * 单机开发是正常状态，跨机部署一定是配置错误（SFU_ANNOUNCED_IP 未设或仍是 127.0.0.1）。
 */
export function isLoopbackOnly(listenIps: readonly ListenIp[]): boolean {
  const loopback = (ip: string | undefined): boolean => !ip || ip === '127.0.0.1' || ip === '::1'
  return listenIps.every((item) => loopback(item.ip)) && listenIps.every((item) => loopback(item.announcedIp))
}

/**
 * 启动自检：不阻断启动（单机开发本来就允许回环），
 * 但把「生产必错」的配置问题同时在启动日志和 /healthz 的 warnings 里暴露出来。
 */
export function buildStartupWarnings(input: {
  loopbackOnly: boolean
  inContainer: boolean
  announcedIp: string
  announcedIpIsLocal: boolean
  usingDefaultToken: boolean
}): string[] {
  const warnings: string[] = []
  if (input.loopbackOnly) warnings.push('media_loopback_only')
  if (!input.inContainer && input.announcedIp && input.announcedIp !== '0.0.0.0' && !input.announcedIpIsLocal) {
    warnings.push('announced_ip_not_local')
  }
  if (input.inContainer && input.announcedIp === '127.0.0.1') {
    warnings.push('announced_ip_loopback_in_container')
  }
  if (input.usingDefaultToken) warnings.push('default_internal_token')
  return warnings
}

/** 默认按 CPU 留一个核给 Node/系统，最多 4 个 worker；可用 SFU_WORKERS 覆盖 */
export function resolveWorkerCount(rawWorkers: unknown, cpuCount: number): number {
  const fromEnv = Number(rawWorkers || 0)
  if (Number.isFinite(fromEnv) && fromEnv > 0) {
    return Math.min(Math.floor(fromEnv), Math.max(cpuCount, 1))
  }
  return Math.min(Math.max(cpuCount - 1, 1), 4)
}

export interface PortLayout {
  /** 实际生效的 worker 数（不会超过端口总数） */
  workerCount: number
  /** 每个 worker 分到的端口数量 */
  portChunk: number
  /** 单 worker 的 transport 容量：一个 WebRtcTransport 占 1 UDP + 1 TCP 端口 */
  transportsPerWorker: number
}

/** 端口段切分：每个 worker 独占一段 RTC 端口，避免多个 worker 抢同一端口 */
export function computePortLayout(rtcMin: number, rtcMax: number, workerCount: number): PortLayout {
  const total = rtcMax - rtcMin + 1
  const effective = Math.min(workerCount, total)
  const chunk = Math.floor(total / effective)
  return {
    workerCount: effective,
    portChunk: chunk,
    transportsPerWorker: Math.max(1, Math.floor(chunk / 2)),
  }
}

/**
 * worker id -> 端口区间。
 * 最后一个 worker 直接吃到 rtcMax，避免整除余数导致尾段端口永远没人用。
 */
export function portRangeFor(
  id: number,
  layout: PortLayout,
  rtcMin: number,
  rtcMax: number,
): { min: number; max: number } {
  const min = rtcMin + id * layout.portChunk
  const max = id === layout.workerCount - 1 ? rtcMax : rtcMin + (id + 1) * layout.portChunk - 1
  return { min, max }
}

/** worker 选路只需要这几个字段，方便测试直接构造 */
export interface WorkerLoad {
  id: number
  alive: boolean
  rooms: number
  transports: number
}

/**
 * 房间分配到「端口占用最少」的 alive worker（同等负载按 id 稳定排序）。
 * 达到 capacity 的 worker 不再接新房间，避免端口段被占满后新 transport 分配到不可用端口
 * （表现为 ICE gathering 永远不完成、画面全黑）。
 * 返回 failure 供 healthz 暴露（no_alive_worker / port_capacity_exhausted）。
 */
export function pickWorkerEntry<T extends WorkerLoad>(
  workers: readonly T[],
  capacity: number,
): { entry: T | null; failure: string | null } {
  let best: T | null = null
  let saturated = 0
  for (const w of workers) {
    if (!w.alive) continue
    if (w.transports >= capacity) {
      saturated += 1
      continue
    }
    if (!best
      || w.transports < best.transports
      || (w.transports === best.transports && w.rooms < best.rooms)
      || (w.transports === best.transports && w.rooms === best.rooms && w.id < best.id)) {
      best = w
    }
  }
  if (best) return { entry: best, failure: null }
  const alive = workers.filter((w) => w.alive).length
  return {
    entry: null,
    failure: alive === 0 ? 'no_alive_worker' : `port_capacity_exhausted(${saturated}/${alive})`,
  }
}

/**
 * 会话表 key：浏览器连接实例 id（Spring 侧传 WebSocketSession.id），
 * 没有 clientId 时退化为 username（兼容旧版 Spring）。
 * 同名多标签页必须区分，否则「一个标签页退出」会清掉另一个标签页的资源。
 */
export function sessionKey(username: string, clientId: string | null): string {
  return clientId ? `${username}#${clientId}` : username
}

/** 统计某用户还活着的媒体对象数（配额判定用） */
export function ownedCount<T extends { closed: boolean; appData?: any }>(
  map: Map<string, T>,
  username: string,
): number {
  let n = 0
  for (const item of map.values()) {
    if (!item.closed && item.appData?.username === username) n += 1
  }
  return n
}

/** 统计还活着的媒体对象数（房间级容量判定用） */
export function liveCount<T extends { closed: boolean }>(map: Map<string, T>): number {
  let n = 0
  for (const item of map.values()) if (!item.closed) n += 1
  return n
}

export function assertQuota(used: number, limit: number, label: string): void {
  if (used >= limit) throw new Error(`${label}达到上限 ${limit}`)
}

/** mediasoup 侧已关闭但事件回调未清理的残留对象会让配额虚高，计数前先剔除 */
export function pruneClosed<T extends { closed: boolean }>(map: Map<string, T>): void {
  for (const [id, item] of map) if (item.closed) map.delete(id)
}

/**
 * 资源归属校验：所有带 id 的信令都必须证明该对象属于当前 username。
 * username 由 Spring 从已认证的 WebSocketSession 映射取得，客户端无法伪造。
 */
export function ownEntity<T extends { closed: boolean; appData?: any }>(
  map: Map<string, T>,
  id: string,
  username: string,
  kind: 'transport' | 'producer' | 'consumer',
): T {
  const item = map.get(id)
  if (!item || item.closed) throw new Error(`${kind} 不存在或已关闭`)
  if (kind === 'transport') {
    if (item.appData?.username !== username) throw new Error('无权操作该 transport')
    return item
  }
  if (item.appData?.username == null || item.appData.username !== username) {
    throw new Error(`无权操作该 ${kind}`)
  }
  return item
}

/**
 * 断开某个连接实例时，该 transport 是否应被释放。
 * 传入 clientId 时只释放该标签页自己的 transport（同名另一标签页不受影响）；
 * 未传 clientId（旧版 Spring）时退化为按 username 全量释放，保持向后兼容。
 */
export function shouldReleaseTransport(
  owner: { username?: string; clientId?: string | null } | undefined,
  username: string,
  clientId: string | null,
): boolean {
  if (!owner || owner.username !== username) return false
  if (clientId && owner.clientId && owner.clientId !== clientId) return false
  return true
}

/**
 * 「创建后迟迟没有 connect」的 transport 视为废弃：
 * 前端建了 transport 却中途放弃（关标签页、信令超时、ICE 失败）时，
 * 这些对象既不承载媒体也不会自己关闭，只会一直占着 RTC 端口并把配额顶满。
 * 留足 TTL 余量，避免误伤「先批量建两个 transport 再依次 connect」的并发流程。
 */
export function isAbandonedTransport(
  appData: { username?: string; connected?: boolean; createdAt?: number } | undefined,
  username: string,
  now: number,
  ttlMs: number,
): boolean {
  if (!appData || appData.username !== username) return false
  if (appData.connected) return false
  return now - (appData.createdAt || now) >= ttlMs
}

/**
 * 切挡层号越界不报错、直接 clamp 到有效区间：前端挡位表与服务端层数可能因为
 * 「主播中途改了 simulcast 配置」而短暂不一致，此时让请求降级生效比整条切换失败更好。
 */
export function clampSpatialLayer(spatialLayer: number, layerCount: number): number {
  return Math.min(spatialLayer, Math.max(0, layerCount - 1))
}

/** temporalLayer 只允许 0~2（VP8/H264 的时间层数上限） */
export function clampTemporalLayer(temporalLayer: number | undefined): number | undefined {
  return typeof temporalLayer === 'number' ? Math.min(temporalLayer, 2) : undefined
}

export interface TokenBucket {
  tokens: number
  last: number
}

/**
 * 令牌桶取一个令牌。
 * 允许一次性的入房突发（MSG_BURST），只对持续失控流量限速；
 * 固定窗口限速会把开播瞬间的上千条入房信令直接丢掉（表现为大面积黑屏）。
 */
export function takeRateToken(
  bucket: TokenBucket,
  opts: { ratePerSec: number; burst: number; now: number },
): boolean {
  const elapsedSec = Math.max(0, (opts.now - bucket.last) / 1000)
  bucket.last = opts.now
  bucket.tokens = Math.min(opts.burst, bucket.tokens + elapsedSec * opts.ratePerSec)
  if (bucket.tokens >= 1) {
    bucket.tokens -= 1
    return true
  }
  return false
}
