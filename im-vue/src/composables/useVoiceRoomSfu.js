/**
 * 语音房 native 媒体面（mediasoup SFU）
 * ============================================================
 * 复用直播使用的 sfu-server：同一套 mediasoup Router / Transport / Producer / Consumer，
 * 靠 roomId（语音房名）做房间隔离，不与直播房间号冲突。
 *
 * 与直播的差异：
 *  - 只走音频，不推视频，没有 simulcast / 清晰度切换；
 *  - 直播用 sfuInternalClient.setEventConsumer 推 new_producer 事件，那是全局单例、已被直播占用，
 *    语音房改用定时轮询 get_producers 发现新流（handleConsume 自带幂等，重复订阅不会放大带宽）；
 *  - 信令走的仍是 /wss/lts-chat 上的 sfu_xxx 信封，由 TemporaryChatHandler 白名单透传。
 */
import {
  createSfuRequester,
  createMediasoupDevice,
  createSendTransport,
  createRecvTransport,
  produceTrack,
} from './useSfuSession.js'

const POLL_INTERVAL_MS = 2000

export function createVoiceRoomSfu() {
  let sfu = null
  let device = null
  let sendTransport = null
  let recvTransport = null
  let localStream = null
  let producer = null
  let roomKey = ''
  let username = ''
  let epoch = 0
  let pollTimer = null
  /** producerId -> { consumer, audioEl } */
  const consumers = new Map()
  let onStateChange = null
  let onError = null
  let onTransportFailed = null
  /** 一次会话只上报一次媒体失败：recv/send 两条 transport 会同时异常 */
  let transportFailureNotified = false
  /** 当前正在推流的账号集合（含自己），由轮询结果刷新，供「谁在说话」面板使用 */
  let onSpeakersChange = null
  let speakers = new Set()

  function emitSpeakers() {
    if (!onSpeakersChange) return
    onSpeakersChange(Array.from(speakers))
  }

  function stopPolling() {
    if (pollTimer) {
      clearInterval(pollTimer)
      pollTimer = null
    }
  }

  /**
   * 轮询重入锁：上一轮 consume 还没结束时跳过本轮，
   * 否则同一个 recvTransport 上会并发生成 SDP，触发重复 a=msid 解析失败。
   */
  let pollInFlight = false

  async function pollProducers() {
    if (!sfu || pollInFlight) return
    pollInFlight = true
    try {
      const data = await sfu.request('get_producers', {})
      const list = Array.isArray(data?.producers) ? data.producers : []
      // 刷新「谁在推流」：只统计 audio producer
      const next = new Set()
      for (const info of list) {
        if (info.kind !== 'audio') continue
        if (info.username) next.add(info.username)
      }
      // 自己开麦时服务端 get_producers 会过滤掉本人，这里补回来
      if (producer && !producer.closed) next.add(username)
      if (next.size !== speakers.size || Array.from(next).some(u => !speakers.has(u))) {
        speakers = next
        emitSpeakers()
      }
      for (const info of list) {
        if (info.kind !== 'audio') continue
        if (info.username === username) continue
        await ensureConsumerWithServerParams(info)
      }
    } catch (e) {
      onError?.(new Error('轮询语音流失败: ' + (e?.message || e)))
    } finally {
      pollInFlight = false
    }
  }

  /** 走服务端 consume：只传 producerId + 本地 rtpCapabilities，rtpParameters 由服务端返回 */
  async function ensureConsumerWithServerParams(info) {
    if (!recvTransport || !device) return
    if (consumers.has(info.id)) return
    try {
      const data = await sfu.request('consume', {
        transportId: recvTransport.id,
        producerId: info.id,
        rtpCapabilities: device.rtpCapabilities,
      })
      // consume 返回 Promise，必须 await：不等待会让多个 consumer 并发协商，
      // 生成的 SDP 里出现重复 a=msid，浏览器直接报
      // "Failed to parse SessionDescription. Duplicate a=msid lines detected"
      const consumer = await recvTransport.consume({
        producerId: data.producerId,
        id: data.id,
        kind: data.kind,
        rtpParameters: data.rtpParameters,
        appData: { username: info.username },
      })
      await sfu.request('resume', { consumerId: data.id })
      const audioEl = document.createElement('audio')
      audioEl.autoplay = true
      audioEl.dataset.voiceUser = info.username || ''
      audioEl.srcObject = new MediaStream([consumer.track])
      audioEl.play().catch(() => {})
      document.body.appendChild(audioEl)
      consumers.set(info.id, { consumer, audioEl })
      onStateChange?.('connected')
    } catch (e) {
      // 对端刚断流时 consume 会失败，属于正常竞态，不弹错误
      console.debug('[voice-sfu] consume 跳过', info.id, e?.message || e)
    }
  }

  function notifyTransportFailure(state) {
    if (transportFailureNotified) return
    transportFailureNotified = true
    onTransportFailed?.(state)
  }

  async function join({ socket, roomId, user, hooks = {} }) {
    roomKey = roomId
    username = user
    onStateChange = hooks.onStateChange || null
    onError = hooks.onError || null
    onSpeakersChange = hooks.onSpeakersChange || null
    onTransportFailed = hooks.onTransportFailed || null
    transportFailureNotified = false
    epoch++
    const myEpoch = epoch

    sfu = createSfuRequester({ socket, roomId })
    device = await createMediasoupDevice(sfu)
    if (myEpoch !== epoch) return

    recvTransport = await createRecvTransport(sfu, device, { onFailed: notifyTransportFailure })
    onStateChange?.('connected')

    stopPolling()
    pollTimer = setInterval(() => {
      if (myEpoch === epoch) pollProducers().catch(() => {})
    }, POLL_INTERVAL_MS)
    await pollProducers()
  }

  /** 开启麦克风：建发送 transport 并生产一路 audio */
  async function enableMic() {
    if (!sfu || !device || producer) return
    localStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: false },
    })
    const track = localStream.getAudioTracks()[0]
    sendTransport = await createSendTransport(sfu, device, { onFailed: notifyTransportFailure })
    producer = await produceTrack(sfu, sendTransport, track, {
      kind: 'audio',
      appData: { username },
    })
    // 自己开麦后立即刷新面板，不等下一轮轮询
    speakers.add(username)
    emitSpeakers()
  }

  /** 关闭麦克风：停本地轨并关闭 producer（其他成员轮询 get_producers 会看到它消失） */
  async function disableMic() {
    if (producer) {
      try { await sfu.request('close_producer', { producerId: producer.id }) } catch (e) { /* 忽略 */ }
      try { producer.close() } catch (e) { /* 忽略 */ }
      producer = null
    }
    if (sendTransport) {
      try { sendTransport.close() } catch (e) { /* 忽略 */ }
      sendTransport = null
    }
    if (localStream) {
      localStream.getTracks().forEach(t => t.stop())
      localStream = null
    }
    speakers.delete(username)
    emitSpeakers()
  }

  /** 静音/取消静音（不移除 producer，避免其他成员反复建 consumer） */
  async function setMicEnabled(enabled) {
    if (!producer) return
    producer.track.enabled = enabled
  }

  /** 关闭接收：把所有 <audio> 静音 */
  function setReceiveEnabled(enabled) {
    for (const { audioEl } of consumers.values()) {
      audioEl.muted = !enabled
    }
  }

  async function leave() {
    epoch++
    stopPolling()
    await disableMic()
    for (const { consumer, audioEl } of consumers.values()) {
      try { consumer.close() } catch (e) { /* 忽略 */ }
      try { audioEl.remove() } catch (e) { /* 忽略 */ }
    }
    consumers.clear()
    if (recvTransport) {
      try { await sfu.request('leave_room', {}) } catch (e) { /* 忽略 */ }
      try { recvTransport.close() } catch (e) { /* 忽略 */ }
      recvTransport = null
    }
    device = null
    sfu = null
    roomKey = ''
    onStateChange = null
    onError = null
    onTransportFailed = null
    transportFailureNotified = false
    onSpeakersChange = null
    speakers = new Set()
  }

  return {
    join,
    enableMic,
    disableMic,
    setMicEnabled,
    setReceiveEnabled,
    leave,
    /** 由 VoiceChatRoom 的 WS onmessage 收到 sfu_response 时调用 */
    handleMessage: (msg) => sfu ? sfu.handleSfuMessage(msg) === true : false,
    get active() { return !!sfu },
  }
}

export default { createVoiceRoomSfu }
