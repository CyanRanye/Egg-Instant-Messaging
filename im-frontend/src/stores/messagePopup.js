import { reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import { wsBaseUrl, avatarUrl as buildAvatarUrl } from '@/js/common/asset-url.js'
import { attachHeartbeat, isSessionEnded } from '../utils/wsHeartbeat'
import { buildWsUrl } from '../js/common/ws-url.js'

export const useMessagePopupStore = defineStore('messagePopup', () => {
  const popupData = reactive({
    visible: false,
    sender: '',
    senderUsername: '',
    avatar: null,
    content: '',
    timestamp: ''
  })

  let hideTimer = null

  const soundEnabled = ref(true)
  const soundSetting = ref('chime')
  let audioContext = null

  const soundOptions = [
    { value: 'chime', label: '清脆铃声' },
    { value: 'ding', label: '经典提示' },
    { value: 'soft', label: '柔和提示' },
    { value: 'off', label: '关闭声音' }
  ]

  const pendingChatUser = ref(null)
  const electronFlashActive = ref(false)
  const dndEnabled = ref(false)
  const inPrivateChat = ref(false)

  function initAudioContext() {
    if (!audioContext) {
      audioContext = new (window.AudioContext || window.webkitAudioContext)()
    }
    if (audioContext.state === 'suspended') {
      audioContext.resume()
    }
  }

  function playChime() {
    initAudioContext()
    const ctx = audioContext
    const now = ctx.currentTime
    const frequencies = [880, 1108.73, 1318.51]
    frequencies.forEach((freq, i) => {
      const osc = ctx.createOscillator()
      const gain = ctx.createGain()
      osc.type = 'sine'
      osc.frequency.value = freq
      gain.gain.setValueAtTime(0.3, now + i * 0.1)
      gain.gain.exponentialRampToValueAtTime(0.01, now + i * 0.1 + 0.3)
      osc.connect(gain)
      gain.connect(ctx.destination)
      osc.start(now + i * 0.1)
      osc.stop(now + i * 0.1 + 0.3)
    })
  }

  function playDing() {
    initAudioContext()
    const ctx = audioContext
    const now = ctx.currentTime
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = 'triangle'
    osc.frequency.setValueAtTime(800, now)
    osc.frequency.setValueAtTime(1000, now + 0.05)
    gain.gain.setValueAtTime(0.3, now)
    gain.gain.exponentialRampToValueAtTime(0.01, now + 0.4)
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start(now)
    osc.stop(now + 0.4)
  }

  function playSoft() {
    initAudioContext()
    const ctx = audioContext
    const now = ctx.currentTime
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = 'sine'
    osc.frequency.setValueAtTime(600, now)
    osc.frequency.linearRampToValueAtTime(800, now + 0.15)
    gain.gain.setValueAtTime(0.2, now)
    gain.gain.exponentialRampToValueAtTime(0.01, now + 0.5)
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start(now)
    osc.stop(now + 0.5)
  }

  function playMessageSound() {
    if (!soundEnabled.value) return
    switch (soundSetting.value) {
      case 'chime': playChime(); break
      case 'ding': playDing(); break
      case 'soft': playSoft(); break
      case 'off': break
      default: playChime()
    }
  }

  function stopElectronFlash() {
    if (electronFlashActive.value && window.electronAPI) {
      window.electronAPI.flashFrame(false)
      electronFlashActive.value = false
    }
  }

  function loadDndSetting() {
    const saved = localStorage.getItem('eim_dnd_enabled')
    if (saved !== null) {
      dndEnabled.value = saved === '1'
    }
  }

  function saveDndSetting() {
    localStorage.setItem('eim_dnd_enabled', dndEnabled.value ? '1' : '0')
    if (window.electronAPI && window.electronAPI.setSettings) {
      window.electronAPI.setSettings({ dndEnabled: dndEnabled.value })
    }
  }

  function toggleDnd() {
    dndEnabled.value = !dndEnabled.value
    saveDndSetting()
    if (!dndEnabled.value) {
      stopElectronFlash()
    }

    // 连接随勿扰状态走：勿扰不只屏蔽弹窗，常驻的消息弹窗连接也一并断开，
    // 否则消息照收、只是不弹，服务端与本地行为不一致。
    // 进入私聊页面时 PrivateChat 会建立自己的连接，不受此影响。
    if (dndEnabled.value) {
      closePopupWebSocket()
    } else {
      initPopupWebSocket()
    }
    // 上报失败静默：勿扰状态以本地为准，服务端只是用来让主叫拿到更准确的提示
    api.post('/users/dnd', { enabled: dndEnabled.value }).catch(() => {})
  }

  async function showPopup(data) {
    if (dndEnabled.value && !inPrivateChat.value) return

    popupData.sender = data.sender
    popupData.senderUsername = data.senderUsername
    popupData.avatar = data.avatar || null
    popupData.content = data.content
    popupData.timestamp = data.timestamp || new Date().toISOString()
    popupData.visible = true

    const isElectron = !!(window.electronAPI)
    if (isElectron) {
      try {
        const state = await window.electronAPI.getWindowState()
        if (!state.visible) {
          window.electronAPI.showTrayNotification({
            title: data.sender || data.senderUsername,
            body: data.content || '[图片消息]'
          })
        } else if (state.minimized) {
          window.electronAPI.flashFrame(true)
          electronFlashActive.value = true
        }
      } catch (e) {
        console.error('Electron 窗口状态获取失败:', e)
      }
    }
    playMessageSound()

    if (hideTimer) {
      clearTimeout(hideTimer)
    }
    hideTimer = setTimeout(() => {
      hidePopup()
    }, 2000)
  }

  function hidePopup() {
    popupData.visible = false
    if (hideTimer) {
      clearTimeout(hideTimer)
      hideTimer = null
    }
  }

  function updateSoundSettings(settings) {
    if (settings.soundEnabled !== undefined) {
      soundEnabled.value = settings.soundEnabled
    }
    if (settings.soundSetting !== undefined) {
      soundSetting.value = settings.soundSetting
    }
  }

  function loadSoundSettings() {
    const saved = localStorage.getItem('eim_sound_setting')
    const enabled = localStorage.getItem('eim_sound_enabled')
    if (saved) {
      soundSetting.value = saved
    }
    if (enabled !== null) {
      soundEnabled.value = enabled === '1'
      if (enabled === '0') {
        soundSetting.value = 'off'
      }
    }
    loadDndSetting()
  }

  function setPendingChatUser(username) {
    pendingChatUser.value = username
  }

  function clearPendingChatUser() {
    pendingChatUser.value = null
  }

  let popupWs = null
  let popupWsReconnectAttempts = 0
  const POPUP_WS_MAX_RECONNECT = 5
  const POPUP_WS_RECONNECT_DELAY = 3000

  function getCurrentUsernameFromToken() {
    try {
      const token = getAccessToken()
      if (!token) return ''
      const payload = token.split('.')[1]
      const decoded = JSON.parse(atob(payload))
      return decoded.sub || ''
    } catch (e) {
      return ''
    }
  }

  async function initPopupWebSocket() {
    /**
     * 会话已终结（登出 / 被顶号 / 握手被拒）：直接拒绝建连。
     * 登录页上不该有任何 WSS，凭证作废后再连也只会被服务端拒绝。
     */
    if (isSessionEnded()) {
      return
    }
    // 勿扰模式下不建立常驻弹窗连接：消息不推送、不弹窗，进入私聊页面时由页面自建连接
    if (dndEnabled.value) {
      return
    }
    // 私聊页打开期间不建弹窗连接，避免两条私聊 WS 互相顶掉
    if (popupSuspended.value) {
      return
    }
    // 已连接或正在连接时不要重建：对 CONNECTING 的 socket 直接 close，
    // 浏览器会报 "WebSocket is closed before the connection is established"
    if (popupWs && (popupWs.readyState === WebSocket.OPEN || popupWs.readyState === WebSocket.CONNECTING)) {
      return
    }
    if (popupWs) {
      const old = popupWs
      popupWs = null
      old.onclose = null
      old.onerror = null
      try { old.close(1000) } catch (e) { /* ignore */ }
    }

    // 内存无 token 时先尝试静默续期，避免直接放弃连接。
    // 页面冷启动必然处于「内存无 token」状态，直接 return 会让弹窗
    // 在冷启动后始终连不上，且没有任何报错。
    let token = getAccessToken()
    if (!token) {
      try {
        token = await ensureAccessToken()
      } catch (e) {
        console.warn('[弹窗WS] 续期失败，暂不建立连接:', e)
      }
    }
    if (!token) {
      console.warn('[弹窗WS] 无可用 token，跳过连接（待登录后再试）')
      return
    }

    // 等待 token 续期期间可能已进入私聊页并 suspend，避免此时又建一条连接
    if (popupSuspended.value) {
      return
    }

    const publicIp = getCachedPublicIp()
    const wsUrl = buildWsUrl(`${wsBaseUrl()}/wss/private-chat`, {
      token,
      cip: publicIp,
      // popup=1：告知服务端这是弹窗专用连接，不做离线消息补发。
      // 否则登录后弹窗作为「第一条连接」收到最近 200 条历史，每条都被当成
      // 新消息弹一次、响一次提示音；且每次从私聊页切回（suspend→resume）
      // 重建连接都会重演一遍，表现为「切个页面弹窗就一直弹」。
      popup: 1,
    })
    const ws = new WebSocket(wsUrl)
    attachHeartbeat(ws)
    popupWs = ws

    ws.onmessage = async (event) => {
      try {
        const message = JSON.parse(event.data)
        if (message.type !== 'message') return
        // replay 是重连历史回放帧（服务端补发），不是新消息，绝不弹窗
        if (message.replay) return

        const currentUser = getCurrentUsernameFromToken()
        if (message.receiver !== currentUser) return
        if (message.sender === currentUser) return

        let avatar = null
        let nickname = message.senderNickname || ''
        try {
          const response = await api.get(`/profile/by-username?username=${encodeURIComponent(message.sender)}`)
          if (response.ok) {
            const profile = await response.json()
            if (profile.avatar) {
              avatar = buildAvatarUrl(profile.avatar)
            }
            if (profile.nickname) {
              nickname = profile.nickname
            }
          }
        } catch (e) {
          console.error('获取头像用于弹窗失败:', e)
        }

        const displayContent = message.content
          ? (message.content.length > 50 ? message.content.substring(0, 50) + '...' : message.content)
          : '[图片消息]'

        showPopup({
          // sender 用于展示（昵称优先），senderUsername 是账户号，点击跳转仍用它
          sender: nickname || message.sender,
          senderUsername: message.sender,
          avatar: avatar,
          content: displayContent,
          timestamp: message.time || new Date().toISOString()
        })
      } catch (e) {
        console.error('解析弹窗消息失败:', e)
      }
    }

    ws.onclose = (event) => {
      // 只处理当前连接；旧连接晚到的 close 不应再触发重连
      if (popupWs !== ws) return
      popupWs = null
      if (popupSuspended.value) return
      // 会话已终结（被顶号 / 凭证失效）：凭证作废后再连只会被服务端拒绝，
      // 弹窗 WS 挂在 App.vue 上、不随 MainLayout 卸载，若不拦住会无限重连刷爆日志
      if (isSessionEnded()) return
      if (event.code !== 1000 && popupWsReconnectAttempts < POPUP_WS_MAX_RECONNECT) {
        const delay = POPUP_WS_RECONNECT_DELAY * Math.pow(2, popupWsReconnectAttempts)
        setTimeout(() => {
          popupWsReconnectAttempts++
          initPopupWebSocket()
        }, delay)
      }
    }

    ws.onerror = () => {
      if (popupWs !== ws) return
      console.error('弹窗消息连接失败，正在重试...')
    }
  }

  function closePopupWebSocket() {
    if (popupWs) {
      const ws = popupWs
      popupWs = null
      ws.onclose = null
      ws.onerror = null
      try { ws.close(1000) } catch (e) { /* ignore */ }
    }
  }

  const popupSuspended = ref(false)

  function suspendPopupWebSocket() {
    popupSuspended.value = true
    closePopupWebSocket()
  }

  function resumePopupWebSocket() {
    popupSuspended.value = false
    popupWsReconnectAttempts = 0
    initPopupWebSocket()
  }

  return {
    popupData,
    soundEnabled,
    soundSetting,
    soundOptions,
    pendingChatUser,
    electronFlashActive,
    dndEnabled,
    inPrivateChat,
    showPopup,
    hidePopup,
    stopElectronFlash,
    updateSoundSettings,
    loadSoundSettings,
    playMessageSound,
    toggleDnd,
    setPendingChatUser,
    clearPendingChatUser,
    initPopupWebSocket,
    closePopupWebSocket,
    suspendPopupWebSocket,
    resumePopupWebSocket
  }
})