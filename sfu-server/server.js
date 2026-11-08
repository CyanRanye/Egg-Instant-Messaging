/**
 *  SFU 媒体服务（mediasoup）
 *  - 仅作为媒体面：Router / WebRtcTransport / Producer / Consumer 均在 Worker 内
 *  - 作为内部 WS Server，仅接受 Spring Boot（内部通道）的连接
 *  - 浏览器端媒体信令统一由 Spring 全中转，本服务不直接对浏览器开放信令
 *  - 客户端媒体信令统一由 Spring 全中转，本服务不直接对客户端开放信令
 *
 * 内部信封协议：
 *  请求（Spring -> Node）: { requestId, sessionId, roomId, type, payload }
 *  响应（Node -> Spring）: { requestId, ok: true, data } | { requestId, ok: false, error }
 *  推送（Node -> Spring）: { event: 'node', type, roomId, username, data }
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
      pushToRoom(room.roomId, 'stream_ended', { reason: 'worker_failed' });
    } catch (e) {
      console.warn(`[sfu] 通知房间 ${room.roomId} 失败: ${e.message}`);
    }
    try {
      await room.router.close();
    } catch (e) {
      console.warn(`[sfu] 关闭死亡 worker 上的房间 ${room.roomId} 失败: ${e.message}`);
    }
    rooms.delete(room.roomId);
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
  if (!socket || socket.readyState !== 1) return;
  socket.send(JSON.stringify({ event: 'node', type, roomId, username, data }));
}

function pushToRoom(roomId, type, data) {
  const room = rooms.get(roomId);
  if (!room) return;
  for (const username of room.sessions.keys()) {
    pushToUser(roomId, username, type, data);
  }
}

// ==================== 信令处理 ====================
async function handleGetRouterRtpCapabilities(room, payload) {
  return { rtpCapabilities: room.router.rtpCapabilities };
}

async function handleCreateWebRtcTransport(room, payload, username) {
  const role = payload?.role === 'consumer' ? 'consumer' : 'producer'
  // initialAvailableOutgoingBitrate 是带宽估计的**起点**，不是上限：
  const initialBitrate = role === 'consumer' ? 6000000 : 8000000
  const transport = await room.router.createWebRtcTransport({
    listenIps: LISTEN_IPS,
    enableUdp: true,
    enableTcp: true,
    preferUdp: true,
    initialAvailableOutgoingBitrate: initialBitrate,// 初始可用出站码率，单位：bps
    maxSctpMessageSize: 262144,// 最大 SCTP 消息大小，单位：字节
    // 开启分数统计，用于观测 RTP 收发
    score: true,
    producerScore: true,
    consumerScore: true,
  });
  transport.appData = { username, role };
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

async function handleConnectTransport(room, payload) {
  const { transportId, dtlsParameters } = payload ?? {};
  const transport = room.transports.get(transportId);
  if (!transport) throw new Error('transport 不存在');
  await transport.connect({ dtlsParameters });
  return {};
}

async function handleProduce(room, payload, username) {
  const { transportId, kind, rtpParameters, appData } = payload ?? {};
  const transport = room.transports.get(transportId);
  if (!transport) throw new Error('transport 不存在');
  // 合并客户端 appData（主播在此上报 simulcast 各层信息），并保留 username 供 get_producers 过滤
  const producer = await transport.produce({ kind, rtpParameters, appData: { ...(appData || {}), username } });
  room.producers.set(producer.id, producer);
  const layerCount = producer.kind === 'video' ? (producer.rtpParameters.encodings?.length || 1) : 0;
  console.log(`[sfu] ${username} 推流 producer ${producer.id.slice(0, 8)} kind=${kind} 层数=${layerCount} (房间 ${room.roomId})`);

  producer.on('transportclose', () => {
    room.producers.delete(producer.id);
    // 通知该主播：自己的流被关闭（可忽略）
  });
  producer.on('close', () => {
    room.producers.delete(producer.id);
  });

  // RTP 收发观测：producerScore>0 表示服务端确实在收到主播的媒体包
  // 仅在 DEBUG_STATS 下挂监听与定时器，默认关闭避免随观众数线性增长的开销
  let producerStatsTimer = null;
  if (DEBUG_STATS) {
    producer.on('producerscore', (score) => {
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
  producer.on('close', () => {
    if (producerStatsTimer) clearInterval(producerStatsTimer);
  });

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
  const transport = room.transports.get(transportId);
  if (!transport) throw new Error('transport 不存在');
  const producer = room.producers.get(producerId);
  if (!producer) throw new Error('producer 不存在或已关闭');

  if (!room.router.canConsume({ producerId, rtpCapabilities })) {
    throw new Error('客户端 rtpCapabilities 与该 producer 不兼容');
  }
  // 观众端入房即按当前清晰度挡位拉流，避免“先拉最高层再降”的一次画质抖动
  const wantsLayers = preferredLayers && typeof preferredLayers.spatialLayer === 'number';
  const consumer = await transport.consume({
    producerId,
    rtpCapabilities,
    paused: false,
    ...(wantsLayers ? { preferredLayers } : {}),
  });
  room.consumers.set(consumer.id, consumer);
  consumer.appData = { username };
  const layers = consumer.kind === 'video' ? (consumer.rtpParameters.encodings?.length || 1) : 0;
  console.log(`[sfu] ${username} 订阅 consumer ${consumer.id} <- producer ${producerId} 层数=${layers}${wantsLayers ? ` 首选层=${preferredLayers.spatialLayer}` : ''} (房间 ${room.roomId})`);

  consumer.on('transportclose', () => room.consumers.delete(consumer.id));
  consumer.on('producerclose', () => {
    room.consumers.delete(consumer.id);
  });

  // RTP 收发观测：consumerScore>0 表示服务端正在把媒体包转发给观众
  // 仅在 DEBUG_STATS 下挂监听与定时器，默认关闭避免每个观众一个 10 秒定时器
  let consumerStatsTimer = null;
  if (DEBUG_STATS) {
    consumer.on('consumerscore', (score) => {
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
  consumer.on('close', () => {
    if (consumerStatsTimer) clearInterval(consumerStatsTimer);
  });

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

async function handleResume(room, payload) {
  const { consumerId } = payload ?? {};
  const consumer = room.consumers.get(consumerId);
  if (!consumer) throw new Error('consumer 不存在');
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
async function handleSetPreferredLayers(room, payload) {
  const { consumerId, spatialLayer, temporalLayer } = payload ?? {};
  const consumer = room.consumers.get(consumerId);
  if (!consumer) throw new Error('consumer 不存在或已关闭');
  if (consumer.kind !== 'video') return { consumerId, applied: false, reason: 'audio consumer 无空间层概念' };
  if (typeof spatialLayer !== 'number') throw new Error('spatialLayer 必须是数字');

  const layerCount = consumer.rtpParameters.encodings?.length || 1;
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

async function handleCloseProducer(room, payload) {
  const { producerId } = payload ?? {};
  const producer = room.producers.get(producerId);
  if (producer) {
    producer.close();
    room.producers.delete(producerId);
  }
  return {};
}

/** 用户离开房间：关闭其名下所有 transport（级联 producer/consumer 清理）并移除会话 */
async function handleLeaveRoom(room, payload, username) {
  for (const [id, transport] of [...room.transports]) {
    if (transport.appData?.username === username) {
      transport.close();
      room.transports.delete(id);
    }
  }
  room.sessions.delete(username);
  return {};
}

