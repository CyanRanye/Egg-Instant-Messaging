/**
 *  SFU 媒体服务（mediasoup）
 *  - 仅作为媒体面：Router / WebRtcTransport / Producer / Consumer 均在 Worker 内
 *  - 作为内部 WS Server，仅接受 Spring Boot（内部通道）的连接
 *  - 浏览器端媒体信令统一由 Spring 全中转，本服务不直接对浏览器开放信令
 *  - 客户端媒体信令统一由 Spring 全中转，本服务不直接对客户端开放信令
 *
 * 内部信封协议：
 *  用户信令（Spring -> Node）: { channel: 'user', requestId, sessionId, clientId?, roomId, type, payload }
 *  管理信令（Spring -> Node）: { channel: 'admin', requestId, roomId?, type }   // type ∈ close_room / ping
 *  响应（Node -> Spring）: { requestId, ok: true, data } | { requestId, ok: false, error }
 *  推送（Node -> Spring）: { event: 'node', type, roomId, username, data }
 *    type ∈ new_producer / producer_closed / consumer_added / stream_ended
 *
 *  - sessionId：用户名，资源归属鉴权与配额都按它计
 *  - clientId：浏览器连接实例（Spring 的 WebSocketSession.id），区分同名多标签页；
 *  - GET /healthz：健康检查（同端口），返回 worker / 房间 / 端口负载，down 时 503
 *
 * 生命周期：
 *  - 房间按 roomId 建 Router，最后一次信令时间记在 room.lastActiveAt
 *  - 会话（sessions）随内部通道断开而清空，清空且空闲超过 ROOM_IDLE_TTL 的房间由定时器回收
 *  - 内部通道双向心跳：ws ping/pong（本服务）+ 应用层 ping（Spring 侧），用于发现半开连接
 *
 * 信令类型：
 *  get_router_rtp_capabilities / create_webrtc_transport / connect_transport / produce /
 *  consume / resume / set_preferred_layers / close_producer / leave_room / get_producers
 *  - create_webrtc_transport：payload.role = 'producer' | 'consumer'，用于区分初始出站码率
 *  - produce：payload.appData 会合并进 Producer.appData（主播用 tiers 上报各层信息）
 *  - consume：payload.preferredLayers 指定观众入房时的初始清晰度挡位
 *  - set_preferred_layers：观众端手动切挡，作用于其自己的 consumer
 */
import mediasoup from 'mediasoup';
import { WebSocketServer } from 'ws';
import { timingSafeEqual } from 'node:crypto';
import { createServer } from 'node:http';
import { existsSync } from 'node:fs';
import os from 'node:os';
import type { IncomingMessage, ServerResponse } from 'node:http';
import type { WebSocket as WsSocket } from 'ws';

/**
 * ws 连接上的运行期附加字段（心跳 / 令牌桶 / 告警节流）。
 * 统一在这里声明，避免在各处用 (socket as any) 破坏类型检查。
 */
declare module 'ws' {
  interface WebSocket {
    isAlive?: boolean;
    rateBucket?: { tokens: number; last: number };
    rateWarnedAt?: number;
    badJsonWarnedAt?: number;
  }
}

/** 媒体对象的归属信息：鉴权与配额都按它计数 */
interface TransportAppData {
  username: string;
  role: 'producer' | 'consumer';
  createdAt: number;
  connected: boolean;
  clientId: string | null;
}

interface ProducerAppData {
  username?: string;
  transportId?: string;
  tiers?: unknown;
  [key: string]: unknown;
}

interface ConsumerAppData {
  username?: string;
  producerId?: string;
  transportId?: string;
  clientId?: string | null;
  [key: string]: unknown;
}

/** 从 mediasoup 官方 API 推导类型，避免依赖内部 d.ts 路径 */
type MediaWorker = Awaited<ReturnType<typeof mediasoup.createWorker>>;
type MediaRouter = Awaited<ReturnType<MediaWorker['createRouter']>>;
type MediaTransport = Awaited<ReturnType<MediaRouter['createWebRtcTransport']>>;
type MediaProducer = Awaited<ReturnType<MediaTransport['produce']>>;
type MediaConsumer = Awaited<ReturnType<MediaTransport['consume']>>;

interface SessionRecord {
  username: string;
  clientId: string | null;
  socket: WsSocket;
}

interface Room {
  roomId: string;
  workerId: number;
  router: MediaRouter;
  transports: Map<string, MediaTransport>;
  producers: Map<string, MediaProducer>;
  consumers: Map<string, MediaConsumer>;
  sessions: Map<string, SessionRecord>;
  created: number;
  lastActiveAt: number;
  closing: boolean;
}

interface WorkerEntry {
  id: number;
  worker: MediaWorker;
  alive: boolean;
  rooms: number;
  transports: number;
  portMin: number;
  portMax: number;
  respawnGaveUp: boolean;
}

interface ListenIp {
  ip: string;
  announcedIp?: string;
}

type SignalHandler = (
  room: Room,
  // 浏览器 payload 是动态 JSON：入口处按各信令自行校验，类型停在这一层
  payload: any,
  username: string,
  clientId: string | null,
) => Promise<unknown>;

type OutboundMessage = Record<string, unknown>;

const INTERNAL_WS_PORT = Number(process.env.SFU_WS_PORT || 3350);
const ENV_LISTEN_IP = process.env.SFU_LISTEN_IP || '';
const ENV_ANNOUNCED_IP = process.env.SFU_ANNOUNCED_IP || '';
const RTC_MIN_PORT = Number(process.env.SFU_RTC_MIN_PORT || 40000);
const RTC_MAX_PORT = Number(process.env.SFU_RTC_MAX_PORT || 49999);
/**
 * 诊断观测开关：默认关闭。
 * 每个 producer / consumer 各建一个 10 秒定时器并逐包打日志，观众数一多
 * 就是「1000 个定时器 + stdout 瓶颈」，只在排障时通过 SFU_DEBUG_STATS=1 打开。
 */
const DEBUG_STATS = process.env.SFU_DEBUG_STATS === '1';
/** 管理类信令：只能以 admin 信封进入，且不与用户信令共用处理分支 */
const ADMIN_TYPES = new Set(['close_room', 'ping']);

function positiveInt(raw: unknown, fallback: number): number {
  const n = Number(raw);
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
}

/**
 * 房间与内部通道的生命周期参数。
 *
 * - 空房间（没有任何 Spring 会话）保留 {@link ROOM_IDLE_TTL_MS} 后回收：
 *   给前端短重连留窗口，同时保证「主播关了浏览器但没发 leave_room」不会永久占着 Router 和 RTC 端口。
 * - 心跳用于发现半开连接：TCP keepalive 默认两小时，连接假死时双方都以为通道正常，
 *   信令只会静默丢失。Node 每 HEARTBEAT 发一次 ws ping，两轮无 pong 即断开；
 *   Spring 侧另有应用层 ping（见 SfuInternalClient.heartbeatLoop），双向兜底。
 */
const ROOM_IDLE_TTL_MS = positiveInt(process.env.SFU_ROOM_IDLE_TTL_SEC, 60) * 1000;
const ROOM_SWEEP_INTERVAL_MS = positiveInt(process.env.SFU_ROOM_SWEEP_INTERVAL_SEC, 30) * 1000;
const HEARTBEAT_INTERVAL_MS = positiveInt(process.env.SFU_HEARTBEAT_SEC, 25) * 1000;
/**
 * 「创建后迟迟没有 connect」的 transport 视为废弃：前端建了 transport 却中途放弃
 * （关标签页、信令超时、IceCandidate 失败）时，这些对象会一直占着 RTC 端口。
 * 留足 60s 余量，避免误伤「先批量建两个 transport 再依次 connect」的并发流程。
 */
const ABANDONED_TRANSPORT_TTL_MS = positiveInt(process.env.SFU_ABANDONED_TRANSPORT_TTL_SEC, 60) * 1000;

/**
 * 日志分级：默认只打印「每个媒体对象一行」的摘要。
 *  - SFU_LOG_SIGNALS=1：逐条信令（type/user/room），排障时用
 *  - SFU_LOG_MEDIA=1：ICE 候选完整列表、ICE/DTLS 每次状态跳变，会泄露内网 IP 且随观众数线性增长
 * 默认关闭是因为这两类日志是「每个观众都要打一遍」，1000 人房间会直接把 stdout 打满并阻塞事件循环。
 */
const LOG_SIGNALS = process.env.SFU_LOG_SIGNALS === '1';
const LOG_MEDIA = process.env.SFU_LOG_MEDIA === '1';

/**
 * 内部通道单连接消息速率上限（条/秒）。
 * Spring 与 SFU 之间是一条复用连接，观众入房高峰会有瞬时突发（每人数条信令），
 * 因此默认值留得比较宽；它的作用只是挡住「失控循环」把 event loop 打满，不是业务限流。
 */
const MSG_RATE_PER_SEC = positiveInt(process.env.SFU_MSG_RATE_PER_SEC, 1000);
/**
 * 瞬时突发额度（条）。
 * 定时开播时上千观众会在 1 秒内同时建 transport / consume，固定窗口限速会把超额信令直接丢掉，
 * 前端只能等 15s 超时重试（表现为开播瞬间大面积黑屏）。令牌桶允许一次性的入房突发，
 * 只对持续失控流量限速。
 */
const MSG_BURST = positiveInt(process.env.SFU_MSG_BURST, Math.max(MSG_RATE_PER_SEC * 3, 3000));
/** 单条内部消息上限：rtpParameters/rtpCapabilities 通常几 KB，1 MiB 足够，默认值(100 MiB)过大 */
const MAX_PAYLOAD_BYTES = positiveInt(process.env.SFU_MAX_PAYLOAD_BYTES, 1024 * 1024);
/** worker 连续重建失败上限：超过后不再重试并标记降级，由 healthz + 编排层介入 */
const WORKER_RESPAWN_MAX = positiveInt(process.env.SFU_WORKER_RESPAWN_MAX, 8);
/** 优雅退出的最长等待，超时强制退出（避免 worker.close 卡住导致容器杀不掉） */
const SHUTDOWN_GRACE_MS = positiveInt(process.env.SFU_SHUTDOWN_GRACE_SEC, 5) * 1000;
/**
 * 下线通知窗口：收到 SIGTERM 后先向所有房间推送 sfu_draining，
 * 给前端时间主动断开并进入重连，再关闭 Router / worker。
 * 部署升级时前端因此表现为「秒级重连」，而不是画面停在最后一帧直到手动刷新。
 */
