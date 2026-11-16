/**
 *  SFU 媒体服务（mediasoup）
 *  - 仅作为媒体面：Router / WebRtcTransport / Producer / Consumer 均在 Worker 内
 *  - 作为内部 WS Server，仅接受 Spring Boot（内部通道）的连接
 *  - 浏览器端媒体信令统一由 Spring 全中转，本服务不直接对浏览器开放信令
 *  - 客户端媒体信令统一由 Spring 全中转，本服务不直接对客户端开放信令
 *
 * 内部信封协议：
 *  用户信令（Spring -> Node）: { channel: 'user', requestId, sessionId, roomId, type, payload }
 *  管理信令（Spring -> Node）: { channel: 'admin', requestId, roomId?, type }   // type ∈ close_room / ping
 *  响应（Node -> Spring）: { requestId, ok: true, data } | { requestId, ok: false, error }
 *  推送（Node -> Spring）: { event: 'node', type, roomId, username, data }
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
import os from 'node:os';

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

function positiveInt(raw, fallback) {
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
 * 资源配额：正常单人只需 1 个发送 + 1 个接收 transport，默认值留足重连余量，
 * 主要用于挡住「重复 consume 放大下行带宽」与「无限建 transport 耗尽 RTC 端口」。
 */
const LIMITS = {
  transportsPerUser: positiveInt(process.env.SFU_MAX_TRANSPORTS_PER_USER, 12),
  transportsPerRoom: positiveInt(process.env.SFU_MAX_TRANSPORTS_PER_ROOM, 2000),
  producersPerUser: positiveInt(process.env.SFU_MAX_PRODUCERS_PER_USER, 4),
  producersPerRoom: positiveInt(process.env.SFU_MAX_PRODUCERS_PER_ROOM, 32),
  consumersPerUser: positiveInt(process.env.SFU_MAX_CONSUMERS_PER_USER, 16),
};

/**
 * 管理信封判定：Spring 侧的 user 信封固定带 sessionId，浏览器 payload 只落进 payload 字段，
 * 无法伪造顶层 channel/sessionId。因此「channel=admin 且无 sessionId」即代表服务端内部调用。
 * ping 不需要 roomId，其余管理指令必须指定目标房间。
 */
function isAdminEnvelope(msg) {
  if (msg.channel !== 'admin' || msg.sessionId != null) return false;
  if (!ADMIN_TYPES.has(msg.type)) return false;
  if (msg.type === 'ping') return true;
  return msg.roomId != null && msg.roomId !== '';
}

/**
 * 选择一个可用的局域网 IPv4。
 * 跳过 Docker/虚拟网卡，避免把 172.17.x（容器内地址）或 WSL/VMware 地址当成对外 IP。
 */
