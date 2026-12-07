/**
 * SFU 媒体会话模块（mediasoup-client）
 *
 * 用途：
 *  - createSfuRequester：把浏览器 <-> Spring <-> sfu-server 的信令封装成 request/response，
 *    信令消息类型为 sfu_xxx，响应通过 requestId 匹配（sfu_response），
 *    Node 主动事件由业务组件自行用 handleSfuMessage 分发。
 *  - 提供设备/发送接收 transport/生产消费的若干工具函数，Host 与 Viewer 复用。
 */
import { Device } from 'mediasoup-client'

/**
 * 创建 SFU 信令请求器
 * @param {{ socket: WebSocket, roomId: String }} opts
 */
export function createSfuRequester({ socket, roomId, requestTimeout = 15000, retries = 2 }) {
  const pending = new Map()
  let seq = 0

  function sendOnce(type, payload) {
    const requestId = `fe-${Date.now()}-${++seq}`
    return new Promise((resolve, reject) => {
      pending.set(requestId, { resolve, reject })
      try {
        socket.send(JSON.stringify({ type: `sfu_${type}`, roomId, requestId, payload: payload ?? {} }))
      } catch (e) {
        pending.delete(requestId)
        reject(new Error('信令通道不可用: ' + e.message))
        return
      }
      setTimeout(() => {
        if (pending.has(requestId)) {
          pending.delete(requestId)
          reject(new Error(`SFU 信令超时: ${type}`))
        }
      }, requestTimeout)
    })
  }

  /**
   * 只对「快速失败且可安全重放」的错误重试：
   *  - 服务端限速 / 正在下线 / 内部通道未连接：消息没有进入媒体面，重放不会产生副作用
   *  - 超时不重试：说明链路可能已假死，交给 transport 失败检测走整体重连，
   *    否则最坏要等 3 × 15s 才对外报错
   */
  function isTransient(err) {
    return /过于频繁|限速|正在下线|通道未连接|内部通道已断开|内部通道请求/.test(String(err?.message || err))
  }

  async function request(type, payload, opts = {}) {
    const maxRetries = Number.isInteger(opts.retries) ? opts.retries : retries
    for (let attempt = 0; ; attempt++) {
      try {
        return await sendOnce(type, payload)
      } catch (e) {
        if (attempt >= maxRetries || !isTransient(e)) throw e
        await new Promise(r => setTimeout(r, 200 * (attempt + 1) + Math.random() * 100))
      }
    }
  }

  /**
   * 处理一条来自服务器的消息；
   * 返回 true 表示已消费（sfu_response），false 表示非 SFU 消息或需要外部处理的 sfu_event
   */
  function handleSfuMessage(message) {
    if (message.type === 'sfu_response') {
      const item = pending.get(message.requestId)
      if (item) {
        pending.delete(message.requestId)
        if (message.ok) item.resolve(message.data ?? {})
        else item.reject(new Error(message.error || 'SFU 服务错误'))
      }
      return true
    }
    if (message.type === 'sfu_event') return 'event'
    return false
  }

  return { request, handleSfuMessage }
}

/** 获取 Router 能力并创建 Device（fail 时抛错） */
export async function createMediasoupDevice(sfu) {
  const { rtpCapabilities } = await sfu.request('get_router_rtp_capabilities')
  const device = new Device()
  await device.load({ routerRtpCapabilities: rtpCapabilities })
  return device
}

async function createTransportParams(sfu, transportId, iceParameters, iceCandidates, dtlsParameters) {
  return { id: transportId, iceParameters, iceCandidates, dtlsParameters }
}

/** 短暂抖动（ICE 候选切换）不触发整体重连，持续断开超过该时长才上报 */
const TRANSPORT_DISCONNECT_GRACE_MS = 5000

/**
 * 媒体面健康监测：transport 进入 failed 或持续 disconnected 时通知上层。
 * 信令 WebSocket 与媒体 transport 是两条独立链路——SFU 进程重启时浏览器
 * 到 Spring 的 WebSocket 不会断，只盯 socket.onclose 会永久停在最后一帧。
 */
function watchTransportFailure(transport, onFailed) {
  if (typeof onFailed !== 'function') return
  let timer = null
  let notified = false
  const notify = (state) => {
    if (notified) return
    notified = true
    if (timer) {
      clearTimeout(timer)
      timer = null
    }
    onFailed(state)
  }
  transport.on('connectionstatechange', (state) => {
    if (state === 'failed') {
      notify(state)
      return
    }
    if (state === 'disconnected') {
      if (!timer) {
        timer = setTimeout(() => {
          timer = null
          notify('disconnected')
        }, TRANSPORT_DISCONNECT_GRACE_MS)
      }
      return
    }
    if (timer) {
      clearTimeout(timer)
      timer = null
    }
  })
}

/** 创建发送 Transport（主播推流用），绑定 connect/produce 信令回调 */
export async function createSendTransport(sfu, device, hooks = {}) {
  const data = await sfu.request('create_webrtc_transport', { role: 'producer' })
  const transport = device.createSendTransport(await createTransportParams(sfu, data.transportId, data.iceParameters, data.iceCandidates, data.dtlsParameters))

  transport.on('connect', async ({ dtlsParameters }, callback, errback) => {
    try {
      await sfu.request('connect_transport', { transportId: transport.id, dtlsParameters })
      callback()
    } catch (e) { errback(e) }
  })

  transport.on('produce', async ({ kind, rtpParameters, appData }, callback, errback) => {
    try {
      const { id } = await sfu.request('produce', { transportId: transport.id, kind, rtpParameters, appData })
      callback({ id })
    } catch (e) { errback(e) }
  })

  transport.on('connectionstatechange', (state) => {
    if (state === 'failed' || state === 'disconnected') {
      console.warn(`[sfu] 发送 transport 状态: ${state}（若跨机，检查 SFU_ANNOUNCED_IP 是否为可达 IP、UDP 40000-49999 是否放行）`)
    }
  })

  watchTransportFailure(transport, hooks.onFailed)

  return transport
}