const DRAIN_GRACE_MS = positiveInt(process.env.SFU_DRAIN_SEC, 3) * 1000;

/**
 * 资源配额：正常单人只需 1 个发送 + 1 个接收 transport，默认值留足重连余量，
 * 主要用于挡住「重复 consume 放大下行带宽」与「无限建 transport 耗尽 RTC 端口」。
 */
const LIMITS = {
  transportsPerUser: positiveInt(process.env.SFU_MAX_TRANSPORTS_PER_USER, 12),
  transportsPerRoom: positiveInt(process.env.SFU_MAX_TRANSPORTS_PER_ROOM, 2000),
  producersPerUser: positiveInt(process.env.SFU_MAX_PRODUCERS_PER_USER, 4),
  producersPerRoom: positiveInt(process.env.SFU_MAX_PRODUCERS_PER_ROOM, 32),
  // 语音房全员开麦时每人要订阅其他所有麦位：MAX_ROOM_USERS=26 → 最多 25 路。
  // 旧默认 16 会让 18 人以上的语音房开始报「consumer 达到上限」。
  consumersPerUser: positiveInt(process.env.SFU_MAX_CONSUMERS_PER_USER, 32),
};

/**
 * 管理信封判定：Spring 侧的 user 信封固定带 sessionId，浏览器 payload 只落进 payload 字段，
 * 无法伪造顶层 channel/sessionId。因此「channel=admin 且无 sessionId」即代表服务端内部调用。
 * ping 不需要 roomId，其余管理指令必须指定目标房间。
 */
function isAdminEnvelope(msg: any): boolean {
  if (msg.channel !== 'admin' || msg.sessionId != null) return false;
  if (!ADMIN_TYPES.has(msg.type)) return false;
  if (msg.type === 'ping') return true;
  return msg.roomId != null && msg.roomId !== '';
}

/**
 * 选择一个可用的局域网 IPv4。
 * 跳过 Docker/虚拟网卡，避免把 172.17.x（容器内地址）或 WSL/VMware 地址当成对外 IP。
 */
function detectLanIpv4(): { ip: string; all: string[] } {
  const virtualName = /(loopback|docker|veth|br-|virbr|vmnet|vbox|vEthernet|hyper-?v|wsl|tailscale|zerotier|utun|tun|tap|ppp)/i;
  const preferred = [];
  const all = [];
  const interfaces = os.networkInterfaces();
  for (const [name, addrs] of Object.entries(interfaces)) {
    for (const addr of addrs || []) {
      if (addr.family !== 'IPv4' || addr.internal) continue;
      all.push(`${addr.address}(${name})`);
      if (!virtualName.test(name)) preferred.push(addr.address);
    }
  }
  return { ip: preferred[0] || '', all };
}

const { ip: LAN_IP, all: ALL_IPV4 } = detectLanIpv4();

/**
 * mediasoup 的 listenIps：
 *  - 显式配置 SFU_LISTEN_IP 时以配置为准
 */
function buildListenIps(): ListenIp[] {
  if (ENV_LISTEN_IP) {
    if (ENV_LISTEN_IP === '0.0.0.0' && !ENV_ANNOUNCED_IP) {
      console.warn('[sfu] SFU_LISTEN_IP=0.0.0.0 但未设置 SFU_ANNOUNCED_IP，拿不到可用候选，回退 127.0.0.1');
      return [{ ip: '127.0.0.1' }];
    }
    const item: ListenIp = { ip: ENV_LISTEN_IP };
    if (ENV_ANNOUNCED_IP) item.announcedIp = ENV_ANNOUNCED_IP;
    return [item];
  }
  if (ENV_ANNOUNCED_IP) {
    return [{ ip: LAN_IP || '127.0.0.1', announcedIp: ENV_ANNOUNCED_IP }];
  }
  const items = [{ ip: '127.0.0.1' }];
  if (LAN_IP) items.push({ ip: LAN_IP });
  return items;
}

const LISTEN_IPS = buildListenIps();
/**
 * 「候选地址全是回环」= 只有同一台机器上的浏览器能连上媒体。
 * 单机开发是正常状态，跨机部署一定是配置错误（SFU_ANNOUNCED_IP 未设或仍是 127.0.0.1），
 * 表现为观众端 ICE 一直 gathering、画面全黑且没有任何错误提示，因此必须在启动时就喊出来。
 */
const LOOPBACK_ONLY = LISTEN_IPS.every((item) => item.ip === '127.0.0.1' || item.ip === '::1')
  && LISTEN_IPS.every((item) => !item.announcedIp || item.announcedIp === '127.0.0.1' || item.announcedIp === '::1');
/**
 * 内部信令通道共享密钥
 * 本服务的管理类信令（close_room）不做业务鉴权，只要连上通道即可关闭任意房间
 * 因此通道本身必须是可信的
 * 改这里时必须同步修改 Nacos 的 im 配置 `im.sfu.token`，两处必须完全相同
 * 否则 im-business 的握手会被拒绝
 */
const DEFAULT_INTERNAL_TOKEN = 'eim-dev-sfu-token';
/** 允许用环境变量覆盖默认密钥；生产必须设置，且与 Nacos 的 im.sfu.token 保持一致 */
const INTERNAL_TOKEN = process.env.SFU_INTERNAL_TOKEN || DEFAULT_INTERNAL_TOKEN;
const USING_DEFAULT_TOKEN = INTERNAL_TOKEN === DEFAULT_INTERNAL_TOKEN;

/** 容器内看不到宿主机网卡，不能用本机网卡列表校验 announcedIp */
const IN_CONTAINER = existsSync('/.dockerenv') || process.env.SFU_IN_CONTAINER === '1';
const LOCAL_IPV4_SET = new Set(ALL_IPV4.map((item) => String(item).split('(')[0]));

/**
 * 启动自检：不阻断启动（单机开发本来就允许回环），但把「生产必错」的配置问题
 * 同时在启动日志和 /healthz 的 warnings 里暴露出来，避免只能靠黑屏现象反推配置。
 */
const STARTUP_WARNINGS: string[] = [];
if (LOOPBACK_ONLY) STARTUP_WARNINGS.push('media_loopback_only');
if (!IN_CONTAINER && ENV_ANNOUNCED_IP && ENV_ANNOUNCED_IP !== '0.0.0.0' && !LOCAL_IPV4_SET.has(ENV_ANNOUNCED_IP)) {
  STARTUP_WARNINGS.push('announced_ip_not_local');
}
if (IN_CONTAINER && ENV_ANNOUNCED_IP === '127.0.0.1') {
  STARTUP_WARNINGS.push('announced_ip_loopback_in_container');
}
if (USING_DEFAULT_TOKEN) STARTUP_WARNINGS.push('default_internal_token');

/** 轻量运行计数：/metrics 直接输出，不引入 prom-client 之类的额外依赖 */
const STATS = {
  signalingTotal: 0,
  signalingErrors: 0,
  rateLimited: 0,
  malformed: 0,
  deniedAdmin: 0,
  rejectedDraining: 0,
};

/** 常量时间比较，避免通过响应耗时侧信道逐字节猜测密钥 */
function safeEqual(a: unknown, b: unknown): boolean {
  const bufA = Buffer.from(String(a ?? ''));
  const bufB = Buffer.from(String(b ?? ''));
  if (bufA.length !== bufB.length) return false;
  return timingSafeEqual(bufA, bufB);
}

const WORKER_COUNT = resolveWorkerCount();
const WORKER_PORT_TOTAL = RTC_MAX_PORT - RTC_MIN_PORT + 1;
const EFFECTIVE_WORKER_COUNT = Math.min(WORKER_COUNT, WORKER_PORT_TOTAL);
const WORKER_PORT_CHUNK = Math.floor(WORKER_PORT_TOTAL / EFFECTIVE_WORKER_COUNT);
/**
 * 单 worker 的 transport 容量：一个 WebRtcTransport 同时占用 1 个 UDP + 1 个 TCP 端口，
 * 所以容量上限取端口段的一半。超过后 pickWorker 会跳过该 worker，宁可拒绝新建房间，
 * 也不要让新 transport 分配到已经被占满的端口段（表现为 ICE 一直 gathering、画面全黑）。
 */
const TRANSPORTS_PER_WORKER = Math.max(1, Math.floor(WORKER_PORT_CHUNK / 2));
let shuttingDown = false;
/** 已收到下线信号：新房间/新信令一律拒绝，存量房间等待前端重连后关闭 */
let draining = false;

/** 默认按 CPU 留一个核给 Node/系统，最多 4 个 worker；可用 SFU_WORKERS 覆盖 */
function resolveWorkerCount() {
  const fromEnv = Number(process.env.SFU_WORKERS || 0);
  if (Number.isFinite(fromEnv) && fromEnv > 0) {
    return Math.min(Math.floor(fromEnv), Math.max(os.cpus().length, 1));
  }
  return Math.min(Math.max(os.cpus().length - 1, 1), 4);
}

/** 每个 worker 独占一段 RTC 端口，避免多个 worker 抢同一端口 */
function portRangeFor(id: number): { min: number; max: number } {
  const min = RTC_MIN_PORT + id * WORKER_PORT_CHUNK;
  const max = id === EFFECTIVE_WORKER_COUNT - 1
    ? RTC_MAX_PORT
    : RTC_MIN_PORT + (id + 1) * WORKER_PORT_CHUNK - 1;
  return { min, max };
}

const workers: WorkerEntry[] = [];
const rooms = new Map<string, Room>();
const pendingRooms = new Map<string, Promise<Room>>();

