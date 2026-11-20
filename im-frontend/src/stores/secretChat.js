import { reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { wsBaseUrl } from '@/js/common/asset-url.js'
import { attachHeartbeat, isSessionEnded } from '@/utils/wsHeartbeat'
import { buildWsUrl } from '@/js/common/ws-url.js'
import { readSecretReceiveMode, writeSecretReceiveMode, readSecretPopupMode, writeSecretPopupMode } from '@/js/common/settings.js'

/**
 * 密聊状态中心。
 *
 * 职责：
 * - 维护一条「常驻密聊 WSS」（登录后建立，接收模式为 none 时永不建立）；
 * - 会话列表由服务端 session_started / session_ended 帧驱动，消息不落本地历史；
 * - 收到 secret_message 时按「消息提示」偏好决定弹窗或完全静默；
 *   若用户当前已在密聊页面内，消息直接上屏，不再弹窗。
 *
 * 注意：密聊永远只显示固定提示文案「有新的密聊消息」，不展示发送者昵称与内容，
 * 防止截图泄露身份与内容（对齐钉钉密聊的头像昵称打码思路）。
 */
export const useSecretChatStore = defineStore('secretChat', () => {
  const RECEIVE_NONE = 'none'
  const RECEIVE_FRIENDS = 'friends'
  const RECEIVE_ALL = 'all'
  const POPUP_ON = 'popup'
  const POPUP_SILENT = 'silent'

  function currentUsername() {
    try {
      const token = getAccessToken()
      if (!token) return ''
      const payload = JSON.parse(atob(token.split('.')[1]))
      return payload.sub || ''
    } catch (e) {
      return ''
    }
  }

  const receiveMode = ref(readSecretReceiveMode())
  const popupMode = ref(readSecretPopupMode())

  /** 会话列表：{ sessionId, peer, peerNickname, time } */
  const sessions = ref([])
  /** 弹窗（固定文案，不含任何身份/内容信息） */
  const popupVisible = ref(false)
  const inSecretChat = ref(false)
  /** 外部（弹窗）请求打开密聊页的自增信号，由 MainLayout 监听后切页 */
  const openRequest = ref(0)

  let hideTimer = null
  let ws = null
  let reconnectAttempts = 0
  const MAX_RECONNECT = 5
  const RECONNECT_DELAY = 3000
  const popupWsSuspended = ref(false)

  function upsertSession(frame) {
    const sid = frame.sessionId
    if (!sid) return
    const idx = sessions.value.findIndex(s => s.sessionId === sid)
    const item = {
      sessionId: sid,
      peer: frame.peer || '',
      peerNickname: frame.peerNickname || frame.peer || '',
      peerAvatar: frame.peerAvatar || '',
      time: frame.time || Date.now()
    }
    if (idx >= 0) sessions.value[idx] = item
    else sessions.value.unshift(item)
  }

  function removeSession(sid) {
    sessions.value = sessions.value.filter(s => s.sessionId !== sid)
    // 会话结束即清空该会话的内存消息（服务端 key 也已删除）
    const list = messagesBySession[sid]
    if (list) {
      for (const m of list) {
        const t = burnTimersForCache.get(m.id)
        if (t) { clearTimeout(t); burnTimersForCache.delete(m.id) }
      }
      delete messagesBySession[sid]
    }
  }

  function showPopup() {
    popupVisible.value = true
    if (hideTimer) clearTimeout(hideTimer)
    hideTimer = setTimeout(() => { popupVisible.value = false }, 2000)
  }

  function handleFrame(frame) {
    const type = frame.type
    if (type === 'session_started') {
      upsertSession(frame)
    } else if (type === 'session_ended') {
      removeSession(frame.sessionId)
    } else if (type === 'secret_message') {
      // 消息不落本地历史：仅通过 lastMessageFrame 递交给当前打开的密聊页上屏，
      // 页面按 ttl 倒计时销毁；同时触发提示，30 秒后服务端删除 key。
      lastMessageFrame.value = { ...frame, _seq: Date.now() + Math.random() }
      cacheMessage(frame)
      // 自己发的消息（多端同步帧）不弹窗
      if (frame.sender && frame.sender === currentUsername()) return
      // 「拒绝弹窗」= 完全不提示
      if (popupMode.value !== POPUP_ON) return
      // 已在密聊页内：消息已经直接上屏，不再弹窗打扰
      if (inSecretChat.value) return
      showPopup()
      // Electron：托盘通知固定文案，不显示发送者与内容
      if (window.electronAPI && window.electronAPI.getWindowState && window.electronAPI.showTrayNotification) {
        window.electronAPI.getWindowState().then(state => {
          if (!state.visible) {
            window.electronAPI.showTrayNotification({
              title: '密聊',
              body: '有新的密聊消息'
            })
          }
        }).catch(() => {})
      }
    } else if (type === 'error') {
      // 发起失败等错误由发起页面通过 pendingError 读取，这里仅记录
      lastError.value = frame.message || '密聊操作失败'
    }
  }

  const lastError = ref('')
  /** 供密聊页面 watch 上屏的最新消息帧 */
  const lastMessageFrame = ref(null)
  /**
   * 内存消息缓存：只保留尚未到期的消息（与服务端 30 秒 TTL 对齐）。
   * 不落 localStorage / 不落库；到点从内存移除，刷新页面即全部消失——这就是「阅后即焚」。
   */
  const messagesBySession = reactive({})
  const burnTimersForCache = new Map()

  function cacheMessage(frame) {
    const sid = frame.sessionId
    if (!sid) return
    if (!messagesBySession[sid]) messagesBySession[sid] = []
    const msg = {
      id: frame.id,
      sessionId: sid,
      sender: frame.sender,
      content: frame.content,
      time: frame.time || Date.now(),
      expiresAt: Date.now() + (frame.ttl || 30) * 1000
    }
    messagesBySession[sid].push(msg)
    const timer = setTimeout(() => {
      messagesBySession[sid] = (messagesBySession[sid] || []).filter(m => m.id !== msg.id)
      burnTimersForCache.delete(msg.id)
    }, (frame.ttl || 30) * 1000)
    burnTimersForCache.set(msg.id, timer)
  }

  function messagesOf(sid) {
    const now = Date.now()
    const list = (messagesBySession[sid] || []).filter(m => m.expiresAt > now)
    return list
  }

  function consumeError() {
    const msg = lastError.value
    lastError.value = ''
    return msg
  }

  function isEnabled() {
    return receiveMode.value !== RECEIVE_NONE
  }

  function initWebSocket() {
    if (!isEnabled()) return
    if (isSessionEnded()) return
    if (popupWsSuspended.value) return
    if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return
    if (ws) {
      const old = ws
      ws = null
      old.onclose = null
      old.onerror = null
      try { old.close(1000) } catch (e) { /* ignore */ }
    }
    let token = getAccessToken()
    if (!token) return
    const url = buildWsUrl(`${wsBaseUrl()}/wss/secret-chat`, {
      token,
      cip: getCachedPublicIp()
    })
    const socket = new WebSocket(url)
    ws = socket
    attachHeartbeat(socket)
    socket.onopen = () => {
      reconnectAttempts = 0
      flushPendingStart(socket)
    }
    socket.onmessage = (event) => {
      let frame
      try { frame = JSON.parse(event.data) } catch (e) { return }
      handleFrame(frame)
    }
    socket.onerror = () => { /* onclose 统一处理重连 */ }
    socket.onclose = (event) => {
      if (ws !== socket) return
      ws = null
      if (event.code !== 1000 && reconnectAttempts < MAX_RECONNECT && isEnabled() && !popupWsSuspended.value) {
        const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts++)
        setTimeout(() => initWebSocket(), delay)
      }
    }
  }

  function closeWebSocket() {
    if (ws) {
      const old = ws
      ws = null
      old.onclose = null
      old.onerror = null
      try { old.close(1000) } catch (e) { /* ignore */ }
    }
    sessions.value = []
    popupVisible.value = false
    pendingStart = null
    for (const timer of burnTimersForCache.values()) clearTimeout(timer)
    burnTimersForCache.clear()
    Object.keys(messagesBySession).forEach(k => delete messagesBySession[k])
  }

  /** 切换接收模式：none 时断开 WSS 并上报服务端；非 none 时建立连接。 */
  async function setReceiveMode(value) {
    const next = [RECEIVE_NONE, RECEIVE_FRIENDS, RECEIVE_ALL].includes(value) ? value : RECEIVE_NONE
    receiveMode.value = next
    writeSecretReceiveMode(next)
    if (window.electronAPI && window.electronAPI.setSettings) {
      window.electronAPI.setSettings({ secretReceiveMode: next }).catch(() => {})
    }
    try { await api.post('/v1/secret-chat/preferences', { receiveMode: next, popupMode: popupMode.value }) } catch (e) { /* ignore */ }
    if (next === RECEIVE_NONE) closeWebSocket()
    else initWebSocket()
  }

  async function setPopupMode(value) {
    const next = value === POPUP_SILENT ? POPUP_SILENT : POPUP_ON
    popupMode.value = next
    // 切到「拒绝弹窗」时立刻收掉正在显示的弹窗，避免设置完还挂着提示
    if (next === POPUP_SILENT) {
      popupVisible.value = false
    }
    writeSecretPopupMode(next)
    if (window.electronAPI && window.electronAPI.setSettings) {
      window.electronAPI.setSettings({ secretPopupMode: next }).catch(() => {})
    }
    try { await api.post('/v1/secret-chat/preferences', { receiveMode: receiveMode.value, popupMode: next }) } catch (e) { /* ignore */ }
  }

  /** 从服务端加载偏好（登录后调用），以服务端为准覆盖本地。 */
  async function loadPreferences() {
    try {
      const res = await api.get('/v1/secret-chat/preferences')
      if (res && res.ok) {
        const data = await res.json()
        receiveMode.value = [RECEIVE_NONE, RECEIVE_FRIENDS, RECEIVE_ALL].includes(data.receiveMode)
          ? data.receiveMode : readSecretReceiveMode()
        popupMode.value = data.popupMode === POPUP_SILENT ? POPUP_SILENT : POPUP_ON
        writeSecretReceiveMode(receiveMode.value)
        writeSecretPopupMode(popupMode.value)
      }
    } catch (e) { /* 网络异常时用本地默认 */ }
  }

  /**
   * 发起密聊：通过常驻 WSS 发送 start 帧。
   *
   * 若 WSS 尚未连上（从私聊/群聊页刚跳转过来常见），把请求暂存，连接建立后自动补发，
   * 避免「点了发起却什么都没发生」。返回 false 仅表示密聊功能本身被关闭。
   */
  let pendingStart = null

  function startChat(target, clientId) {
    if (!isEnabled()) return false
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      pendingStart = { target, clientId }
      initWebSocket()
      return true
    }
    ws.send(JSON.stringify({ type: 'start', target, clientId }))
    return true
  }

  function flushPendingStart(socket) {
    if (!pendingStart) return
    const req = pendingStart
    pendingStart = null
    try {
      socket.send(JSON.stringify({ type: 'start', target: req.target, clientId: req.clientId }))
    } catch (e) { /* 连接刚断开，交由用户重试 */ }
  }

  function clearPendingStart() {
    pendingStart = null
  }

  function sendMessage(sessionId, content, clientId) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return false
    ws.send(JSON.stringify({ type: 'message', sessionId, content, clientId }))
    return true
  }

  function endChat(sessionId) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return false
    ws.send(JSON.stringify({ type: 'end', sessionId }))
    return true
  }

  function setInSecretChat(value) {
    inSecretChat.value = value
    // 进入密聊页时收掉弹窗：消息已经在页面内直接展示
    if (value) popupVisible.value = false
  }

  /** 请求打开密聊页（弹窗点击时调用） */
  function requestOpen() {
    hidePopup()
    openRequest.value++
  }

  return {
    RECEIVE_NONE, RECEIVE_FRIENDS, RECEIVE_ALL, POPUP_ON, POPUP_SILENT,
    receiveMode, popupMode, sessions, popupVisible, inSecretChat, openRequest, lastError, lastMessageFrame,
    isEnabled, initWebSocket, closeWebSocket, loadPreferences, setReceiveMode, setPopupMode,
    startChat, sendMessage, endChat, setInSecretChat, hidePopup: () => { popupVisible.value = false },
    clearPendingStart, requestOpen,
    consumeError, messagesBySession, messagesOf
  }
})