function detectLanIpv4() {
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
function buildListenIps() {
  if (ENV_LISTEN_IP) {
    if (ENV_LISTEN_IP === '0.0.0.0' && !ENV_ANNOUNCED_IP) {
      console.warn('[sfu] SFU_LISTEN_IP=0.0.0.0 但未设置 SFU_ANNOUNCED_IP，拿不到可用候选，回退 127.0.0.1');
      return [{ ip: '127.0.0.1' }];
    }
    const item = { ip: ENV_LISTEN_IP };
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
 * 内部信令通道共享密钥。
 * 本服务的管理类信令（close_room）不做业务鉴权，只要连上通道即可关闭任意房间，
 * 因此通道本身必须是可信的。
 * 改这里时必须同步修改 Nacos 的 im 配置 `im.sfu.token`，两处必须完全相同，
 * 否则 im-business 的握手会被拒绝——表现为直播间能进，但推拉流信令全部失败。
 */
const INTERNAL_TOKEN = 'eim-dev-sfu-token';

/** 常量时间比较，避免通过响应耗时侧信道逐字节猜测密钥 */
function safeEqual(a, b) {
  const bufA = Buffer.from(String(a ?? ''));
  const bufB = Buffer.from(String(b ?? ''));
  if (bufA.length !== bufB.length) return false;
  return timingSafeEqual(bufA, bufB);
}

const WORKER_COUNT = resolveWorkerCount();
const WORKER_PORT_TOTAL = RTC_MAX_PORT - RTC_MIN_PORT + 1;
const EFFECTIVE_WORKER_COUNT = Math.min(WORKER_COUNT, WORKER_PORT_TOTAL);
const WORKER_PORT_CHUNK = Math.floor(WORKER_PORT_TOTAL / EFFECTIVE_WORKER_COUNT);
let shuttingDown = false;

/** 默认按 CPU 留一个核给 Node/系统，最多 4 个 worker；可用 SFU_WORKERS 覆盖 */
function resolveWorkerCount() {
  const fromEnv = Number(process.env.SFU_WORKERS || 0);
  if (Number.isFinite(fromEnv) && fromEnv > 0) {
    return Math.min(Math.floor(fromEnv), Math.max(os.cpus().length, 1));
  }
  return Math.min(Math.max(os.cpus().length - 1, 1), 4);
}

/** 每个 worker 独占一段 RTC 端口，避免多个 worker 抢同一端口 */
function portRangeFor(id) {
  const min = RTC_MIN_PORT + id * WORKER_PORT_CHUNK;
  const max = id === EFFECTIVE_WORKER_COUNT - 1
    ? RTC_MAX_PORT
    : RTC_MIN_PORT + (id + 1) * WORKER_PORT_CHUNK - 1;
  return { min, max };
}

const workers = [];
const rooms = new Map();
const pendingRooms = new Map();

async function createWorkerEntry(id) {
  const { min, max } = portRangeFor(id);
  const w = await mediasoup.createWorker({
    rtcMinPort: min,
    rtcMaxPort: max,
    logLevel: process.env.SFU_LOG_LEVEL || 'warn',
    logTags: ['info', 'ice', 'dtls', 'rtp', 'srtp', 'rtcp'],
  });
  const entry = { id, worker: w, alive: true, rooms: 0, portMin: min, portMax: max };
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
async function handleWorkerDeath(entry) {
  entry.alive = false;
  const affected = [...rooms.values()].filter((room) => room.workerId === entry.id);
  for (const room of affected) {
    try {
      // 带上 worker_failed 原因：Spring 据此结束房间业务状态（Redis 元数据 / 观众计数 / 通知观众），
      // 否则重建 worker 后房间列表还在、观众看到的是黑屏
      pushToRoom(room.roomId, 'stream_ended', { reason: 'worker_failed' });
    } catch (e) {
      console.warn(`[sfu] 通知房间 ${room.roomId} 失败: ${e.message}`);
    }
    await destroyRoom(room, 'worker 死亡');
  }
  entry.rooms = 0;
  console.warn(`[sfu] worker ${entry.id} 失效，已清理房间 ${affected.length} 个，2s 后重建`);
  setTimeout(() => respawnWorker(entry.id, 1), 2000);
}

async function respawnWorker(id, attempt) {
  if (shuttingDown) return;
  try {
    const fresh = await createWorkerEntry(id);
    const idx = workers.findIndex((w) => w.id === id);
    if (idx >= 0) {
      workers[idx] = fresh;
    } else {
      workers.push(fresh);
    }
    console.log(`[sfu] worker ${id} 已重建 pid=${fresh.worker.pid}`);
  } catch (e) {
    console.error(`[sfu] worker ${id} 重建失败(第 ${attempt} 次): ${e.message}`);
    setTimeout(() => respawnWorker(id, Math.min(attempt + 1, 10)), Math.min(30000, 2000 * attempt));
  }
}

/** 房间分配到当前房间数最少的 alive worker；同数量按 id 稳定排序 */
function pickWorker() {
  let best = null;
  for (const w of workers) {
    if (!w.alive) continue;
    if (!best || w.rooms < best.rooms || (w.rooms === best.rooms && w.id < best.id)) {
      best = w;
    }
  }
  return best;
}

for (let i = 0; i < EFFECTIVE_WORKER_COUNT; i++) {
  try {
    workers.push(await createWorkerEntry(i));
  } catch (e) {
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
async function getOrCreateRoom(roomId, socket) {
  if (rooms.has(roomId)) return rooms.get(roomId);
  if (pendingRooms.has(roomId)) return pendingRooms.get(roomId);
  const target = pickWorker();
  if (!target) throw new Error('没有可用的 SFU worker');
  const creating = (async () => {
    const router = await target.worker.createRouter({ mediaCodecs });
    if (!target.alive) {
      try {
        await router.close();
      } catch (e) {
        console.warn(`[sfu] 关闭失效 worker 上的新 router 失败: ${e.message}`);
      }
      throw new Error('SFU worker 已失效，请重试');
    }
    const room = {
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

/** 通知 Node 主动事件给指定房间内某 username（事件经内部通道由 Spring 路由回浏览器） */
function pushToUser(roomId, username, type, data) {
  const room = rooms.get(roomId);
  if (!room) return;
  const socket = room.sessions.get(username);
  reply(socket, { event: 'node', type, roomId, username, data });
}

function pushToRoom(roomId, type, data) {
  const room = rooms.get(roomId);
  if (!room) return;
  for (const username of room.sessions.keys()) {
    pushToUser(roomId, username, type, data);
  }
}

// ==================== 房间生命周期 ====================

/** 每次收到该房间的信令都刷新活跃时间，空房间回收据此计时 */
function touchRoom(room) {
  room.lastActiveAt = Date.now();
}

/**
 * 释放某个用户名名下的全部媒体资源。
 * transport.close() 会级联关闭其上的 producer / consumer，这里额外做一次同步剔除，
 * 避免 transport 关闭是异步的、配额在短时间内仍按旧对象计数。
 */
function releaseUserResources(room, username) {
  for (const [id, transport] of [...room.transports]) {
    if (transport.appData?.username !== username) continue;
    try {
      transport.close();
    } catch (e) {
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
async function destroyRoom(room, reason) {
  if (room.closing) return;
  room.closing = true;
  rooms.delete(room.roomId);
  const entry = workers.find((w) => w.id === room.workerId);
  if (entry) entry.rooms = Math.max(0, entry.rooms - 1);
  room.sessions.clear();
  try {
    await room.router.close();
  } catch (e) {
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
function detachSocket(socket) {
  let affected = 0;
  for (const room of rooms.values()) {
    let removed = false;
    for (const [username, s] of [...room.sessions]) {
      if (s !== socket) continue;
      room.sessions.delete(username);
      removed = true;
    }
    if (removed) {
      touchRoom(room);
      affected += 1;
    }
  }
  return affected;
}

/** 空闲房间回收：只回收「没有任何会话且超过 TTL」的房间，有观众的房间永不误杀 */
async function sweepRooms() {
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
}

const roomSweeper = setInterval(() => {
  sweepRooms().catch((e) => console.error(`[sfu] 空闲房间回收失败: ${e.message}`));
}, ROOM_SWEEP_INTERVAL_MS);
// 不阻止进程退出：进程能否存活由内部 WS 与 worker 决定
roomSweeper.unref();

// ==================== 信令处理 ====================

/** 回写内部通道：连接关闭时不抛异常，避免 async 回调里出现未捕获的 rejection */
function reply(socket, message) {
  if (!socket || socket.readyState !== 1) return;
  try {
    socket.send(JSON.stringify(message));
  } catch (e) {
    console.warn(`[sfu] 回写内部通道失败: ${e.message}`);
  }
}

/** mediasoup 侧已关闭但事件回调未清理的残留对象会让配额虚高，计数前先剔除 */
function pruneRoom(room) {
  for (const [id, item] of room.transports) if (item.closed) room.transports.delete(id);
  for (const [id, item] of room.producers) if (item.closed) room.producers.delete(id);
  for (const [id, item] of room.consumers) if (item.closed) room.consumers.delete(id);
}

function ownedCount(map, username) {
  let n = 0;
  for (const item of map.values()) {
    if (!item.closed && item.appData?.username === username) n += 1;
  }
  return n;
}

function liveCount(map) {
  let n = 0;
  for (const item of map.values()) if (!item.closed) n += 1;
  return n;
}

function assertQuota(used, limit, label) {
  if (used >= limit) throw new Error(`${label}达到上限 ${limit}`);
}

/**
 * 资源归属校验：所有带 id 的信令都必须证明该对象属于当前 username。
 * username 由 Spring 从已认证的 WebSocketSession 映射取得，客户端无法伪造。
 */
function ownTransport(room, transportId, username) {
  const transport = room.transports.get(transportId);
  if (!transport || transport.closed) throw new Error('transport 不存在或已关闭');
  if (transport.appData?.username !== username) throw new Error('无权操作该 transport');
  return transport;
}

function ownProducer(room, producerId, username) {
  const producer = room.producers.get(producerId);
  if (!producer || producer.closed) throw new Error('producer 不存在或已关闭');
  if (producer.appData?.username == null || producer.appData.username !== username) {
    throw new Error('无权操作该 producer');
  }
  return producer;
}

function ownConsumer(room, consumerId, username) {
  const consumer = room.consumers.get(consumerId);
  if (!consumer || consumer.closed) throw new Error('consumer 不存在或已关闭');
  if (consumer.appData?.username == null || consumer.appData.username !== username) {
    throw new Error('无权操作该 consumer');
  }
  return consumer;
}

async function handleGetRouterRtpCapabilities(room, payload) {
  return { rtpCapabilities: room.router.rtpCapabilities };
}

async function handleCreateWebRtcTransport(room, payload, username) {
  pruneRoom(room);
  // 先清掉该用户「建了很久却从未 connect」的废弃 transport：这类对象既不承载媒体，
  // 也不会自己关闭，只会一直占着 RTC 端口并把配额顶满（60s 内不动，避免误伤并发建连）
  const now = Date.now();
  for (const [id, old] of [...room.transports]) {
    if (old.appData?.username !== username || old.appData?.connected) continue;
    if (now - (old.appData?.createdAt || now) < ABANDONED_TRANSPORT_TTL_MS) continue;
    try {
      old.close();
    } catch (e) {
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
  transport.appData = { username, role, createdAt: now, connected: false };
  bindTransportEvents(room, transport.id, transport);
  room.transports.set(transport.id, transport);
  console.log(`[sfu] ${username} 创建 transport ${transport.id.slice(0, 8)} (房间 ${room.roomId})`);
  // 关键诊断：ICE 候选里是否是 127.0.0.1。若全是 127.0.0.1，跨机观众一定黑屏。
  console.log(`[sfu]   ICE 候选: ${transport.iceCandidates.map(c => `${c.protocol}:${c.ip}:${c.port}`).join(', ')}`);
  return {
    transportId: transport.id,
    iceParameters: transport.iceParameters,
    iceCandidates: transport.iceCandidates,
    dtlsParameters: transport.dtlsParameters,
  };
}

async function handleConnectTransport(room, payload, username) {
  const { transportId, dtlsParameters } = payload ?? {};
  const transport = ownTransport(room, transportId, username);
  if (!dtlsParameters) throw new Error('connect_transport 缺少 dtlsParameters');
  await transport.connect({ dtlsParameters });
  // 标记已握手：后续清理逻辑据此区分「真正在用的 transport」与「建了就丢的残留」
  transport.appData = { ...(transport.appData || {}), connected: true };
  return {};
}

async function handleProduce(room, payload, username) {
  const { transportId, kind, rtpParameters, appData } = payload ?? {};
  const transport = ownTransport(room, transportId, username);
  if (kind !== 'audio' && kind !== 'video') throw new Error('produce 的 kind 必须是 audio 或 video');
  if (!rtpParameters) throw new Error('produce 缺少 rtpParameters');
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
  let producerStatsTimer = null;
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
        const stats = await producer.getStats();
        // mediasoup RtpStreamStats 用 byteCount 表示累计字节数（非 bytesSent）
        const sent = stats.reduce((a, s) => a + (s.byteCount || s.bytesSent || 0), 0);
        const bps = stats.reduce((a, s) => a + (s.bitrate || 0), 0);
        console.log(`[sfu] producer ${producer.id.slice(0, 8)} bytes=${sent} bitrate=${bps}`);
      } catch (e) {}
    }, 10000);
  }

  // 通知房间内其他用户：有新的 Producer 可订阅
  for (const [other, socket] of room.sessions) {
    if (other === username) continue;
    pushToUser(room.roomId, other, 'new_producer', {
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

async function handleConsume(room, payload, username) {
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
  if (!rtpCapabilities) throw new Error('consume 缺少 rtpCapabilities');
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
  consumer.appData = { username, producerId, transportId: transport.id };
  // 日志按 producer 的编码层数记录：consumer 的 encodings 在 simulcast 下恒为 1 项，
  // 用它打印会把三层直播显示成「层数=1」
  const layers = producer.rtpParameters.encodings?.length || 1;
  console.log(`[sfu] ${username} 订阅 consumer ${consumer.id} <- producer ${producerId} 层数=${layers}${wantsLayers ? ` 首选层=${preferredLayers.spatialLayer}` : ''} (房间 ${room.roomId})`);

  // 公开事件没有 'close'，用 observer.close 统一释放 map 与定时器
  let consumerStatsTimer = null;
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
        const stats = await consumer.getStats();
        const sent = stats.reduce((a, s) => a + (s.byteCount || s.bytesSent || 0), 0);
        const bps = stats.reduce((a, s) => a + (s.bitrate || 0), 0);
        console.log(`[sfu] consumer ${consumer.id.slice(0, 8)} bytes=${sent} bitrate=${bps}`);
      } catch (e) {}
    }, 10000);
  }

  // 通知 per-producer 的订阅变化（可让主播侧了解被订阅情况；前端可忽略）
  pushToUser(room.roomId, producer.appData.username, 'consumer_added', {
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

async function handleResume(room, payload, username) {
  const { consumerId } = payload ?? {};
  const consumer = ownConsumer(room, consumerId, username);
  await consumer.resume();
  console.log(`[sfu] consumer ${consumerId.slice(0, 8)} 已 resume`);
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
async function handleSetPreferredLayers(room, payload, username) {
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
    || room.producers.get(consumer.appData?.producerId);
  const layerCount = (boundProducer && !boundProducer.closed
    ? (boundProducer.rtpParameters.encodings?.length || 1)
    : 1);
  if (layerCount <= 1) {
    // 主播未开 simulcast：只有一层，切挡无意义
    return { consumerId, applied: false, reason: 'producer 未启用 simulcast', layerCount };
  }

  await consumer.setPreferredLayers({
    spatialLayer,
    ...(typeof temporalLayer === 'number' ? { temporalLayer } : {}),
  });
  // 立刻请求一个关键帧，避免切层后要等 1~2 秒下一个 I 帧才刷新（表现为画面糊/花屏）
  await consumer.requestKeyFrame().catch(() => {});
  console.log(`[sfu] consumer ${consumerId.slice(0, 8)} 挡位切换 -> spatialLayer=${spatialLayer} (共 ${layerCount} 层)`);
  return { consumerId, spatialLayer, layerCount };
}

async function handleCloseProducer(room, payload, username) {
  const { producerId } = payload ?? {};
  const producer = ownProducer(room, producerId, username);
  producer.close();
  room.producers.delete(producerId);
  return {};
}

/** 用户离开房间：关闭其名下所有 transport（级联 producer/consumer 清理）并移除会话 */
async function handleLeaveRoom(room, payload, username) {
  pruneRoom(room);
  releaseUserResources(room, username);
  room.sessions.delete(username);
  // 会话变化同样算活跃，房间随后由 sweepRooms() 在 TTL 后回收
  touchRoom(room);
  return {};
}

/** 拉取当前房间内可订阅的 Producer 列表（不含自己，供晚进房的观众补齐画面） */
async function handleGetProducers(room, payload, username) {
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

async function handleCloseRoom(roomId) {
  const room = rooms.get(roomId);
  if (!room) return;
  // 通知房间内所有人直播结束，随后销毁 Router 触发全部 transport/producer/consumer 清理
  pushToRoom(roomId, 'stream_ended', { reason: 'host_left' });
  await destroyRoom(room, 'host_left');
}

function bindTransportEvents(room, transportId, transport) {
  // mediasoup v3 的 TransportEvents 里没有公开的 'close'，用 observer.close 才能真正释放
  transport.observer.on('close', () => room.transports.delete(transportId));
  // ---- 媒体面状态观测 ----
  transport.on('icestatechange', (state) => console.log(`[sfu] transport ${transportId.slice(0, 8)} ICE: ${state}`));
  transport.on('dtlsstatechange', (state) => console.log(`[sfu] transport ${transportId.slice(0, 8)} DTLS: ${state}`));
  transport.on('connectionstatechange', (state) => {
    if (state === 'failed') {
      // ICE failed 是终态（不会自行恢复）：不主动关闭就会一直占着端口与转发资源，
      // 观众端则因为 consumer 还在而停在最后一帧。关掉后由前端重建 transport 恢复。
      console.warn(`[sfu] transport ${transportId.slice(0, 8)} 连接失败，关闭并释放资源`);
      try {
        transport.close();
      } catch (e) {
        console.warn(`[sfu] 关闭失败 transport ${transportId.slice(0, 8)} 失败: ${e.message}`);
      }
      return;
    }
    console.log(`[sfu] transport ${transportId.slice(0, 8)} CONN: ${state}`);
  });
  transport.on('sctpstatechange', () => {});
}

// ==================== 内部 WS 服务 ====================

const wss = new WebSocketServer({
  port: INTERNAL_WS_PORT,
  // 握手阶段校验共享密钥：只有持有 INTERNAL_TOKEN 的 Spring 进程才能建立信令通道。
  // 未通过校验的连接在 upgrade 阶段即被拒绝，不会进入 message 处理逻辑。
  verifyClient: (info, done) => {
    let token = '';
    try {
      token = new URL(info.req.url, 'http://localhost').searchParams.get('token') || '';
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
console.log(`[sfu] 内部信令 WS 监听 ws://0.0.0.0:${INTERNAL_WS_PORT}（已启用 token 鉴权）`);
// 没有 error 监听的 EventEmitter 会把 'error' 抛成未捕获异常直接杀进程；
// 端口被占用这类致命错误必须显式暴露出来，否则表现为「worker 起来了但谁也连不上」
wss.on('error', (err) => {
  console.error(`[sfu] 内部信令服务异常: ${err.message}`);
  if (err.code === 'EADDRINUSE' || err.code === 'EACCES') {
    console.error('[sfu] 端口不可用，进程退出');
    process.exit(1);
  }
});

wss.on('connection', (socket) => {
  socket.isAlive = true;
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
      return;
    }
    if (!msg || typeof msg !== 'object' || Array.isArray(msg)) return;
    // 任何入站消息都视为存活证据：即使对端不回复 ws pong（部分客户端实现如此），
    // 只要应用层心跳还在跑，心跳定时器就不会误杀连接
    socket.isAlive = true;

    // 服务端管理类请求：只接受 Spring 组装的 admin 信封。
    // 用户信令由 Spring 重新构造信封（只含固定字段），浏览器 payload 无法注入顶层字段，
    // 因此任何经用户透传路径到达的 close_room（如 sfu_close_room）都会在这里被拒绝。
    if (ADMIN_TYPES.has(msg.type) || msg.channel === 'admin') {
      if (!isAdminEnvelope(msg)) {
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
      } catch (err) {
        reply(socket, { requestId: msg.requestId, ok: false, error: err.message || 'sfu 内部错误' });
      }
      return;
    }

    const { requestId, sessionId: username, roomId, type, payload } = msg;
    if (requestId == null || username == null || roomId == null || type == null) {
      reply(socket, { requestId, ok: false, error: '消息缺少 requestId/sessionId/roomId/type' });
      return;
    }

    let room;
    try {
      room = await getOrCreateRoom(roomId, socket);
      room.sessions.set(username, socket);
      touchRoom(room);
      console.log(`[sfu] << 请求 type=${type} user=${username} room=${roomId}`);

      const handler = {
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
      }[type];

      if (!handler) {
        reply(socket, { requestId, ok: false, error: `未知信令类型: ${type}` });
        return;
      }
      const data = await handler(room, payload, username);
      reply(socket, { requestId, ok: true, data: data ?? {} });
    } catch (err) {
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
    } catch (e) {
      console.warn(`[sfu] 心跳 ping 失败: ${e.message}`);
    }
  }
}, HEARTBEAT_INTERVAL_MS);
heartbeatTimer.unref();

async function shutdown() {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log('[sfu] 收到退出信号，开始释放 worker 与内部通道');
  clearInterval(roomSweeper);
  clearInterval(heartbeatTimer);
  try {
    for (const socket of wss.clients) socket.close(1001, 'sfu shutting down');
    wss.close();
  } catch (e) {
    console.warn(`[sfu] 关闭内部通道失败: ${e.message}`);
  }
  await Promise.all(workers.map((w) => w.worker.close().catch(() => {})));
  process.exit(0);
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);

console.log(`[sfu] 本机 IPv4: ${ALL_IPV4.join(', ') || '(未检测到)'}`);
console.log(`[sfu] 媒体 listenIps: ${LISTEN_IPS.map(x => x.ip + (x.announcedIp ? '→' + x.announcedIp : '')).join(', ')}`);
if (!ENV_ANNOUNCED_IP) {
  console.log('[sfu] 局域网跨机直播：若浏览器仍连不上，请设置 SFU_ANNOUNCED_IP=浏览器可达的本机 IP，并在防火墙放行 UDP 40000-49999');
}
console.log('[sfu] EIM SFU 服务启动完成');