async function createWorkerEntry(id: number): Promise<WorkerEntry> {
  const { min, max } = portRangeFor(id);
  const w = await mediasoup.createWorker({
    rtcMinPort: min,
    rtcMaxPort: max,
    logLevel: (process.env.SFU_LOG_LEVEL || 'warn') as any,
    logTags: ['info', 'ice', 'dtls', 'rtp', 'srtp', 'rtcp'] as any,
  });
  const entry: WorkerEntry = {
    id,
    worker: w,
    alive: true,
    rooms: 0,
    // 负载计数：transports 直接等于占用的端口对数，比「房间数」更贴近真实容量
    transports: 0,
    portMin: min,
    portMax: max,
    respawnGaveUp: false,
  };
  w.on('died', (error) => {
    if (shuttingDown) return;
    console.error(`[sfu] worker ${id} 已死亡: ${error?.message || error}`);
    handleWorkerDeath(entry).catch((e) => console.error(`[sfu] worker ${id} 死亡处理失败: ${e.message}`));
  });
  console.log(`[sfu] worker ${id} 就绪 pid=${w.pid} rtc端口=${min}-${max}`);
  return entry;
}

/**
 * worker 死亡：Router 不能跨 worker 迁移，只能把该 worker 上的房间全部结束，
 * 让 Spring 通知客户端重新进房；随后在后台重建同 id 的 worker。
 */
async function handleWorkerDeath(entry: WorkerEntry): Promise<void> {
  entry.alive = false;
  const affected = [...rooms.values()].filter((room) => room.workerId === entry.id);
  for (const room of affected) {
    try {
      // 带上 worker_failed 原因：Spring 据此结束房间业务状态（Redis 元数据 / 观众计数 / 通知观众），
      // 否则重建 worker 后房间列表还在、观众看到的是黑屏
      pushToRoom(room.roomId, 'stream_ended', { reason: 'worker_failed' });
    } catch (e: any) {
      console.warn(`[sfu] 通知房间 ${room.roomId} 失败: ${e.message}`);
    }
    await destroyRoom(room, 'worker 死亡');
  }
  entry.rooms = 0;
  entry.transports = 0;
  console.warn(`[sfu] worker ${entry.id} 失效，已清理房间 ${affected.length} 个，2s 后重建`);
  setTimeout(() => respawnWorker(entry.id, 0), 2000);
}

/**
 * 重建 worker：失败按指数退避重试，超过 {@link WORKER_RESPAWN_MAX} 次后放弃。
 * 放弃不是「什么都不做」——entry 会保持 alive=false，healthz 转为 degraded，
 * 让编排层（或人）发现「进程还活着但媒体面已经废了」，而不是无限重生一个注定失败的 worker。
 */
async function respawnWorker(id: number, attempt: number): Promise<void> {
  if (shuttingDown) return;
  if (attempt > WORKER_RESPAWN_MAX) {
    const stale = workers.find((w) => w.id === id);
    if (stale) {
      stale.alive = false;
      stale.respawnGaveUp = true;
    }
    console.error(`[sfu] worker ${id} 重建失败已达上限 ${WORKER_RESPAWN_MAX} 次，停止重试；`
      + 'healthz 已降级，请检查 mediasoup 原生依赖后重启进程');
    return;
  }
  try {
    const fresh = await createWorkerEntry(id);
    const idx = workers.findIndex((w) => w.id === id);
    if (idx >= 0) {
      workers[idx] = fresh;
    } else {
      workers.push(fresh);
    }
    console.log(`[sfu] worker ${id} 已重建 pid=${fresh.worker.pid}`);
  } catch (e: any) {
    const next = attempt + 1;
    console.error(`[sfu] worker ${id} 重建失败(第 ${next} 次): ${e.message}`);
    setTimeout(() => respawnWorker(id, next), Math.min(30000, 2000 * next));
  }
}

/** 上一次 pickWorker 失败的原因，供 healthz 暴露（端口耗尽 / worker 全死） */
let lastPickFailure: string | null = null;

/**
 * 房间分配到「端口占用最少」的 alive worker（同等负载按 id 稳定排序）。
 * 旧实现按房间数分配：1 人房与 1000 人房权重相同，容易把大房间全堆到一个 worker 上。
 * 达到 {@link TRANSPORTS_PER_WORKER} 的 worker 不再接新房间，避免端口段被占满后
 * 新 transport 分配到不可用端口（ICE gathering 永远不完成）。
 */
function pickWorker(): WorkerEntry | null {
  let best = null;
  let saturated = 0;
  for (const w of workers) {
    if (!w.alive) continue;
    if (w.transports >= TRANSPORTS_PER_WORKER) {
      saturated += 1;
      continue;
    }
    if (!best
      || w.transports < best.transports
      || (w.transports === best.transports && w.rooms < best.rooms)
      || (w.transports === best.transports && w.rooms === best.rooms && w.id < best.id)) {
      best = w;
    }
  }
  if (best) {
    lastPickFailure = null;
  } else {
    const alive = workers.filter((w) => w.alive).length;
    lastPickFailure = alive === 0
      ? 'no_alive_worker'
      : `port_capacity_exhausted(${saturated}/${alive})`;
  }
  return best;
}

for (let i = 0; i < EFFECTIVE_WORKER_COUNT; i++) {
  try {
    workers.push(await createWorkerEntry(i));
  } catch (e: any) {
    console.error(`[sfu] worker ${i} 创建失败: ${e.message}`);
  }
}
if (workers.length === 0) {
  console.error('[sfu] 没有可用的 mediasoup worker，退出');
  process.exit(1);
}
console.log(`[sfu] worker 池就绪: ${workers.length}/${EFFECTIVE_WORKER_COUNT}，`
  + `端口 ${workers.map((w) => `${w.portMin}-${w.portMax}`).join(' / ')}`);

/**
 * VP8/VP9 保留在后面，仅在浏览器不支持 H264 时兜底
 */
const mediaCodecs = [
  { kind: 'audio', mimeType: 'audio/opus', clockRate: 48000, channels: 2 },
  { kind: 'video', mimeType: 'video/H264', clockRate: 90000, parameters: { 'packetization-mode': 1, 'profile-level-id': '4d0032', 'level-asymmetry-allowed': 1, 'x-google-start-bitrate': 2500 } },
  { kind: 'video', mimeType: 'video/VP8', clockRate: 90000, parameters: { 'x-google-start-bitrate': 2500 } },
  { kind: 'video', mimeType: 'video/VP9', clockRate: 90000, parameters: { 'profile-id': 2, 'x-google-start-bitrate': 2500 } },
];

/** roomId -> { workerId, router, transports, producers, consumers, sessions } */
async function getOrCreateRoom(roomId: string): Promise<Room> {
  if (draining) throw new Error('sfu 正在下线，暂不接受新房间');
  const existingRoom = rooms.get(roomId);
  if (existingRoom) return existingRoom;
  const creatingRoom = pendingRooms.get(roomId);
  if (creatingRoom) return creatingRoom;
  const target = pickWorker();
  if (!target) throw new Error(`没有可用的 SFU worker（${lastPickFailure || 'unknown'}）`);
  const creating = (async () => {
    const router = await target.worker.createRouter({ mediaCodecs: mediaCodecs as any });
    if (!target.alive) {
      try {
        await router.close();
      } catch (e: any) {
        console.warn(`[sfu] 关闭失效 worker 上的新 router 失败: ${e.message}`);
      }
      throw new Error('SFU worker 已失效，请重试');
    }
    const room: Room = {
      roomId,
      workerId: target.id,
      router,
      transports: new Map(),
      producers: new Map(),
      consumers: new Map(),
      sessions: new Map(),
      created: Date.now(),
      // 最后一次收到该房间信令 / 会话变化的时间，空房间回收只看这个时间戳
      lastActiveAt: Date.now(),
      // 防止并发销毁（回收定时器、leave_room、管理指令可能同时命中同一个房间）
      closing: false,
    };
    rooms.set(roomId, room);
    target.rooms += 1;
    console.log(`[sfu] 房间 ${roomId} 已创建 (worker=${target.id}, router 数: ${rooms.size})`);
    return room;
  })();
  pendingRooms.set(roomId, creating);
  try {
    return await creating;
  } finally {
    pendingRooms.delete(roomId);
  }
}

/**
 * 会话表：key 为「浏览器连接实例 id」（Spring 侧传 WebSocketSession.id），
 * 没有 clientId 时退化为 username（兼容旧版 Spring）。
 *
 * 旧实现是 username -> socket，同名多标签页会互相覆盖，导致
 * 「一个标签页退出 → releaseUserResources 按 username 清掉另一个标签页的 transport」。
 * 现在按连接实例区分，username 只用于资源归属鉴权（同一个人多端权限相同）。
 */
function sessionKey(username: string, clientId: string | null): string {
  return clientId ? `${username}#${clientId}` : username;
}

/** 通知 Node 主动事件给指定房间内某 username 的所有连接（事件经内部通道由 Spring 路由回浏览器） */
function pushToUser(roomId: string, username: string, type: string, data: unknown): void {
  const room = rooms.get(roomId);
  if (!room) return;
  for (const session of room.sessions.values()) {
    if (session.username !== username) continue;
    reply(session.socket, { event: 'node', type, roomId, username, data });
  }
}

function pushToRoom(roomId: string, type: string, data: unknown): void {
  const room = rooms.get(roomId);
  if (!room) return;
  for (const session of room.sessions.values()) {
    reply(session.socket, { event: 'node', type, roomId, username: session.username, data });
  }
}

// ==================== 房间生命周期 ====================

/** 每次收到该房间的信令都刷新活跃时间，空房间回收据此计时 */
function touchRoom(room: Room): void {
  room.lastActiveAt = Date.now();
}

/**
 * 释放某个连接实例名下的媒体资源。
 * 传入 clientId 时只释放该标签页自己的 transport（同名另一标签页不受影响）；
 * 未传 clientId（旧版 Spring）时退化为按 username 全量释放，保持向后兼容。
 *
 * transport.close() 会级联关闭其上的 producer / consumer，这里额外做一次同步剔除，
 * 避免 transport 关闭是异步的、配额在短时间内仍按旧对象计数。
 */
function releaseUserResources(room: Room, username: string, clientId: string | null): void {
  for (const [id, transport] of [...room.transports]) {
    const owner = (transport.appData || {}) as unknown as Partial<TransportAppData>;
    if (owner.username !== username) continue;
    if (clientId && owner.clientId && owner.clientId !== clientId) continue;
    try {
      transport.close();
    } catch (e: any) {
      console.warn(`[sfu] 关闭 transport ${id.slice(0, 8)} 失败: ${e.message}`);
    }
    room.transports.delete(id);
  }
  pruneRoom(room);
}