/** 拉取当前房间内可订阅的 Producer 列表（不含自己，供晚进房的观众补齐画面） */
async function handleGetProducers(room, payload, username) {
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
  await room.router.close();
  rooms.delete(roomId);
  const entry = workers.find((w) => w.id === room.workerId);
  if (entry) entry.rooms = Math.max(0, entry.rooms - 1);
  console.log(`[sfu] 房间 ${roomId} 已关闭并销毁 (worker=${room.workerId}, router 数: ${rooms.size})`);
}

function bindTransportEvents(room, transportId, transport) {
  transport.on('close', () => room.transports.delete(transportId));
  // ---- 媒体面状态观测 ----
  transport.on('icestatechange', (state) => console.log(`[sfu] transport ${transportId.slice(0, 8)} ICE: ${state}`));
  transport.on('dtlsstatechange', (state) => console.log(`[sfu] transport ${transportId.slice(0, 8)} DTLS: ${state}`));
  transport.on('connectionstatechange', (state) => console.log(`[sfu] transport ${transportId.slice(0, 8)} CONN: ${state}`));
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

wss.on('connection', (socket) => {
  console.log('[sfu] Spring 内部通道已连接');

  socket.on('message', async (raw) => {
    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch {
      return;
    }
    // 服务端管理类请求（不带 sessionId 视为 Spring 直接调用）
    // 安全前提：能走到这里的 socket 已在握手阶段通过共享密钥校验，
    // 即本分支的可信边界是「通道鉴权」而非消息体字段，请勿在通道鉴权之外复用本分支语义。
    if (msg.type === 'close_room') {
      if (!msg.roomId) {
        socket.send(JSON.stringify({ requestId: msg.requestId, ok: false, error: 'close_room 缺少 roomId' }));
        return;
      }
      await handleCloseRoom(msg.roomId);
      socket.send(JSON.stringify({ requestId: msg.requestId, ok: true, data: {} }));
      return;
    }

    const { requestId, sessionId: username, roomId, type, payload } = msg;
    if (requestId == null || username == null || roomId == null || type == null) {
      socket.send(JSON.stringify({ requestId, ok: false, error: '消息缺少 requestId/sessionId/roomId/type' }));
      return;
    }

    let room;
    try {
      room = await getOrCreateRoom(roomId, socket);
      room.sessions.set(username, socket);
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
        socket.send(JSON.stringify({ requestId, ok: false, error: `未知信令类型: ${type}` }));
        return;
      }
      const data = await handler(room, payload, username);
      socket.send(JSON.stringify({ requestId, ok: true, data: data ?? {} }));
    } catch (err) {
      socket.send(JSON.stringify({ requestId, ok: false, error: err.message || 'sfu 内部错误' }));
    }
  });

  socket.on('close', () => {
    // Spring 连接整体断开：清理它持有的所有房间会话（延迟处理，避免重连竞态）
    for (const room of rooms.values()) {
      for (const [username, s] of [...room.sessions]) {
        if (s === socket) room.sessions.delete(username);
      }
    }
    console.log('[sfu] Spring 内部通道断开');
  });
});

async function shutdown() {
  if (shuttingDown) return;
  shuttingDown = true;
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