/** 创建接收 Transport（观众拉流用），绑定 connect 信令回调 */
export async function createRecvTransport(sfu, device, hooks = {}) {
  const data = await sfu.request('create_webrtc_transport', { role: 'consumer' })
  const transport = device.createRecvTransport(await createTransportParams(sfu, data.transportId, data.iceParameters, data.iceCandidates, data.dtlsParameters))

  transport.on('connect', async ({ dtlsParameters }, callback, errback) => {
    try {
      await sfu.request('connect_transport', { transportId: transport.id, dtlsParameters })
      callback()
    } catch (e) { errback(e) }
  })

  // 接收 transport 若一直连不上，video 元素会永远 readyState=0（黑屏）：
  // 绝大多数是 SFU 的 ICE 候选是 127.0.0.1（只配了同机）或 UDP 端口被防火墙拦了
  transport.on('connectionstatechange', (state) => {
    if (state === 'failed' || state === 'disconnected') {
      console.warn(`[sfu] 接收 transport 状态: ${state}（若跨机，检查 SFU_ANNOUNCED_IP 是否为可达 IP、UDP 40000-49999 是否放行）`)
    }
  })

  watchTransportFailure(transport, hooks.onFailed)

  return transport
}

/**
 * 在发送 Transport 上生产一路流
 * @param {{ kind, encodings, codecOptions, appData }} opts
 *   - encodings 传多条（带 rid）即启用 simulcast；数组必须「由低到高」，index 即 spatialLayer
 *   - appData 会原样透传到服务端 Producer，供观众端渲染清晰度挡位
 */
export async function produceTrack(sfu, transport, track, { kind, encodings, codecOptions, appData } = {}) {
  const producer = await transport.produce({
    track,
    encodings,
    codecOptions,
    appData: { kind, ...(appData || {}) },
  })
  return producer
}

/**
 * 切换观看清晰度挡位（观众端）
 * @param {string} consumerId 服务端 consumer id（等于 mediasoup-client consumer.id）
 * @param {number} spatialLayer 目标空间层，0 = 最低；传最大层索引等价于「自动」
 */
export function setPreferredLayers(sfu, consumerId, spatialLayer) {
  if (!sfu || !consumerId || typeof spatialLayer !== 'number') return Promise.resolve(null)
  return sfu.request('set_preferred_layers', { consumerId, spatialLayer })
}

/**
 * 运行期调整 Producer 各 spatial layer 的编码上限。
 *
 * mediasoup-client 的公开 API setRtpEncodingParameters(params) 会把同一组参数
 * 应用到**所有**层，没法给 480P / 720P / 1080P 分别设上限。这里优先走底层
 * RTCRtpSender.setParameters 精确改每一层；若拿不到 sender（非标准实现），
 * 退化为公开 API 统一设置，至少保证顶层能被抬高。
 *
 * 只改 maxBitrate / maxFramerate 不需要重新协商 SDP，也不会影响已建立的 RTP 流。
 *
 * @param {object} producer mediasoup-client Producer
 * @param {Array<{maxBitrate?:number,maxFramerate?:number}>} updates 与 encodings 同序
 * @returns {Promise<boolean>} 是否精确按层更新成功
 */
export async function updateProducerEncodings(producer, updates) {
  if (!producer || producer.closed || !Array.isArray(updates) || updates.length === 0) return false

  const sender = producer._rtpSender
  if (sender && typeof sender.getParameters === 'function' && typeof sender.setParameters === 'function') {
    try {
      const parameters = sender.getParameters()
      if (parameters.encodings?.length) {
        parameters.encodings.forEach((encoding, index) => {
          const update = updates[index]
          if (!update) return
          if (typeof update.maxBitrate === 'number') encoding.maxBitrate = update.maxBitrate
          if (typeof update.maxFramerate === 'number') encoding.maxFramerate = update.maxFramerate
        })
        await sender.setParameters(parameters)
        return true
      }
    } catch (e) {
      console.warn('[sfu] 按层调整编码参数失败，尝试公开 API', e)
    }
  }

  // 兜底：公开 API 对所有层生效，取各层里最高的目标值，保证顶层一定能抬上去
  const top = updates.reduce((acc, item) => ({
    maxBitrate: Math.max(acc.maxBitrate, item?.maxBitrate || 0),
    maxFramerate: Math.max(acc.maxFramerate, item?.maxFramerate || 0)
  }), { maxBitrate: 0, maxFramerate: 0 })
  await producer.setRtpEncodingParameters({
    ...(top.maxBitrate ? { maxBitrate: top.maxBitrate } : {}),
    ...(top.maxFramerate ? { maxFramerate: top.maxFramerate } : {})
  })
  return false
}

/** 关闭 producer（close_producer 信令） */
export function closeProducer(sfu, producer) {
  if (producer && !producer.closed) producer.close()
  if (producer && producer.id) {
    sfu.request('close_producer', { producerId: producer.id }).catch(() => {})
  }
}

export default {
  createSfuRequester,
  createMediasoupDevice,
  createSendTransport,
  createRecvTransport,
  produceTrack,
  closeProducer,
  setPreferredLayers,
  updateProducerEncodings,
}