/**
 * 销毁房间：Router 关闭后其下所有 transport / producer / consumer 一并释放。
 * 先从 rooms 摘除，后续信令会重新建房间，不会拿到正在关闭的 router。
 */
async function destroyRoom(room: Room, reason: string): Promise<void> {
  if (room.closing) return;
  room.closing = true;
  rooms.delete(room.roomId);
  const entry = workers.find((w) => w.id === room.workerId);
  if (entry) entry.rooms = Math.max(0, entry.rooms - 1);
  room.sessions.clear();
  try {
    await room.router.close();
  } catch (e: any) {
    console.warn(`[sfu] 关闭房间 ${room.roomId} 的 router 失败: ${e.message}`);
  }
  console.log(`[sfu] 房间 ${room.roomId} 已销毁 (原因: ${reason}, worker=${room.workerId}, 剩余 ${rooms.size} 个)`);
}

/**
 * 内部通道断开：该连接承载的所有用户都已失联，先摘除会话。
 *
 * 这里**不立刻关闭 transport**：媒体面是 UDP/DTLS，独立于信令通道，
 * Spring 只是短暂抖动时观众画面仍然正常；立刻销毁会造成一次无谓的全体断流。
 * 会话清空后房间进入空闲态，由 sweepRooms() 在 ROOM_IDLE_TTL 后统一回收，
 * 泄漏窗口因此被限制在分钟级，而不再是「直到进程退出」。
 */
function detachSocket(socket: WsSocket): number {
  let affected = 0;
  for (const room of rooms.values()) {
    let removed = false;
    for (const [key, session] of [...room.sessions]) {
      if (session.socket !== socket) continue;
      room.sessions.delete(key);
      removed = true;
    }
    if (removed) {
      touchRoom(room);
      affected += 1;
    }
  }
  return affected;
}

/** 房间所属的 worker 条目（用于维护端口负载计数） */
function workerOf(room: Room): WorkerEntry | null {
  return workers.find((w) => w.id === room.workerId) || null;
}

/** 空闲房间回收：只回收「没有任何会话且超过 TTL」的房间，有观众的房间永不误杀 */
async function sweepRooms(): Promise<void> {
  const now = Date.now();
  for (const room of [...rooms.values()]) {
    if (room.closing) continue;
    if (room.router.closed) {
      await destroyRoom(room, 'router 已关闭');
      continue;
    }
    if (room.sessions.size > 0) continue;
    const idleMs = now - room.lastActiveAt;
    if (idleMs < ROOM_IDLE_TTL_MS) continue;
    await destroyRoom(room, `空闲 ${Math.round(idleMs / 1000)}s`);
  }
  // 顺带校正各 worker 的负载计数：创建/关闭是增量维护的，异常路径下可能与实际有偏差，
  // 而配额决策依赖它（偏差累积会让 worker 被误判为「已满」或「很空」）
  recountWorkerLoad();
}

/** 以 rooms 的实际内容为准重算 worker 负载，纠正增量计数的漂移 */
function recountWorkerLoad(): void {
  for (const w of workers) {
    w.rooms = 0;
    w.transports = 0;
  }
  for (const room of rooms.values()) {
    const entry = workers.find((w) => w.id === room.workerId);
    if (!entry) continue;
    entry.rooms += 1;
    entry.transports += liveCount(room.transports);
  }
}

const roomSweeper = setInterval(() => {
  sweepRooms().catch((e) => console.error(`[sfu] 空闲房间回收失败: ${e.message}`));
}, ROOM_SWEEP_INTERVAL_MS);
// 不阻止进程退出：进程能否存活由内部 WS 与 worker 决定
roomSweeper.unref();

// ==================== 信令处理 ====================

/** 回写内部通道：连接关闭时不抛异常，避免 async 回调里出现未捕获的 rejection */
function reply(socket: WsSocket | null | undefined, message: OutboundMessage): void {
  if (!socket || socket.readyState !== 1) return;
  try {
    socket.send(JSON.stringify(message));
  } catch (e: any) {
    console.warn(`[sfu] 回写内部通道失败: ${e.message}`);
  }
}

/** mediasoup 侧已关闭但事件回调未清理的残留对象会让配额虚高，计数前先剔除 */
function pruneRoom(room: Room): void {
  for (const [id, item] of room.transports) if (item.closed) room.transports.delete(id);
  for (const [id, item] of room.producers) if (item.closed) room.producers.delete(id);
  for (const [id, item] of room.consumers) if (item.closed) room.consumers.delete(id);
}

function ownedCount<T extends { closed: boolean; appData?: any }>(map: Map<string, T>, username: string): number {
  let n = 0;
  for (const item of map.values()) {
    if (!item.closed && item.appData?.username === username) n += 1;
  }
  return n;
}

function liveCount<T extends { closed: boolean }>(map: Map<string, T>): number {
  let n = 0;
  for (const item of map.values()) if (!item.closed) n += 1;
  return n;
}

function assertQuota(used: number, limit: number, label: string): void {
  if (used >= limit) throw new Error(`${label}达到上限 ${limit}`);
}

/**
 * 资源归属校验：所有带 id 的信令都必须证明该对象属于当前 username。
 * username 由 Spring 从已认证的 WebSocketSession 映射取得，客户端无法伪造。
 */
function ownTransport(room: Room, transportId: string, username: string): MediaTransport {
  const transport = room.transports.get(transportId);
  if (!transport || transport.closed) throw new Error('transport 不存在或已关闭');
  if (transport.appData?.username !== username) throw new Error('无权操作该 transport');
  return transport;
}

function ownProducer(room: Room, producerId: string, username: string): MediaProducer {
  const producer = room.producers.get(producerId);
  if (!producer || producer.closed) throw new Error('producer 不存在或已关闭');
  if (producer.appData?.username == null || producer.appData.username !== username) {
    throw new Error('无权操作该 producer');
  }
  return producer;
}

function ownConsumer(room: Room, consumerId: string, username: string): MediaConsumer {
  const consumer = room.consumers.get(consumerId);
  if (!consumer || consumer.closed) throw new Error('consumer 不存在或已关闭');
  if (consumer.appData?.username == null || consumer.appData.username !== username) {
    throw new Error('无权操作该 consumer');
  }
  return consumer;
}

async function handleGetRouterRtpCapabilities(room: Room, _payload: any): Promise<{ rtpCapabilities: unknown }> {
  return { rtpCapabilities: room.router.rtpCapabilities };
}

/** 「回环候选」告警只打一次，避免每个观众建 transport 都刷一行 */
let loopbackWarned = false;

async function handleCreateWebRtcTransport(room: Room, payload: any, username: string, clientId: string | null): Promise<unknown> {
  pruneRoom(room);
  // 先清掉该用户「建了很久却从未 connect」的废弃 transport：这类对象既不承载媒体，
  // 也不会自己关闭，只会一直占着 RTC 端口并把配额顶满（60s 内不动，避免误伤并发建连）
  const now = Date.now();
  for (const [id, old] of [...room.transports]) {
    const oldAppData = (old.appData || {}) as unknown as Partial<TransportAppData>;
    if (oldAppData.username !== username || oldAppData.connected) continue;
    if (now - (oldAppData.createdAt || now) < ABANDONED_TRANSPORT_TTL_MS) continue;
    try {
      old.close();
    } catch (e: any) {
      console.warn(`[sfu] 关闭废弃 transport ${id.slice(0, 8)} 失败: ${e.message}`);
    }
    room.transports.delete(id);
    console.log(`[sfu] 清理 ${username} 的废弃 transport ${id.slice(0, 8)}（创建后未 connect）`);
  }
  assertQuota(ownedCount(room.transports, username), LIMITS.transportsPerUser, '每用户 transport 数');
  assertQuota(liveCount(room.transports), LIMITS.transportsPerRoom, '单房间 transport 数');
  const role = payload?.role === 'consumer' ? 'consumer' : 'producer'
  // initialAvailableOutgoingBitrate 是带宽估计的**起点**，不是上限：
  // 观众端可按 4~6Mbps 起步（覆盖 1080p 起始画面），主播端上行估计高一些以便快速爬升
  const initialBitrate = role === 'consumer' ? 6000000 : 8000000
  // 只传 WebRtcTransportOptions 里真实存在的字段：
  // score / producerScore / consumerScore / maxSctpMessageSize 都不在该类型里，
  // Router.createWebRtcTransport 解构时会静默丢弃，写了也等于没写（SCTP 未开启时相关参数一律无意义）
  const transport = await room.router.createWebRtcTransport({
    listenIps: LISTEN_IPS,
    enableUdp: true,
    enableTcp: true,
    preferUdp: true,
    initialAvailableOutgoingBitrate: initialBitrate,
  });
  transport.appData = { username, role, createdAt: now, connected: false, clientId };
  bindTransportEvents(room, transport.id, transport);
  room.transports.set(transport.id, transport);
  const entry = workerOf(room);
  if (entry) entry.transports += 1;
  if (LOG_SIGNALS) {
    console.log(`[sfu] ${username} 创建 transport ${transport.id.slice(0, 8)} (房间 ${room.roomId})`);
  }
  // 关键诊断：ICE 候选里是否是 127.0.0.1。若全是 127.0.0.1，跨机观众一定黑屏。
  // 默认只打协议与数量（候选里含内网 IP，逐条打印既泄露拓扑又随观众数线性增长）
  const protocols = [...new Set(transport.iceCandidates.map((c) => c.protocol))].join('/');
  const loopbackOnly = transport.iceCandidates.length > 0
    && transport.iceCandidates.every((c) => c.ip === '127.0.0.1' || c.ip === '::1');
  if (LOG_MEDIA || loopbackOnly) {
    console.log(`[sfu] transport ${transport.id.slice(0, 8)} ICE 候选: `
      + `${transport.iceCandidates.map((c) => `${c.protocol}:${c.ip}:${c.port}`).join(', ')}`);
  } else {
    console.log(`[sfu] transport ${transport.id.slice(0, 8)} ICE 候选 ${transport.iceCandidates.length} 个 (${protocols})`);
  }
  if (loopbackOnly && !loopbackWarned) {
    // 每个 transport 都提示一次会把日志淹掉，只提示第一例
    loopbackWarned = true;
    console.warn('[sfu] 警告：ICE 候选只有回环地址，只有本机浏览器能连上；'
      + '跨机直播必须设置 SFU_ANNOUNCED_IP 为浏览器可达的宿主机 IP');
  }
  return {
    transportId: transport.id,
    iceParameters: transport.iceParameters,
    iceCandidates: transport.iceCandidates,
    dtlsParameters: transport.dtlsParameters,
  };
}

async function handleConnectTransport(room: Room, payload: any, username: string): Promise<unknown> {
  const { transportId, dtlsParameters } = payload ?? {};
  const transport = ownTransport(room, transportId, username);
  if (!dtlsParameters || typeof dtlsParameters !== 'object') {
    throw new Error('connect_transport 缺少 dtlsParameters');
  }
  if (!Array.isArray(dtlsParameters.fingerprints) || dtlsParameters.fingerprints.length === 0) {
    throw new Error('connect_transport 的 dtlsParameters.fingerprints 不能为空');
  }
  // 幂等：前端超时重试时会重复发 connect，mediasoup 对已连接 transport 再次 connect 会抛错，
  // 直接返回成功让重试方拿到与原请求一致的结果
  if (transport.appData?.connected) return { reused: true };
  await transport.connect({ dtlsParameters });
  // 标记已握手：后续清理逻辑据此区分「真正在用的 transport」与「建了就丢的残留」
  transport.appData = { ...(transport.appData || {}), connected: true };
  return {};
}

async function handleProduce(room: Room, payload: any, username: string, _clientId: string | null): Promise<unknown> {
  const { transportId, kind, rtpParameters, appData } = payload ?? {};
  const transport = ownTransport(room, transportId, username);
  if (kind !== 'audio' && kind !== 'video') throw new Error('produce 的 kind 必须是 audio 或 video');
  if (!rtpParameters || typeof rtpParameters !== 'object') throw new Error('produce 缺少 rtpParameters');
  // 结构校验失败必须在 mediasoup 之前拦下：它抛的是原生层错误，信息量大且会带着内部类型细节返回给浏览器
  if (!Array.isArray(rtpParameters.codecs) || rtpParameters.codecs.length === 0) {
    throw new Error('produce 的 rtpParameters.codecs 不能为空');
  }
  const encodings = rtpParameters.encodings;
  if (!Array.isArray(encodings) || encodings.length === 0) {
    throw new Error('produce 的 rtpParameters.encodings 不能为空');
  }
  // simulcast 最多 3 层（hi/mid/lo）：多出来的层既不被前端使用，又会让 SFU 白白多分配发送队列
  if (encodings.length > 3) throw new Error('produce 的 simulcast 层数最多 3 层');
  pruneRoom(room);

  // 幂等：同一 transport 上同 kind 已有存活 producer 时直接复用，
  // 避免前端超时重试造成重复推流
  const existing = [...room.producers.values()].find((p) => !p.closed
    && p.appData?.username === username
    && p.appData?.transportId === transport.id
    && p.kind === kind);
  if (existing) return { id: existing.id, reused: true };

  assertQuota(ownedCount(room.producers, username), LIMITS.producersPerUser, '每用户 producer 数');
  assertQuota(liveCount(room.producers), LIMITS.producersPerRoom, '单房间 producer 数');

  // 合并客户端 appData（主播在此上报 simulcast 各层信息），服务端归属字段后置写入，
  // 防止客户端 appData 覆盖 username / transportId
  const producer = await transport.produce({
    kind,
    rtpParameters,
    appData: { ...(appData || {}), username, transportId: transport.id },
  });
  room.producers.set(producer.id, producer);
  const layerCount = producer.kind === 'video' ? (producer.rtpParameters.encodings?.length || 1) : 0;
  console.log(`[sfu] ${username} 推流 producer ${producer.id.slice(0, 8)} kind=${kind} 层数=${layerCount} (房间 ${room.roomId})`);

  // mediasoup v3 公开事件里没有 'close'（只有内部 '@close'），统一改用 observer.close，
  // 保证 map 与统计定时器真正释放，配额计数才不会虚高
  let producerStatsTimer: NodeJS.Timeout | null = null;
  const releaseProducer = () => {
    room.producers.delete(producer.id);
    if (producerStatsTimer) {
      clearInterval(producerStatsTimer);
      producerStatsTimer = null;
    }
  };
  producer.observer.on('close', releaseProducer);
  producer.on('transportclose', releaseProducer);

  // RTP 收发观测：仅在 DEBUG_STATS 下挂监听与定时器，默认关闭避免随观众数线性增长的开销
  if (DEBUG_STATS) {
    producer.on('score', (score) => {
      console.log(`[sfu] producer ${producer.id.slice(0, 8)} score=${JSON.stringify(score)}`);
    });
    // 硬统计：每 10 秒打印主播推送上行的字节数（100% 判断 RTP 是否真实到达服务端）
    producerStatsTimer = setInterval(async () => {
      try {
        const stats = (await producer.getStats()) as any[];
        // mediasoup RtpStreamStats 用 byteCount 表示累计字节数（非 bytesSent）
        const sent = stats.reduce((a, s) => a + (s.byteCount || s.bytesSent || 0), 0);
        const bps = stats.reduce((a, s) => a + (s.bitrate || 0), 0);
        console.log(`[sfu] producer ${producer.id.slice(0, 8)} bytes=${sent} bitrate=${bps}`);
      } catch (e: any) {}
    }, 10000);
  }

  // 通知房间内其他用户：有新的 Producer 可订阅（同一用户多标签页只推一次）
  const notified = new Set();
  for (const session of room.sessions.values()) {
    if (session.username === username || notified.has(session.username)) continue;
    notified.add(session.username);
    pushToUser(room.roomId, session.username, 'new_producer', {
      id: producer.id, // 与 get_producers 返回结构保持一致，观众端按 info.id 订阅
      producerId: producer.id,
      kind: producer.kind,
      producerUsername: username,
      layerCount,
      tiers: producer.appData?.tiers ?? null,
    });
  }
  return { id: producer.id };
}

async function handleConsume(room: Room, payload: any, username: string, clientId: string | null): Promise<unknown> {
  const { transportId, producerId, rtpCapabilities, preferredLayers } = payload ?? {};
  const transport = ownTransport(room, transportId, username);
  const producer = room.producers.get(producerId);
  if (!producer || producer.closed) throw new Error('producer 不存在或已关闭');
  pruneRoom(room);

  // 幂等：同一观众在同一 transport 上重复订阅同一 producer 时复用原 consumer。
  // 前端 15s 超时重试、new_producer 与 get_producers 并发都可能导致重复 consume，
  // 不复用会让同一路流被转发多次，直接放大下行带宽。
  const existing = [...room.consumers.values()].find((c) => !c.closed
    && c.appData?.username === username
    && c.appData?.transportId === transport.id
    && c.appData?.producerId === producerId);
  if (existing) {
    return {
      producerId,
      id: existing.id,
      kind: existing.kind,
      rtpParameters: existing.rtpParameters,
      reused: true,
    };
  }

  assertQuota(ownedCount(room.consumers, username), LIMITS.consumersPerUser, '每用户 consumer 数');
  if (!rtpCapabilities || typeof rtpCapabilities !== 'object'
    || !Array.isArray(rtpCapabilities.codecs) || rtpCapabilities.codecs.length === 0) {
    throw new Error('consume 缺少有效的 rtpCapabilities');
  }
  if (!room.router.canConsume({ producerId, rtpCapabilities })) {
    throw new Error('客户端 rtpCapabilities 与该 producer 不兼容');
  }
  // 观众端入房即按当前清晰度挡位拉流，避免“先拉最高层再降”的一次画质抖动
  const wantsLayers = preferredLayers
    && Number.isInteger(preferredLayers.spatialLayer)
    && preferredLayers.spatialLayer >= 0;
  const consumer = await transport.consume({
    producerId,
    rtpCapabilities,
    paused: false,
    ...(wantsLayers ? { preferredLayers } : {}),
  });
  room.consumers.set(consumer.id, consumer);
  consumer.appData = { username, producerId, transportId: transport.id, clientId };
  // 日志按 producer 的编码层数记录：consumer 的 encodings 在 simulcast 下恒为 1 项，
  // 用它打印会把三层直播显示成「层数=1」
  const layers = producer.rtpParameters.encodings?.length || 1;
  if (LOG_SIGNALS) {
    console.log(`[sfu] ${username} 订阅 consumer ${consumer.id} <- producer ${producerId} 层数=${layers}${wantsLayers ? ` 首选层=${preferredLayers.spatialLayer}` : ''} (房间 ${room.roomId})`);
  }

  // 公开事件没有 'close'，用 observer.close 统一释放 map 与定时器
  let consumerStatsTimer: NodeJS.Timeout | null = null;
  const releaseConsumer = () => {
    room.consumers.delete(consumer.id);
    if (consumerStatsTimer) {
      clearInterval(consumerStatsTimer);
      consumerStatsTimer = null;
    }
  };
  consumer.observer.on('close', releaseConsumer);
  consumer.on('transportclose', releaseConsumer);
  consumer.on('producerclose', releaseConsumer);

  // RTP 收发观测：仅在 DEBUG_STATS 下挂监听与定时器，默认关闭避免每个观众一个 10 秒定时器
  if (DEBUG_STATS) {
    consumer.on('score', (score) => {
      console.log(`[sfu] consumer ${consumer.id.slice(0, 8)} score=${JSON.stringify(score)}`);
    });
    // 硬统计：每 10 秒打印服务端下发给观众的字节数（判断转发是否真正进行）
    consumerStatsTimer = setInterval(async () => {
      try {
        const stats = (await consumer.getStats()) as any[];
        const sent = stats.reduce((a, s) => a + (s.byteCount || s.bytesSent || 0), 0);
        const bps = stats.reduce((a, s) => a + (s.bitrate || 0), 0);
        console.log(`[sfu] consumer ${consumer.id.slice(0, 8)} bytes=${sent} bitrate=${bps}`);
      } catch (e: any) {}
    }, 10000);
  }

  // 通知 per-producer 的订阅变化（可让主播侧了解被订阅情况；前端可忽略）
  pushToUser(room.roomId, producer.appData.username as string, 'consumer_added', {
    consumerId: consumer.id,
    username,
  });

  return {
    producerId,
    id: consumer.id,
    kind: consumer.kind,
    rtpParameters: consumer.rtpParameters,
  };
}

async function handleResume(room: Room, payload: any, username: string): Promise<unknown> {
  const { consumerId } = payload ?? {};
  const consumer = ownConsumer(room, consumerId, username);
  await consumer.resume();
  if (LOG_SIGNALS) console.log(`[sfu] consumer ${consumerId.slice(0, 8)} 已 resume`);
  return {};
}

/**
 * 观众端手动切换清晰度挡位。
 *  - setPreferredLayers 的 spatialLayer 只接受数字，没有「取消首选层」的用法；
 *  - worker 对 spatialLayer > 最大层 会 clamp 到最大层（Consumer.cpp）；
 *  - 不传 preferredLayers 时 worker 默认值即为最大层。
 *  因此观众端的「自动」挡位 = 传最大层索引，等价于默认行为，并保留拥塞时的自动降层。
 *  注意 preferredLayers 是「上限」而非硬锁：网络变差时 mediasoup 仍会自动往下掉层。
 */
async function handleSetPreferredLayers(room: Room, payload: any, username: string): Promise<unknown> {
  const { consumerId, spatialLayer, temporalLayer } = payload ?? {};
  const consumer = ownConsumer(room, consumerId, username);
  if (consumer.kind !== 'video') return { consumerId, applied: false, reason: 'audio consumer 无空间层概念' };
  if (!Number.isInteger(spatialLayer) || spatialLayer < 0) throw new Error('spatialLayer 必须是非负整数');
  if (temporalLayer !== undefined && (!Number.isInteger(temporalLayer) || temporalLayer < 0)) {
    throw new Error('temporalLayer 必须是非负整数');
  }

  // 层数必须看 producer 的 encodings：simulcast 的 consumer 只转发一个空间层，
  // 其 rtpParameters.encodings 恒为 1 项，用它判断会把三层直播误判成「未启用 simulcast」，
  // 导致清晰度切换永远返回 applied:false
  const boundProducer = room.producers.get(consumer.producerId)
    || room.producers.get(consumer.appData?.producerId as string);
  const layerCount = (boundProducer && !boundProducer.closed
    ? (boundProducer.rtpParameters.encodings?.length || 1)
    : 1);
  if (layerCount <= 1) {
    // 主播未开 simulcast：只有一层，切挡无意义
    return { consumerId, applied: false, reason: 'producer 未启用 simulcast', layerCount };
  }
  // 层号越界不报错、直接 clamp 到有效区间：前端挡位表与服务端层数可能因为
  // 「主播中途改了 simulcast 配置」而短暂不一致，此时让请求降级生效比整条切换失败更好
  const wanted = Math.min(spatialLayer, layerCount - 1);
  const temporal = typeof temporalLayer === 'number' ? Math.min(temporalLayer, 2) : undefined;

  await consumer.setPreferredLayers({
    spatialLayer: wanted,
    ...(temporal !== undefined ? { temporalLayer: temporal } : {}),
  });
  // 立刻请求一个关键帧，避免切层后要等 1~2 秒下一个 I 帧才刷新（表现为画面糊/花屏）
  await consumer.requestKeyFrame().catch(() => {});
  console.log(`[sfu] consumer ${consumerId.slice(0, 8)} 挡位切换 -> spatialLayer=${wanted}`
    + `${temporal !== undefined ? ` temporalLayer=${temporal}` : ''} (共 ${layerCount} 层)`);
  return { consumerId, spatialLayer: wanted, layerCount, clamped: wanted !== spatialLayer };
}

async function handleCloseProducer(room: Room, payload: any, username: string): Promise<unknown> {
  const { producerId } = payload ?? {};
  const producer = ownProducer(room, producerId, username);
  producer.close();
  room.producers.delete(producerId);
  // 主动停流必须通知观众关闭本地 consumer：否则观众的 consumer 还挂在 transport 上，
  // 画面停在最后一帧、也不会有任何提示（mediasoup 的 consumer 不会因为 producer 关闭自动通知浏览器）
  pushToRoom(room.roomId, 'producer_closed', {
    id: producerId,
    producerId,
    kind: producer.kind,
    producerUsername: username,
  });
  return {};
}

/**
 * 用户离开房间：只释放该连接实例名下的传输（同名多标签页互不影响），
 * 随后移除该实例的会话，房间在 TTL 后由 sweepRooms 回收。
 */
async function handleLeaveRoom(room: Room, _payload: any, username: string, clientId: string | null): Promise<unknown> {
  pruneRoom(room);
  releaseUserResources(room, username, clientId);
  if (clientId) {
    room.sessions.delete(sessionKey(username, clientId));
    // 该用户可能还有别的标签页在这个房间：只有最后一个实例离开才算真正离开
    const stillHere = [...room.sessions.values()].some((s) => s.username === username);
    if (!stillHere) room.sessions.delete(username);
  } else {
    room.sessions.delete(username);
  }
  // 会话变化同样算活跃，房间随后由 sweepRooms() 在 TTL 后回收
  touchRoom(room);
  return {};
}

/** 拉取当前房间内可订阅的 Producer 列表（不含自己，供晚进房的观众补齐画面） */
async function handleGetProducers(room: Room, _payload: any, username: string): Promise<unknown> {
  pruneRoom(room);
  const producers = [];
  for (const producer of room.producers.values()) {
    if (producer.appData?.username === username) continue;
    producers.push({
      id: producer.id,
      kind: producer.kind,
      username: producer.appData?.username,
      // 观众端据此渲染清晰度挡位：层数决定可选项，tiers 提供各层标签/分辨率
      layerCount: producer.kind === 'video' ? (producer.rtpParameters.encodings?.length || 1) : 0,
      tiers: producer.appData?.tiers ?? null,
    });
  }
  return { producers };
}

async function handleCloseRoom(roomId: string): Promise<void> {
  const room = rooms.get(roomId);
  if (!room) return;
  // 通知房间内所有人直播结束，随后销毁 Router 触发全部 transport/producer/consumer 清理
  pushToRoom(roomId, 'stream_ended', { reason: 'host_left' });
  await destroyRoom(room, 'host_left');
}

function bindTransportEvents(room: Room, transportId: string, transport: MediaTransport): void {
  // mediasoup v3 的 TransportEvents 里没有公开的 'close'，用 observer.close 才能真正释放
  transport.observer.on('close', () => {
    if (room.transports.delete(transportId)) {
      const entry = workerOf(room);
      if (entry) entry.transports = Math.max(0, entry.transports - 1);
    }
  });
  // ---- 媒体面状态观测 ----
  // ICE 候选交换在连接建立后会持续产生状态跳变，默认只在 DEBUG 下逐条打印；
  // DTLS 只关心 failed/closed，正常握手不刷屏
  transport.on('icestatechange', (state) => {
    if (LOG_MEDIA) console.log(`[sfu] transport ${transportId.slice(0, 8)} ICE: ${state}`);
  });
  transport.on('dtlsstatechange', (state) => {
    if (LOG_MEDIA || state === 'failed' || state === 'closed') {
      console.log(`[sfu] transport ${transportId.slice(0, 8)} DTLS: ${state}`);
    }
  });
  // mediasoup 的 WebRtcTransportEvents 类型里没有公开 'connectionstatechange'，
  // 但运行时 Transport 基类会发出该事件；这里用 any 绑定，保证 failed 终态能被捕获
  (transport as any).on('connectionstatechange', (state: string) => {
    if (state === 'failed') {
      // ICE failed 是终态（不会自行恢复）：不主动关闭就会一直占着端口与转发资源，
      // 观众端则因为 consumer 还在而停在最后一帧。关掉后由前端重建 transport 恢复。
      console.warn(`[sfu] transport ${transportId.slice(0, 8)} 连接失败，关闭并释放资源`);
      try {
        transport.close();
      } catch (e: any) {
        console.warn(`[sfu] 关闭失败 transport ${transportId.slice(0, 8)} 失败: ${e.message}`);
      }
      return;
    }
    // connected/completed 各房间每位观众都会打一次，disconnected 是抖动前兆，值得留一行
    if (LOG_MEDIA || state === 'disconnected') {
      console.log(`[sfu] transport ${transportId.slice(0, 8)} CONN: ${state}`);
    }
  });
  transport.on('sctpstatechange', () => {});
}

// ==================== 内部 WS 服务 + 健康检查 ====================

/**
 * 健康快照：容器 healthcheck / 编排层探活用。
 * 只暴露计数与 worker 状态，不含房间名、token 等敏感信息。
 *  - down：没有任何存活 worker，媒体面彻底不可用 → 503，让编排层重启容器
 *  - degraded：还能服务存量房间，但已无法接新房间（端口耗尽 / worker 重建放弃）→ 200 + 状态字段，
 *    不触发重启（重启会连带断掉存量直播），交由监控告警处理
 */
function healthSnapshot() {
  const aliveWorkers = workers.filter((w) => w.alive);
  const gaveUp = workers.some((w) => w.respawnGaveUp);
  // 端口容量在快照时实时计算，而不是读上一次 pickWorker 的结果：
  // 否则一次瞬时失败会让 status 一直停在 degraded，直到下一次建房间才恢复
  const noCapacity = aliveWorkers.length > 0
    && aliveWorkers.every((w) => w.transports >= TRANSPORTS_PER_WORKER);
  const degraded = draining || shuttingDown || gaveUp || aliveWorkers.length === 0 || noCapacity;
  return {
    status: aliveWorkers.length === 0 ? 'down' : (degraded ? 'degraded' : 'ok'),
    uptimeSec: Math.round(process.uptime()),
    draining,
    workers: workers.map((w) => ({
      id: w.id,
      alive: w.alive,
      respawnGaveUp: w.respawnGaveUp,
      rooms: w.rooms,
      transports: w.transports,
      capacity: TRANSPORTS_PER_WORKER,
      portMin: w.portMin,
      portMax: w.portMax,
    })),
    rooms: rooms.size,
    pendingRooms: pendingRooms.size,
    sessions: [...rooms.values()].reduce((acc, r) => acc + r.sessions.size, 0),
    lastPickFailure,
    // 部署体检：媒体候选地址与端口段，跨机黑屏时先看这里
    media: {
      listenIps: LISTEN_IPS,
      announcedIp: ENV_ANNOUNCED_IP || null,
      loopbackOnly: LOOPBACK_ONLY,
      rtcPortRange: `${RTC_MIN_PORT}-${RTC_MAX_PORT}`,
      transportsPerWorker: TRANSPORTS_PER_WORKER,
    },
    warnings: STARTUP_WARNINGS,
    stats: STATS,
  };
}

/**
 * Prometheus 文本格式指标。
 * 只输出计数与容量，不含房间名、用户名、token 等敏感信息；
 * 目的是让「限速丢信令 / worker 降级 / 房间数」可以被告警，而不是只能盯日志。
 */
function metricsText() {
  const aliveWorkers = workers.filter((w) => w.alive);
  const totals = { transports: 0, producers: 0, consumers: 0, sessions: 0 };
  for (const room of rooms.values()) {
    totals.transports += liveCount(room.transports);
    totals.producers += liveCount(room.producers);
    totals.consumers += liveCount(room.consumers);
    totals.sessions += room.sessions.size;
  }
  const lines = [
    '# HELP sfu_up 进程是否可服务（1=是）',
    '# TYPE sfu_up gauge',
    `sfu_up ${aliveWorkers.length > 0 ? 1 : 0}`,
    '# HELP sfu_draining 是否处于下线流程',
    '# TYPE sfu_draining gauge',
    `sfu_draining ${draining ? 1 : 0}`,
    '# HELP sfu_workers_total worker 总数',
    '# TYPE sfu_workers_total gauge',
    `sfu_workers_total ${workers.length}`,
    '# HELP sfu_workers_alive 存活 worker 数',
    '# TYPE sfu_workers_alive gauge',
    `sfu_workers_alive ${aliveWorkers.length}`,
    '# HELP sfu_rooms 当前房间数',
    '# TYPE sfu_rooms gauge',
    `sfu_rooms ${rooms.size}`,
    '# HELP sfu_sessions 当前内部会话数',
    '# TYPE sfu_sessions gauge',
    `sfu_sessions ${totals.sessions}`,
    '# HELP sfu_transports 当前 transport 数（约等于占用的端口对数）',
    '# TYPE sfu_transports gauge',
    `sfu_transports ${totals.transports}`,
    '# HELP sfu_producers 当前 producer 数',
    '# TYPE sfu_producers gauge',
    `sfu_producers ${totals.producers}`,
    '# HELP sfu_consumers 当前 consumer 数',
    '# TYPE sfu_consumers gauge',
    `sfu_consumers ${totals.consumers}`,
    '# HELP sfu_signaling_total 收到的信令总数',
    '# TYPE sfu_signaling_total counter',
    `sfu_signaling_total ${STATS.signalingTotal}`,
    '# HELP sfu_signaling_errors 处理失败的信令数',
    '# TYPE sfu_signaling_errors counter',
    `sfu_signaling_errors ${STATS.signalingErrors}`,
    '# HELP sfu_rate_limited 被限速丢弃的消息数',
    '# TYPE sfu_rate_limited counter',
    `sfu_rate_limited ${STATS.rateLimited}`,
    '# HELP sfu_malformed 非法 JSON 消息数',
    '# TYPE sfu_malformed counter',
    `sfu_malformed ${STATS.malformed}`,
    '# HELP sfu_denied_admin 被拒绝的伪造管理指令数',
    '# TYPE sfu_denied_admin counter',
    `sfu_denied_admin ${STATS.deniedAdmin}`,
    '# HELP sfu_rejected_draining 下线期间被拒绝的请求数',
    '# TYPE sfu_rejected_draining counter',
    `sfu_rejected_draining ${STATS.rejectedDraining}`,
    '# HELP sfu_uptime_seconds 进程运行秒数',
    '# TYPE sfu_uptime_seconds gauge',
    `sfu_uptime_seconds ${Math.round(process.uptime())}`,
  ];
  return `${lines.join('\n')}\n`;
}

const httpServer = createServer((req: IncomingMessage, res: ServerResponse) => {
  const path = (req.url || '/').split('?')[0];
  // 与 healthz 同端口：抓取方本来就是容器内/同网络，不需要额外暴露端口
  if (path === '/metrics') {
    res.writeHead(200, { 'content-type': 'text/plain; version=0.0.4; charset=utf-8' });
    res.end(metricsText());
    return;
  }
  if (path !== '/healthz' && path !== '/health') {
    res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
    res.end('not found');
    return;
  }
  const snapshot = healthSnapshot();
  res.writeHead(snapshot.status === 'down' ? 503 : 200, { 'content-type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(snapshot));
});

const wss = new WebSocketServer({
  server: httpServer,
  // 默认 100 MiB 过大：一条内部信令正常只有几 KB，放大上限只会让畸形消息吃满内存
  maxPayload: MAX_PAYLOAD_BYTES,
  // 握手阶段校验共享密钥：只有持有 INTERNAL_TOKEN 的 Spring 进程才能建立信令通道。
  // 未通过校验的连接在 upgrade 阶段即被拒绝，不会进入 message 处理逻辑。
  verifyClient: (info, done) => {
    let token = '';
    try {
      token = new URL(info.req.url || '/', 'http://localhost').searchParams.get('token') || '';
    } catch {
      token = '';
    }
    if (!safeEqual(token, INTERNAL_TOKEN)) {
      const remote = info.req.socket?.remoteAddress || 'unknown';
      console.warn(`[sfu] 拒绝未授权的内部通道连接来自 ${remote}`);
      return done(false, 401, 'Unauthorized');
    }
    done(true);
  },
});
// 没有 error 监听的 EventEmitter 会把 'error' 抛成未捕获异常直接杀进程；
// 端口被占用这类致命错误必须显式暴露出来，否则表现为「worker 起来了但谁也连不上」
httpServer.on('error', (err: NodeJS.ErrnoException) => {
  console.error(`[sfu] 内部信令服务异常: ${err.message}`);
  if (err.code === 'EADDRINUSE' || err.code === 'EACCES') {
    console.error('[sfu] 端口不可用，进程退出');
    process.exit(1);
  }
});
wss.on('error', (err) => console.error(`[sfu] WS 服务异常: ${err.message}`));

httpServer.listen(INTERNAL_WS_PORT, () => {
  console.log(`[sfu] 内部信令 WS 监听 ws://0.0.0.0:${INTERNAL_WS_PORT}（已启用 token 鉴权）`);
  console.log(`[sfu] 健康检查 http://0.0.0.0:${INTERNAL_WS_PORT}/healthz`
    + `，指标 http://0.0.0.0:${INTERNAL_WS_PORT}/metrics`);
});

/**
 * 单连接消息速率限制（滑动 1s 窗口）。
 * 内部通道只有 Spring 一个客户端，正常流量远低于上限；这里挡的是「失控循环」，
 * 例如某段代码 bug 导致对同一 requestId 无限重发，会把 event loop 与 worker 一起拖死。
 * 超限只拒绝该条消息（回 ok:false），不直接断开——单条消息丢失比整条通道断掉代价小。
 */
function allowMessage(socket: WsSocket): boolean {
  const now = Date.now();
  if (!socket.rateBucket) {
    socket.rateBucket = { tokens: MSG_BURST, last: now };
    socket.rateWarnedAt = 0;
  }
  const bucket = socket.rateBucket;
  const elapsedSec = Math.max(0, (now - bucket.last) / 1000);
  bucket.last = now;
  bucket.tokens = Math.min(MSG_BURST, bucket.tokens + elapsedSec * MSG_RATE_PER_SEC);
  if (bucket.tokens >= 1) {
    bucket.tokens -= 1;
    return true;
  }
  STATS.rateLimited += 1;
  // 每秒最多告警一条：限速发生时日志本身不能跟着刷屏
  if (now - (socket.rateWarnedAt || 0) > 1000) {
    socket.rateWarnedAt = now;
    console.warn(`[sfu] 内部通道消息超过 ${MSG_RATE_PER_SEC}/s（突发额度 ${MSG_BURST}），`
      + '开始丢弃超额消息；若前端大面积超时，检查是否有失控重试');
  }
  return false;
}

wss.on('connection', (socket) => {
  socket.isAlive = true;
  socket.rateBucket = { tokens: MSG_BURST, last: Date.now() };
  socket.rateWarnedAt = 0;
  socket.on('pong', () => {
    socket.isAlive = true;
  });
  socket.on('error', (err) => {
    console.warn(`[sfu] 内部通道异常: ${err.message}`);
  });
  console.log('[sfu] Spring 内部通道已连接');

  socket.on('message', async (raw) => {
    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch {
      STATS.malformed += 1;
      // 旧实现直接 return：畸形消息在两端都留不下痕迹。现在回一个错误让它出现在日志里
      // （没有 requestId 时 Spring 无法匹配到请求方，仍由调用方超时兜底）。
      // 日志按连接每秒最多一条，避免畸形消息刷屏。
      const now = Date.now();
      if (!socket.badJsonWarnedAt || now - socket.badJsonWarnedAt > 1000) {
        socket.badJsonWarnedAt = now;
        console.warn('[sfu] 内部通道收到非法 JSON，已丢弃');
      }
      reply(socket, { ok: false, error: '消息不是合法 JSON' });
      return;
    }
    if (!msg || typeof msg !== 'object' || Array.isArray(msg)) {
      reply(socket, { ok: false, error: '消息必须是 JSON 对象' });
      return;
    }
    // 任何入站消息都视为存活证据：即使对端不回复 ws pong（部分客户端实现如此），
    // 只要应用层心跳还在跑，心跳定时器就不会误杀连接
    socket.isAlive = true;

    if (!allowMessage(socket)) {
      reply(socket, {
        requestId: msg.requestId,
        ok: false,
        error: '内部通道请求过于频繁，请稍后重试',
        code: 'rate_limited',
      });
      return;
    }

    // 服务端管理类请求：只接受 Spring 组装的 admin 信封。
    // 用户信令由 Spring 重新构造信封（只含固定字段），浏览器 payload 无法注入顶层字段，
    // 因此任何经用户透传路径到达的 close_room（如 sfu_close_room）都会在这里被拒绝。
    if (ADMIN_TYPES.has(msg.type) || msg.channel === 'admin') {
      if (!isAdminEnvelope(msg)) {
        STATS.deniedAdmin += 1;
        console.warn(`[sfu] 拒绝伪造的管理指令 type=${msg.type} channel=${msg.channel ?? '-'} sessionId=${msg.sessionId ?? '-'}`);
        reply(socket, { requestId: msg.requestId, ok: false, error: '管理指令仅允许服务端内部调用' });
        return;
      }
      // 应用层心跳：Spring 用它判断这条内部通道是否还能双向通信（半开连接时 TCP 不会报错）
      if (msg.type === 'ping') {
        reply(socket, { requestId: msg.requestId, ok: true, data: { pong: true, ts: Date.now() } });
        return;
      }
      try {
        await handleCloseRoom(msg.roomId);
        reply(socket, { requestId: msg.requestId, ok: true, data: {} });
      } catch (err: any) {
        reply(socket, { requestId: msg.requestId, ok: false, error: err.message || 'sfu 内部错误' });
      }
      return;
    }

    // 管理指令（close_room / ping）在下线流程中仍然可用：它们不新建房间，
    // 且 Spring 需要靠 ping 感知通道状态
    if (draining) {
      STATS.rejectedDraining += 1;
      reply(socket, {
        requestId: msg.requestId,
        ok: false,
        error: 'sfu 正在下线，请稍后重连',
        code: 'draining',
      });
      return;
    }

    const { requestId, sessionId: username, roomId, type, payload } = msg;
    if (requestId == null || username == null || roomId == null || type == null) {
      reply(socket, { requestId, ok: false, error: '消息缺少 requestId/sessionId/roomId/type' });
      return;
    }
    // clientId = 浏览器连接实例（Spring 传 WebSocketSession.id），用于区分同名多标签页；
    // 缺失时退化为按 username 归属，保持与旧版 Spring 的兼容
    const clientId = typeof msg.clientId === 'string' && msg.clientId !== '' ? msg.clientId : null;

    let room;
    try {
      room = await getOrCreateRoom(roomId);
      room.sessions.set(sessionKey(username, clientId), { username, clientId, socket });
      touchRoom(room);
      if (LOG_SIGNALS) console.log(`[sfu] << 请求 type=${type} user=${username} room=${roomId}`);

      const handler = ({
        get_router_rtp_capabilities: handleGetRouterRtpCapabilities,
        create_webrtc_transport: handleCreateWebRtcTransport,
        connect_transport: handleConnectTransport,
        produce: handleProduce,
        consume: handleConsume,
        resume: handleResume,
        close_producer: handleCloseProducer,
        leave_room: handleLeaveRoom,
        get_producers: handleGetProducers,
        set_preferred_layers: handleSetPreferredLayers,
      } as Record<string, SignalHandler | undefined>)[type as string];

      if (!handler) {
        STATS.signalingErrors += 1;
        reply(socket, { requestId, ok: false, error: `未知信令类型: ${type}` });
        return;
      }
      STATS.signalingTotal += 1;
      const data = await handler(room, payload, username, clientId);
      reply(socket, { requestId, ok: true, data: data ?? {} });
    } catch (err: any) {
      STATS.signalingErrors += 1;
      reply(socket, { requestId, ok: false, error: err.message || 'sfu 内部错误' });
    }
  });

  socket.on('close', () => {
    // Spring 连接整体断开：摘除该连接承载的所有会话，房间转入空闲态等待回收。
    // 旧实现只删 sessions 不回收房间，媒体对象会一直占着 RTC 端口直到进程退出；
    // 且 sessions 清空后 new_producer / stream_ended 再也推不出去，房间成了「看不见的僵尸」。
    const affected = detachSocket(socket);
    console.warn(`[sfu] Spring 内部通道断开，${affected} 个房间转入空闲态（${Math.round(ROOM_IDLE_TTL_MS / 1000)}s 后回收）`);
  });
});

/**
 * 内部通道心跳：ws 协议层 ping/pong，两轮无响应即判定连接已死。
 * 半开连接（对端宕机 / NAT 超时 / 网线拔掉）时 TCP 不会给任何通知，
 * 没有心跳就只能靠写超时慢慢暴露，期间所有推拉流信令都静默丢失。
 */
const heartbeatTimer = setInterval(() => {
  for (const socket of wss.clients) {
    if (socket.isAlive === false) {
      console.warn('[sfu] 内部通道心跳超时，断开半开连接');
      socket.terminate();
      continue;
    }
    socket.isAlive = false;
    try {
      socket.ping();
    } catch (e: any) {
      console.warn(`[sfu] 心跳 ping 失败: ${e.message}`);
    }
  }
}, HEARTBEAT_INTERVAL_MS);
heartbeatTimer.unref();

/**
 * 优雅退出：先断信令、再关 Router、最后关 worker。
 * 任何一步卡住都有 {@link SHUTDOWN_GRACE_MS} 兜底强制退出——
 * 容器 stop 默认只给 10s，卡住会被 SIGKILL，反而留下未释放的 RTC 端口。
 */
async function shutdown(signal: string = 'signal'): Promise<void> {
  if (shuttingDown) return;
  shuttingDown = true;
  draining = true;
  console.log(`[sfu] 收到 ${signal}，进入下线流程（保留存量房间 ${Math.round(DRAIN_GRACE_MS / 1000)}s 供前端重连）`);
  clearInterval(roomSweeper);
  clearInterval(heartbeatTimer);
  const force = setTimeout(() => {
    console.error('[sfu] 优雅退出超时，强制结束进程');
    process.exit(1);
  }, SHUTDOWN_GRACE_MS + DRAIN_GRACE_MS);
  force.unref();
  // 先广播下线原因：前端收到 sfu_draining 会主动断开并进入重连，
  // 这样部署升级表现为「短暂重连」，而不是画面定格直到手动刷新
  for (const roomId of [...rooms.keys()]) {
    try {
      pushToRoom(roomId, 'sfu_draining', { reason: signal });
    } catch (e: any) {
      console.warn(`[sfu] 通知房间 ${roomId} 下线失败: ${e.message}`);
    }
  }
  if (DRAIN_GRACE_MS > 0 && rooms.size > 0) {
    await new Promise((resolve) => setTimeout(resolve, DRAIN_GRACE_MS));
  }
  try {
    // 先让内部通道感知到关闭，Spring 侧会立即把在途请求置为失败并进入重连
    for (const socket of wss.clients) {
      try {
        socket.close(1001, 'sfu shutting down');
      } catch (e: any) {
        // 连接已断，无需处理
      }
    }
    wss.close();
    httpServer.close();
  } catch (e: any) {
    console.warn(`[sfu] 关闭内部通道失败: ${e.message}`);
  }
  // 先关房间（释放 Router 与其下 transport），再关 worker；顺序反了会让 worker.close
  // 与 router.close 并发作用在同一批对象上，产生一堆无害但吵人的「已关闭」异常
  // Router.close() / Worker.close() 在 mediasoup 是同步方法（没有 Promise），
  // 这里逐项 try/catch：任一对象已关闭时不能阻断其余清理，也不能让退出流程抛错
  for (const room of rooms.values()) {
    try { room.router.close(); } catch { /* 已关闭 */ }
  }
  for (const w of workers) {
    try { w.worker.close(); } catch { /* 已关闭 */ }
  }
  clearTimeout(force);
  console.log('[sfu] 已退出');
  process.exit(0);
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));

/**
 * 兜底错误处理：
 *  - unhandledRejection：记录并继续（Node 20+ 默认为致命，会让一次漏 catch 直接杀掉整个 SFU）
 *  - uncaughtException：进程状态已不可信，走优雅退出让编排层重启
 */
process.on('unhandledRejection', (reason) => {
  const detail = reason instanceof Error ? reason.stack || reason.message : String(reason);
  console.error(`[sfu] 未捕获的 Promise 异常: ${detail}`);
});
process.on('uncaughtException', (err) => {
  console.error(`[sfu] 未捕获异常，进程即将退出: ${err?.stack || err}`);
  shutdown('uncaughtException').catch(() => process.exit(1));
});

console.log(`[sfu] 本机 IPv4: ${ALL_IPV4.join(', ') || '(未检测到)'}`);
console.log(`[sfu] 媒体 listenIps: ${LISTEN_IPS.map(x => x.ip + (x.announcedIp ? '→' + x.announcedIp : '')).join(', ')}`);
if (LOOPBACK_ONLY) {
  console.warn('[sfu][警告] 媒体候选地址全是回环，仅同机浏览器能拉流。'
    + '跨机直播必须设置 SFU_ANNOUNCED_IP=浏览器可达的本机 IP，并在防火墙放行 UDP+TCP 40000-49999');
} else {
  console.log('[sfu] 媒体候选地址可用于跨机访问');
}
// announcedIp 写错是本项目最常见的「跨机黑屏」原因：启动时就把可疑配置喊出来
if (!IN_CONTAINER && STARTUP_WARNINGS.includes('announced_ip_not_local')) {
  console.warn(`[sfu][警告] SFU_ANNOUNCED_IP=${ENV_ANNOUNCED_IP} 不在本机网卡上，`
    + `本机可用地址: ${ALL_IPV4.join(', ') || '(未检测到)'}；浏览器会拿到不可达的候选地址`);
}
if (IN_CONTAINER && STARTUP_WARNINGS.includes('announced_ip_loopback_in_container')) {
  console.warn('[sfu][提示] 容器内检测到 SFU_ANNOUNCED_IP=127.0.0.1：仅适用于浏览器与容器同机。'
    + '局域网部署请填写宿主机可达 IP');
}
if (USING_DEFAULT_TOKEN) {
  console.warn('[sfu][提示] 正在使用内置默认内部通道密钥。生产环境请设置 SFU_INTERNAL_TOKEN，'
    + '并与 Nacos 的 im.sfu.token 保持一致');
}
if (STARTUP_WARNINGS.length > 0) {
  console.warn(`[sfu] 启动自检告警: ${STARTUP_WARNINGS.join(', ')}（详见 /healthz 的 warnings 字段）`);
}
console.log('[sfu] EIM SFU 服务启动完成');