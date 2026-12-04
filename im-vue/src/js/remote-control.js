import { attachHeartbeat, isSessionEnded } from '../utils/wsHeartbeat'
import { buildWsUrl } from './common/ws-url.js'
import { getValidAccessToken } from './common/token-manager.js'
const RC_ICE_SERVERS = [
    { urls: 'stun:stun.l.google.com:19302' },
    { urls: 'stun:stun1.l.google.com:19302' },
    { urls: 'stun:stun2.l.google.com:19302' },
    { urls: 'stun:stun3.l.google.com:19302' },
    { urls: 'stun:stun4.l.google.com:19302' }
]

const RC_ConnectionState = {
    DISCONNECTED: 0, CONNECTING: 1, CONNECTED: 2, RECONNECTING: 3
}

const RC_CONFIG = {
    HEARTBEAT_INTERVAL: 20000, HEARTBEAT_TIMEOUT: 30000,
    MAX_RECONNECT_ATTEMPTS: 5, RECONNECT_BASE_DELAY: 2000,
    OFFER_TIMEOUT: 15000, MAX_ICE_CANDIDATES: 20,
    ICE_CANDIDATE_TIMEOUT: 30000, ICE_CANDIDATE_INTERVAL: 100,
    STATS_INTERVAL: 3000
}

// RC-METRICS-START（临时测量：被控端渲染进程，测试后删除）
const rcHostMetrics = {
    received: {},
    ipcTotalMs: 0,
    ipcMaxMs: 0,
    inactiveDropped: 0
}
if (typeof window !== 'undefined') {
    window.__rcMetrics = rcHostMetrics
    window.__rcMetricsDump = () => JSON.stringify(rcHostMetrics)
    setInterval(() => {
        try { window.electronAPI?.rcMetricsReport?.({ ...rcHostMetrics }) } catch (e) { /* ignore */ }
    }, 5000)
}
// RC-METRICS-END

const RC_BANDWIDTH = {
    MIN_BITRATE: 500 * 1024, START_BITRATE: 2000 * 1024, MAX_BITRATE: 10000 * 1024,
    LOSS_THRESHOLD_POOR: 0.1, LOSS_THRESHOLD_AVERAGE: 0.05,
    RTT_THRESHOLD_POOR: 300, RTT_THRESHOLD_AVERAGE: 150
}

/**
 * KeyboardEvent.code -> Windows 虚拟键码（物理键）
 * 用 code 而不是 key，才能正确处理右侧修饰键、小键盘、以及需要 Shift 的符号（!@#$%...）。
 */
const CODE_VK_MAP = {
    Backquote: 0xC0, Minus: 0xBD, Equal: 0xBB,
    BracketLeft: 0xDB, BracketRight: 0xDD, Backslash: 0xDC,
    Semicolon: 0xBA, Quote: 0xDE, Comma: 0xBC, Period: 0xBE, Slash: 0xBF,
    IntlBackslash: 0xE2, IntlRo: 0xE1,
    Escape: 0x1B, Tab: 0x09, CapsLock: 0x14,
    Space: 0x20, Enter: 0x0D, Backspace: 0x08,
    Insert: 0x2D, Delete: 0x2E, Home: 0x24, End: 0x23,
    PageUp: 0x21, PageDown: 0x22,
    ArrowLeft: 0x25, ArrowUp: 0x26, ArrowRight: 0x27, ArrowDown: 0x28,
    PrintScreen: 0x2C, ScrollLock: 0x91, Pause: 0x13, NumLock: 0x90,
    ShiftLeft: 0xA0, ShiftRight: 0xA1,
    ControlLeft: 0xA2, ControlRight: 0xA3,
    AltLeft: 0xA4, AltRight: 0xA5,
    MetaLeft: 0x5B, MetaRight: 0x5C, ContextMenu: 0x5D,
    Numpad0: 0x60, Numpad1: 0x61, Numpad2: 0x62, Numpad3: 0x63,
    Numpad4: 0x64, Numpad5: 0x65, Numpad6: 0x66, Numpad7: 0x67,
    Numpad8: 0x68, Numpad9: 0x69,
    NumpadMultiply: 0x6A, NumpadAdd: 0x6B, NumpadSubtract: 0x6D,
    NumpadDecimal: 0x6E, NumpadDivide: 0x6F,
    F1: 0x70, F2: 0x71, F3: 0x72, F4: 0x73, F5: 0x74, F6: 0x75,
    F7: 0x76, F8: 0x77, F9: 0x78, F10: 0x79, F11: 0x7A, F12: 0x7B,
    AudioVolumeMute: 0xAD, AudioVolumeDown: 0xAE, AudioVolumeUp: 0xAF,
    MediaPlayPause: 0xB3, MediaStop: 0xB2, MediaTrackNext: 0xB0, MediaTrackPrevious: 0xB1
}

/** 字母/数字键用规则生成，避免手写 36 项 */
for (let i = 0; i < 26; i++) {
    CODE_VK_MAP['Key' + String.fromCharCode(65 + i)] = 0x41 + i
}
for (let i = 0; i < 10; i++) {
    CODE_VK_MAP['Digit' + i] = 0x30 + i
}

export class RemoteControl {
    constructor() {
        this.role = null
        this.remoteUser = null
        this.socket = null
        this.peerConnection = null
        this.dataChannel = null
        this.localStream = null
        this.isActive = false
        this.isElectron = !!(window.electronAPI && window.electronAPI.rcMouseMove)

        this.connectionState = RC_ConnectionState.DISCONNECTED
        this.reconnectAttempts = 0
        this._reconnectTimer = null
        this._heartbeatInterval = null
        this._heartbeatTimeout = null
        this._lastHeartbeatTime = Date.now()
        this._offerTimeout = null
        this._pendingIceCandidates = []
        this._lastIceCandidateTime = 0
        this._iceCandidatesProcessed = false
        this._statsInterval = null
        this._networkQuality = 'good'
        this._currentBitrate = RC_BANDWIDTH.START_BITRATE
        this.hostScreenWidth = 1920
        this.hostScreenHeight = 1080
        this.frameRate = 30
        this._pendingOffer = null
        this._restoreTimeout = null
        this._captureDisplayId = null
        this._dcOpened = false
        this._rectCache = null
        this._aspectWarned = false
        this._mapLogged = false
        this._controllerOfferSent = false   // 控制端本次会话是否已发过初始 Offer
        this._connectedOnce = false         // 当前 PeerConnection 是否成功连过（避免初始化阶段误触发 ICE 重启）
        this._restoreDelayTimer = null

        // ===== 媒体面双模式 =====
        // native：原 WebRTC P2P + DataChannel（内网生产，默认）
        // trtc  ：屏幕视频经 TRTC 基础音视频通道中转（公网生产），键鼠输入仍走 WSS
        // 取值只由服务端的配对消息下发，两端一定一致；客户端不能自行指定。
        this.mediaMode = 'native'
        this.sessionId = null               // 服务端签发的一次会话凭据（TRTC 房间号映射键）
        this.rtcConfig = null               // 服务端为本人签发的 TRTC 进房参数
        this.rcRtc = null                   // TRTC 媒体实例（动态 import 后创建）
        this._rcEpoch = 0                   // 异步进房回来时会话可能已结束，用它作废过期结果

        this.peerConfig = {
            iceServers: RC_ICE_SERVERS, iceTransportPolicy: 'all',
            bundlePolicy: 'max-bundle', rtcpMuxPolicy: 'require', iceCandidatePoolSize: 0
        }

        this.handleSocketMessage = this.handleSocketMessage.bind(this)
        this.handleDataChannelMessage = this.handleDataChannelMessage.bind(this)

        // 回调接口
        this.onConnected = null
        this.onDisconnected = null
        this.onControlRequest = null
        this.onControlAccepted = null
        this.onControlRejected = null
        this.onControlError = null
        this.onControlEnded = null
        this.onStatusChange = null
        this.onRemoteVideoReady = null
        this.onNetworkQualityChange = null
        this.onMediaModeChange = null
    }

    setVideoElement(videoEl) { this.remoteVideo = videoEl }
    setLocalPreviewElement(videoEl) { this.localPreview = videoEl }

    connectSocket(token) {
        if (this.socket && this.socket.readyState === WebSocket.OPEN) return
        this.connectionState = RC_ConnectionState.CONNECTING
        const protocol = location.protocol === 'http:' ? 'ws:' : 'wss:'
        const wsUrl = buildWsUrl(`${protocol}//${location.host}/wss/remote-control`, { token })
        this.socket = new WebSocket(wsUrl)
        attachHeartbeat(this.socket)

        this.socket.onopen = () => {
            this.connectionState = RC_ConnectionState.CONNECTED
            this.reconnectAttempts = 0
            this.log('信令连接已建立')
            this.startHeartbeat()
            this.onConnected && this.onConnected()
            this.onStatusChange && this.onStatusChange('connected')
        }

        this.socket.onmessage = (event) => {
            this._lastHeartbeatTime = Date.now()
            try {
                const msg = JSON.parse(event.data)
                if (msg.type === 'heartbeat') return
                this.handleSocketMessage(msg)
            } catch (e) {
                console.error('[远程控屏] 解析信令消息失败:', e)
            }
        }

        this.socket.onclose = () => {
            this.connectionState = RC_ConnectionState.DISCONNECTED
            this.stopHeartbeat()
            this.log('信令连接已关闭')
            this.onDisconnected && this.onDisconnected()
            this.onStatusChange && this.onStatusChange('disconnected')
            // 信令断了先释放被控端输入，避免重连期间鼠标/按键卡住
            if (this.role === 'host') this.releaseAllInput()
            if (this.isActive) {
                this.log('正在尝试重新连接...')
                this.scheduleReconnect(token)
            }
        }

        this.socket.onerror = (err) => {
            console.error('[远程控屏] 信令错误:', err)
        }
    }

    startHeartbeat() {
        this.stopHeartbeat()
        this._heartbeatInterval = setInterval(() => {
            if (this.socket && this.socket.readyState === WebSocket.OPEN) {
                this.socket.send(JSON.stringify({ type: 'keepalive' }))
                this._lastHeartbeatTime = Date.now()
                clearTimeout(this._heartbeatTimeout)
                this._heartbeatTimeout = setTimeout(() => {
                    if (Date.now() - this._lastHeartbeatTime > RC_CONFIG.HEARTBEAT_TIMEOUT) {
                        this.log('心跳超时，正在重连...')
                        if (this.socket) {
                            this.socket.close()
                        }
                    }
                }, RC_CONFIG.HEARTBEAT_TIMEOUT)
            }
        }, RC_CONFIG.HEARTBEAT_INTERVAL)
    }

    stopHeartbeat() {
        clearInterval(this._heartbeatInterval)
        clearTimeout(this._heartbeatTimeout)
        this._heartbeatInterval = null
        this._heartbeatTimeout = null
    }

    scheduleReconnect(token) {
        if (this.reconnectAttempts >= RC_CONFIG.MAX_RECONNECT_ATTEMPTS) {
            this.log('重连次数已达上限，停止重连')
            if (this.isActive) this.stopControl('重连失败')
            return
        }
        const delay = RC_CONFIG.RECONNECT_BASE_DELAY * Math.pow(2, this.reconnectAttempts)
        this.reconnectAttempts++
        this.log(`将在 ${(delay / 1000).toFixed(1)} 秒后重连 (第 ${this.reconnectAttempts} 次)`)
        clearTimeout(this._reconnectTimer)
        this._reconnectTimer = setTimeout(async () => {
            // 登录态已作废时不要再重连，否则会被服务端反复拒绝
            if (isSessionEnded()) {
                this.log('登录态已失效，停止重连')
                if (this.isActive) this.stopControl('登录态已失效')
                return
            }
            // accessToken 只在内存里，长时间控制后可能已过期：重连前先续期，避免“token 失效 → 重连失败”
            let freshToken = token
            try {
                const latest = await getValidAccessToken()
                if (latest) freshToken = latest
            } catch (e) { /* 续期失败：退回原 token */ }
            if (!freshToken) {
                this.log('无法获取有效登录凭证，停止重连')
                if (this.isActive) this.stopControl('登录态已失效')
                return
            }
            this.connectionState = RC_ConnectionState.RECONNECTING
            this.connectSocket(freshToken)
        }, delay)
    }

    cancelReconnect() {
        clearTimeout(this._reconnectTimer)
        this._reconnectTimer = null
        this.reconnectAttempts = 0
    }

    sendSignal(msg) {
        if (this.socket && this.socket.readyState === WebSocket.OPEN) {
            this.socket.send(JSON.stringify(msg))
        } else {
            console.warn('[远程控屏] 信令未连接，无法发送消息:', msg.type)
        }
    }

    handleSocketMessage(msg) {
        switch (msg.type) {
            case 'control_request':
                // sessionId 由服务端签发，被控端接受/拒绝时要原样带回
                this.onControlRequest && this.onControlRequest(msg.from, msg.sessionId || null)
                break
            case 'control_accepted':
                this.log('对方已接受控制请求')
                this.clearOfferTimeout()
                this.applySessionConfig(msg)
                this.onControlAccepted && this.onControlAccepted(msg.from, msg)
                break
            case 'control_start':
                // 被控端：配对完成，服务端统一下发媒体形态与本人进房参数
                if (this.role === 'host') this.handleControlStart(msg)
                break
            case 'control_input':
                // TRTC 形态下的键鼠输入：native 形态走 DataChannel，不会收到这个类型
                if (this.role === 'host' && this.sessionId &&
                    msg.sessionId === this.sessionId && msg.input) {
                    this.handleDataChannelMessage(msg.input)
                }
                break
            case 'control_rejected':
                this.log('对方已拒绝控制请求')
                this.clearOfferTimeout()
                this.onControlRejected && this.onControlRejected(msg.from)
                break
            case 'control_error':
                this.log('错误: ' + (msg.reason || '未知'))
                this.clearOfferTimeout()
                this.onControlError && this.onControlError(msg.reason)
                break
            case 'control_end':
                this.log('控制已结束: ' + (msg.reason || ''))
                this.isActive = false
                if (this.dataChannel) this.dataChannel.onmessage = null
                this.cancelReconnect()
                this.onControlEnded && this.onControlEnded(msg.reason)
                this.cleanup()
                break
            case 'offer':
                // TRTC 形态没有 SDP 协商，迟到的 offer 一律丢弃，避免污染状态机
                if (this.mediaMode === 'trtc') break
                if (this.role === 'host') {
                    this.handleOffer(msg)
                } else if (this.role === 'controller') {
                    this.handleRenegotiationOffer(msg)
                }
                break
            case 'answer':
                if (this.mediaMode === 'trtc') break
                if (this.role === 'controller') {
                    if (msg.screenWidth) this.hostScreenWidth = msg.screenWidth
                    if (msg.screenHeight) this.hostScreenHeight = msg.screenHeight
                    this.clearOfferTimeout()
                    this.handleAnswer(msg)
                }
                break
            case 'ice_candidate':
                if (this.mediaMode === 'trtc') break
                this.handleRemoteICE(msg)
                break
            case 'request_offer':
                if (this.mediaMode === 'trtc') break
                if (this.role === 'host' && this.peerConnection) {
                    this.handleOfferRequest()
                } else if (this.role === 'controller') {
                    // 被控端检测到连接异常时会请求控制端重新发起 Offer
                    this.handleHostRequestOffer()
                }
                break
            default:
                console.log('[远程控屏] 收到未知类型消息:', msg.type)
        }
    }

    /**
     * 应用服务端统一下发的会话参数。
     * mode 由服务端决定（两端必然一致），客户端不能自行切换；
     * native 时 ICE 服务器同样来自服务端，内网生产不依赖公网 STUN。
     */
    applySessionConfig(msg) {
        if (msg.sessionId) this.sessionId = msg.sessionId
        this.mediaMode = msg.mediaMode === 'trtc' ? 'trtc' : 'native'
        this.rtcConfig = msg.rtcConfig || null
        if (Array.isArray(msg.iceServers)) this.peerConfig.iceServers = msg.iceServers
        if (msg.screenWidth) this.hostScreenWidth = msg.screenWidth
        if (msg.screenHeight) this.hostScreenHeight = msg.screenHeight
        this._rectCache = null
        this.log('媒体通道: ' + (this.mediaMode === 'trtc'
            ? 'TRTC 基础音视频（公网中继）'
            : '内网 WebRTC P2P'))
        this.onMediaModeChange && this.onMediaModeChange(this.mediaMode)
    }

    /** 控制端：进 TRTC 房间拉被控端的屏幕流（SDK 只在 trtc 形态下按需加载） */
    async startTrtcController() {
        const config = this.rtcConfig
        if (!config || config.mode !== 'trtc') throw new Error('缺少 TRTC 进房参数')
        const myEpoch = ++this._rcEpoch
        const { createRcControllerRtc } = await import('../rtc-trtc/remoteControlRtc.js')
        if (myEpoch !== this._rcEpoch || !this.isActive) return

        const rtc = createRcControllerRtc()
        this.rcRtc = rtc
        await rtc.start({
            config,
            onVideoTrack: (track) => {
                if (myEpoch !== this._rcEpoch || !this.isActive || this.role !== 'controller') return
                const stream = new MediaStream([track])
                if (this.remoteVideo) {
                    this.remoteVideo.srcObject = stream
                    this.remoteVideo.style.display = 'block'
                }
                this._rectCache = null
                this.log('已接收远程屏幕流（TRTC）')
                this.onRemoteVideoReady && this.onRemoteVideoReady(stream)
            },
            onVideoGone: () => this.log('远端屏幕流已停止'),
            onStateChange: (state) => this.log('TRTC 状态: ' + state),
            onFatal: (err) => {
                if (myEpoch === this._rcEpoch && this.isActive) {
                    this.stopControl(err?.message || '媒体连接已断开')
                }
            },
            onError: (err) => this.log('TRTC 提示: ' + (err?.message || '')),
        })
        if (myEpoch !== this._rcEpoch || !this.isActive) return
        this.onStatusChange && this.onStatusChange('connected')
    }

    /** 被控端：把采集到的屏幕视频轨推给 TRTC（自定义采集，不用 SDK 的辅流屏幕分享） */
    async startTrtcHost() {
        const config = this.rtcConfig
        const track = this.localStream && this.localStream.getVideoTracks()[0]
        if (!config || config.mode !== 'trtc') throw new Error('缺少 TRTC 进房参数')
        if (!track) throw new Error('缺少屏幕视频轨')
        const myEpoch = ++this._rcEpoch
        const { createRcHostRtc } = await import('../rtc-trtc/remoteControlRtc.js')
        if (myEpoch !== this._rcEpoch || !this.isActive) return

        const rtc = createRcHostRtc()
        this.rcRtc = rtc
        // 用户在系统层停止共享时立即结束，避免对方对着定格画面继续操作
        track.addEventListener('ended', () => {
            if (myEpoch === this._rcEpoch && this.isActive) this.stopControl('屏幕共享已停止')
        }, { once: true })
        await rtc.start({
            config,
            videoTrack: track,
            screenWidth: this.hostScreenWidth,
            screenHeight: this.hostScreenHeight,
            frameRate: this.frameRate,
            onStateChange: (state) => this.log('TRTC 状态: ' + state),
            onFatal: (err) => {
                if (myEpoch === this._rcEpoch && this.isActive) {
                    this.stopControl(err?.message || '媒体连接已断开')
                }
            },
            onError: (err) => this.log('TRTC 提示: ' + (err?.message || '')),
        })
    }

    /** 被控端：配对完成后才知道该建哪种媒体链路 */
    async handleControlStart(msg) {
        if (!this.isActive || this.role !== 'host') return
        if (msg.sessionId && this.sessionId && msg.sessionId !== this.sessionId) return
        this.applySessionConfig(msg)
        if (this.mediaMode === 'trtc') {
            try {
                await this.startTrtcHost()
            } catch (err) {
                console.error('[远程控屏] 启动 TRTC 推流失败:', err)
                this.stopControl('连接建立失败')
            }
            return
        }
        // native：直到配对确认后才创建 PeerConnection，TRTC 形态不会留下无用的 PC。
        // offer 可能比 control_start 早到，createPeerConnection 内部会取出 _pendingOffer 补处理。
        this.createPeerConnection()
        this.peerConnection.ondatachannel = (event) => {
            this.dataChannel = event.channel
            this.setupDataChannel()
        }
        if (this.localStream) {
            this.localStream.getVideoTracks().forEach(track => {
                this.peerConnection.addTrack(track, this.localStream)
            })
        }
    }

    /**
     * 统一的控制输入出口。
     * native → WebRTC DataChannel；trtc → 项目自建 WSS 信令。
     * 键鼠事件绝不经过 TRTC 的自定义消息 / SEI 通道（不使用任何消息类增值能力）。
     */
    sendControlInput(msg) {
        if (!this.remoteUser) return
        if (this.mediaMode === 'trtc') {
            if (!this.sessionId) return
            this.sendSignal({
                type: 'control_input', target: this.remoteUser,
                sessionId: this.sessionId, input: msg
            })
            return
        }
        if (this.dataChannel && this.dataChannel.readyState === 'open') {
            try { this.dataChannel.send(JSON.stringify(msg)) } catch (e) {}
        }
    }

    async requestControl(targetUsername) {
        this.role = 'controller'
        this.remoteUser = targetUsername
        this._controllerOfferSent = false
        this._connectedOnce = false
        this._mapLogged = false
        // 新会话开始前复位上一轮的媒体面状态，等服务端在 control_accepted 里统一下发
        this._rcEpoch++
        this.mediaMode = 'native'
        this.sessionId = null
        this.rtcConfig = null
        this.peerConfig.iceServers = RC_ICE_SERVERS
        if (!this.socket || this.socket.readyState !== WebSocket.OPEN) {
            throw new Error('信令连接未建立')
        }
        this.sendSignal({ type: 'control_request', target: targetUsername })
        this.log('已发送控制请求给: ' + targetUsername)
    }

    async startControllerConnection() {
        // 一次会话只允许控制端发起一次初始 Offer（重复触发会导致双方各持一个 offer，glare）
        if (this._controllerOfferSent) {
            this.log('已发起过 Offer，忽略重复调用')
            return
        }
        this._controllerOfferSent = true
        if (this.mediaMode === 'trtc') {
            // 公网形态：不做 SDP 协商、不建 DataChannel，直接进 TRTC 房间拉流。
            // 控制输入改走 WSS（见 sendControlInput）。
            try {
                this.isActive = true
                await this.startTrtcController()
            } catch (err) {
                console.error('[远程控屏] 建立 TRTC 连接失败:', err)
                this.stopControl('连接建立失败: ' + (err?.message || ''))
            }
            return
        }
        try {
            this.createPeerConnection()
            this.dataChannel = this.peerConnection.createDataChannel('remote-control', { ordered: true })
            this.setupDataChannel()
            const offer = await this.peerConnection.createOffer({
                offerToReceiveVideo: true, offerToReceiveAudio: false
            })
            await this.peerConnection.setLocalDescription(offer)
            this.sendSignal({ type: 'offer', target: this.remoteUser, sdp: offer.sdp })
            this.isActive = true
            this.log('已发送 WebRTC Offer')
            this.startOfferTimeout()
        } catch (err) {
            console.error('[远程控屏] 创建连接失败:', err)
            this.stopControl('连接建立失败')
        }
    }

    startOfferTimeout() {
        this.clearOfferTimeout()
        this._offerTimeout = setTimeout(() => {
            if (this.isActive && this.role === 'controller' &&
                (!this.peerConnection || !this.peerConnection.currentRemoteDescription)) {
                this.log('Offer 超时，未收到对方响应')
                this.stopControl('连接超时')
            }
        }, RC_CONFIG.OFFER_TIMEOUT)
    }

    clearOfferTimeout() {
        clearTimeout(this._offerTimeout)
        this._offerTimeout = null
    }

    async handleRenegotiationOffer(msg) {
        if (!this.peerConnection) return
        // 只有 stable 状态才能接受新的远端 offer；否则说明还在协商中，直接忽略避免把状态机打乱
        if (this.peerConnection.signalingState !== 'stable') {
            this.log('忽略重协商 Offer（当前协商状态: ' + this.peerConnection.signalingState + '）')
            return
        }
        try {
            this.log('收到重协商 Offer')
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'offer', sdp: msg.sdp })
            )
            const answer = await this.peerConnection.createAnswer()
            await this.peerConnection.setLocalDescription(answer)
            this.sendSignal({ type: 'answer', target: this.remoteUser, sdp: answer.sdp })
            this.processPendingIceCandidates()
            this.log('已发送重协商 Answer')
        } catch (err) {
            console.error('[远程控屏] 处理重协商 Offer 失败:', err)
        }
    }

    /** 被控端请求重新协商：控制端在 stable 状态下补发一个 ICE 重启 Offer */
    async handleHostRequestOffer() {
        if (!this.isActive || this.role !== 'controller' || !this.peerConnection) return
        if (this.peerConnection.signalingState !== 'stable') {
            this.log('当前不在 stable 状态，忽略对方的重新协商请求')
            return
        }
        try {
            const offer = await this.peerConnection.createOffer({
                offerToReceiveVideo: true, offerToReceiveAudio: false, iceRestart: true
            })
            await this.peerConnection.setLocalDescription(offer)
            this.sendSignal({ type: 'offer', target: this.remoteUser, sdp: offer.sdp, iceRestart: true })
            this.startOfferTimeout()
            this.log('已按被控端请求重新发送 Offer')
        } catch (err) {
            console.error('[远程控屏] 重新协商失败:', err)
        }
    }

    async handleAnswer(msg) {
        if (!this.peerConnection) return
        // 只有“已发出本地 Offer、等待回应”时才接受 answer。
        // 重复/错序的 answer 在 stable 状态下会抛 InvalidStateError，并让画面永远建立不起来。
        if (this.peerConnection.signalingState !== 'have-local-offer' ||
            !this.peerConnection.localDescription ||
            this.peerConnection.localDescription.type !== 'offer') {
            this.log('忽略 Answer（当前协商状态: ' + this.peerConnection.signalingState + '）')
            return
        }
        try {
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'answer', sdp: msg.sdp })
            )
            // 早到的远端 ICE 候选可能在 answer 之前被缓存，这里补投一次
            this.processPendingIceCandidates()
            this.log('WebRTC 连接已建立')
        } catch (err) {
            console.error('[远程控屏] 处理 Answer 失败:', err)
        }
    }

    async acceptControl(controllerUsername, sessionId = null) {
        this.role = 'host'
        this.remoteUser = controllerUsername
        this.sessionId = sessionId
        this._rcEpoch++
        // 先把屏幕采集和 track 准备好，再回复 accepted：
        // 采集之后才知道真实屏幕尺寸，TRTC 形态没有 answer，尺寸必须随 response 带给控制端做坐标映射
        try {
            // 旧版服务端没有 sessionId，也不会发 control_start，沿用"立即建 PC 等 offer"的原流程
            if (!sessionId) {
                this.createPeerConnection()
                this.peerConnection.ondatachannel = (event) => {
                    this.dataChannel = event.channel
                    this.setupDataChannel()
                }
            }
            await this.startScreenCapture()
            if (!sessionId && this.localStream) {
                this.localStream.getVideoTracks().forEach(track => {
                    this.peerConnection.addTrack(track, this.localStream)
                })
            }
            this.isActive = true
            const response = {
                type: 'control_response', target: controllerUsername, accepted: true,
                screenWidth: this.hostScreenWidth, screenHeight: this.hostScreenHeight
            }
            if (sessionId) response.sessionId = sessionId
            this.sendSignal(response)
            this.log('已接受控制，等待连接...')
        } catch (err) {
            console.error('[远程控屏] 接受控制失败:', err)
            this.cleanupPeerConnection()
            const rejected = { type: 'control_response', target: controllerUsername, accepted: false }
            if (sessionId) rejected.sessionId = sessionId
            this.sendSignal(rejected)
        }
    }

    rejectControl(controllerUsername, sessionId = null) {
        const msg = { type: 'control_response', target: controllerUsername, accepted: false }
        if (sessionId) msg.sessionId = sessionId
        this.sendSignal(msg)
        this.log('已拒绝控制请求')
    }

    async handleOffer(msg) {
        if (!this.peerConnection) {
            this.log('收到 Offer 但连接未就绪，缓存等待...')
            this._pendingOffer = msg
            return
        }
        // 被控端只应答，不应在 have-local-offer/have-remote-offer 时再塞一个远端 offer
        if (this.peerConnection.signalingState !== 'stable') {
            this.log('忽略重复 Offer（当前协商状态: ' + this.peerConnection.signalingState + '）')
            return
        }
        try {
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'offer', sdp: msg.sdp })
            )
            const answer = await this.peerConnection.createAnswer()
            await this.peerConnection.setLocalDescription(answer)
            // 尺寸在 startScreenCapture 里已经查过并缓存，这里不再重复 IPC
            const screenWidth = this.hostScreenWidth || 1920
            const screenHeight = this.hostScreenHeight || 1080
            this.sendSignal({
                type: 'answer', target: this.remoteUser,
                sdp: answer.sdp, screenWidth, screenHeight
            })
            this.processPendingIceCandidates()
            this.log('已发送 Answer')
        } catch (err) {
            console.error('[远程控屏] 处理 Offer 失败:', err)
        }
    }

    async startScreenCapture() {
        try {
            let stream
            if (this.isElectron) {
                // 1) 拿主屏 displayId，用于按来源匹配正确的屏幕
                try {
                    const size = await window.electronAPI.rcGetScreenSize()
                    if (size && size.width && size.height) {
                        this._captureDisplayId = size.displayId || null
                        this.hostScreenWidth = size.physicalWidth || size.width
                        this.hostScreenHeight = size.physicalHeight || size.height
                    }
                } catch (e) { /* 保持默认值 */ }

                // 2) 坐标空间以“注入辅助进程”的物理度量为准：映射和 MoveCursor 用同一套数值，
                //    即使 DPI 感知切换失败也不会出现比例偏移
                try {
                    const info = await window.electronAPI.rcGetScreenInfo()
                    if (info && info.primaryWidth > 0 && info.primaryHeight > 0) {
                        this.hostScreenWidth = info.primaryWidth
                        this.hostScreenHeight = info.primaryHeight
                    }
                } catch (e) { /* 退回 Electron 的物理尺寸 */ }

                // 采集尺寸必须保持屏幕原始宽高比，否则 Chromium 会把画面居中塞进 16:9 的
                // maxWidth/maxHeight 里产生黑边，控制端映射就会“越靠边缘越偏”（中心对称缩放误差）
                const screenW = this.hostScreenWidth || 1920
                const screenH = this.hostScreenHeight || 1080
                const fitScale = Math.min(1, 1920 / screenW, 1080 / screenH)
                const targetW = Math.max(320, Math.round(screenW * fitScale))
                const targetH = Math.max(240, Math.round(screenH * fitScale))

                // 远程控屏只需要 source.id，不需要缩略图（0x0 可关闭缩略图生成，省 CPU/IPC）
                const sources = await window.electronAPI.getScreenSources({
                    types: ['screen'], thumbnailSize: { width: 0, height: 0 }
                })
                if (!sources || sources.length === 0) throw new Error('没有找到屏幕源')
                // 优先匹配主屏，避免 sources[0] 恰好是副屏导致整体坐标偏移
                let source = sources[0]
                if (this._captureDisplayId) {
                    const matched = sources.find(s => String(s.display_id) === String(this._captureDisplayId))
                    if (matched) source = matched
                }
                stream = await navigator.mediaDevices.getUserMedia({
                    audio: false,
                    video: {
                        mandatory: {
                            chromeMediaSource: 'desktop', chromeMediaSourceId: source.id,
                            minWidth: Math.min(1280, targetW), maxWidth: targetW,
                            minHeight: Math.min(720, targetH), maxHeight: targetH,
                            minFrameRate: this.frameRate, maxFrameRate: this.frameRate
                        }
                    }
                })
            } else {
                const screenW = this.hostScreenWidth || 1920
                const screenH = this.hostScreenHeight || 1080
                const fitScale = Math.min(1, 1920 / screenW, 1080 / screenH)
                stream = await navigator.mediaDevices.getDisplayMedia({
                    video: {
                        width: { ideal: Math.round(screenW * fitScale) },
                        height: { ideal: Math.round(screenH * fitScale) },
                        frameRate: { ideal: this.frameRate },
                        displaySurface: 'monitor'
                    },
                    audio: false
                })
                stream.getVideoTracks()[0].addEventListener('ended', () => {
                    this.stopControl('屏幕共享已停止')
                })
            }
            this.localStream = stream
            if (this.localPreview) {
                this.localPreview.srcObject = stream
                this.localPreview.style.display = 'block'
            }
            const videoTrack = stream.getVideoTracks()[0]
            // 注意：不要再用 applyConstraints 强行要 1920x1080。
            // 在 16:10 / 21:9 屏幕上这样做会让采集帧变成 16:9 + 左右/上下黑边，
            // 控制端按整帧映射就会得到“越离中心越偏”的缩放误差。
            const settings = (videoTrack && videoTrack.getSettings) ? videoTrack.getSettings() : {}
            this.log('屏幕捕获已启动: ' + (settings.width || '?') + 'x' + (settings.height || '?'))
        } catch (err) {
            console.error('[远程控屏] 屏幕捕获失败:', err)
            throw new Error('屏幕捕获失败: ' + err.message)
        }
    }

    createPeerConnection() {
        if (this.peerConnection) this.peerConnection.close()
        this.peerConnection = new RTCPeerConnection(this.peerConfig)
        this._pendingIceCandidates = []
        this._iceCandidatesProcessed = false
        this._connectedOnce = false
        clearTimeout(this._restoreDelayTimer)
        this._restoreDelayTimer = null

        if (this._pendingOffer) {
            const offer = this._pendingOffer
            this._pendingOffer = null
            this.handleOffer(offer)
        }

        this.peerConnection.onicecandidate = (event) => {
            if (event.candidate) {
                const now = Date.now()
                if (now - this._lastIceCandidateTime > RC_CONFIG.ICE_CANDIDATE_INTERVAL) {
                    this._lastIceCandidateTime = now
                    this.sendSignal({ type: 'ice_candidate', target: this.remoteUser, candidate: event.candidate.toJSON() })
                }
            }
        }

        // 关键：被控端不主动发起协商。
        // addTrack 会触发 negotiationneeded，若这里再发一个 host offer，
        // 控制端的同时 offer 会形成 glare，最终表现为重复/错序 answer（InvalidStateError）或黑屏。
        // 本模块的所有 offer 都由控制端发起（初次连接、ICE 重启都一样）。
        this.peerConnection.onnegotiationneeded = null

        this.peerConnection.onconnectionstatechange = () => {
            const state = this.peerConnection.connectionState
            this.log('WebRTC 状态: ' + state)
            switch (state) {
                case 'connected':
                    this._connectedOnce = true
                    this.clearOfferTimeout()
                    clearTimeout(this._restoreTimeout)
                    this._restoreTimeout = null
                    clearTimeout(this._restoreDelayTimer)
                    this._restoreDelayTimer = null
                    this.startNetworkMonitoring()
                    break
                case 'failed':
                    this.log('WebRTC 连接失败，尝试恢复...')
                    this.stopNetworkMonitoring()
                    // 首次协商还没连上时不做 ICE 重启：那会再发一个 Offer，
                    // 与正在等待的 Answer 错序，造成重复/错序 answer 或黑屏
                    if (this._connectedOnce) this.tryRestoreConnection()
                    break
                case 'disconnected':
                    this.log('WebRTC 连接断开，尝试恢复...')
                    this.stopNetworkMonitoring()
                    if (this._connectedOnce) {
                        // 短暂抖动先等 2s，避免和正在进行的协商抢状态机
                        clearTimeout(this._restoreDelayTimer)
                        this._restoreDelayTimer = setTimeout(() => {
                            this._restoreDelayTimer = null
                            this.tryRestoreConnection()
                        }, 2000)
                    }
                    break
                case 'closed':
                    this.stopNetworkMonitoring()
                    break
            }
        }

        this.peerConnection.oniceconnectionstatechange = () => {
            this.log('ICE 状态: ' + this.peerConnection.iceConnectionState)
            if (this.peerConnection.iceConnectionState === 'failed' && this._connectedOnce) {
                this.tryRestoreConnection()
            }
        }

        this.peerConnection.ontrack = (event) => {
            if (this.role === 'controller' && event.streams[0]) {
                if (this.remoteVideo) {
                    this.remoteVideo.srcObject = event.streams[0]
                    this.remoteVideo.style.display = 'block'
                }
                this.log('已接收远程屏幕流')
                this.processPendingIceCandidates()
                this.onRemoteVideoReady && this.onRemoteVideoReady(event.streams[0])
            }
        }

        this.peerConnection.onicegatheringstatechange = () => {
            if (this.peerConnection.iceGatheringState === 'complete') {
                this._iceCandidatesProcessed = true
            }
        }
    }

    processPendingIceCandidates() {
        if (!this.peerConnection) return
        const candidates = this._pendingIceCandidates.splice(0)
        candidates.forEach(candidate => {
            try { this.peerConnection.addIceCandidate(new RTCIceCandidate(candidate)) } catch (e) {}
        })
    }

    async tryRestoreConnection() {
        // TRTC 形态没有 PeerConnection，断线恢复由 SDK 自己处理；彻底断开走 onFatal 结束会话
        if (this.mediaMode === 'trtc') return
        if (!this.isActive || this.connectionState === RC_ConnectionState.RECONNECTING) return
        if (!this._connectedOnce) return
        if (!this.peerConnection || this.peerConnection.signalingState !== 'stable') {
            this.log('当前不在 stable 状态，暂不发起 ICE 重启')
            return
        }
        this.log('正在尝试恢复 WebRTC 连接...')
        if (this.role === 'controller') {
            try {
                const offer = await this.peerConnection.createOffer({
                    offerToReceiveVideo: true, offerToReceiveAudio: false, iceRestart: true
                })
                await this.peerConnection.setLocalDescription(offer)
                this.sendSignal({ type: 'offer', target: this.remoteUser, sdp: offer.sdp, iceRestart: true })
                this.log('已发送 ICE 重启 Offer')
            } catch (err) {
                console.error('[远程控屏] 恢复连接失败:', err)
                this.stopControl('连接恢复失败')
            }
        } else if (this.role === 'host') {
            this.sendSignal({ type: 'request_offer', target: this.remoteUser })
            this.log('已请求控制端重新发起连接')
        }
        // 恢复超时兜底：否则一旦控制端消失（丢信令/断网），被控端会永远停在 isActive=true，
        // 既不释放输入也不结束会话
        clearTimeout(this._restoreTimeout)
        this._restoreTimeout = setTimeout(() => {
            if (!this.isActive || !this.peerConnection) return
            if (this.peerConnection.connectionState === 'connected') return
            this.log('连接恢复超时，结束控制')
            this.stopControl('连接恢复超时')
        }, 20000)
    }

    startNetworkMonitoring() {
        this.stopNetworkMonitoring()
        this._statsInterval = setInterval(() => this.monitorNetworkQuality(), RC_CONFIG.STATS_INTERVAL)
    }

    stopNetworkMonitoring() {
        clearInterval(this._statsInterval)
        this._statsInterval = null
    }

    async monitorNetworkQuality() {
        if (!this.peerConnection || !this.isActive) return
        try {
            const stats = await this.peerConnection.getStats()
            let totalPacketsLost = 0, totalPacketsSent = 0, maxRtt = 0, availableBitrate = 0
            stats.forEach(report => {
                if (report.type === 'outbound-rtp' && report.kind === 'video') {
                    totalPacketsLost += report.packetsLost || 0
                    totalPacketsSent += report.packetsSent || 0
                }
                if (report.type === 'remote-inbound-rtp' && report.kind === 'video') {
                    maxRtt = Math.max(maxRtt, report.roundTripTime || 0)
                }
                if (report.type === 'candidate-pair' && report.nominated) {
                    availableBitrate = Math.max(availableBitrate, report.availableOutgoingBitrate || 0)
                }
            })
            const lossRate = totalPacketsSent > 0 ? totalPacketsLost / totalPacketsSent : 0
            const rttMs = maxRtt * 1000
            let newQuality = 'good'
            if (lossRate > RC_BANDWIDTH.LOSS_THRESHOLD_POOR || rttMs > RC_BANDWIDTH.RTT_THRESHOLD_POOR) {
                newQuality = 'poor'
            } else if (lossRate > RC_BANDWIDTH.LOSS_THRESHOLD_AVERAGE || rttMs > RC_BANDWIDTH.RTT_THRESHOLD_AVERAGE) {
                newQuality = 'average'
            }
            if (newQuality !== this._networkQuality) {
                this._networkQuality = newQuality
                this.onNetworkQualityChange && this.onNetworkQualityChange(newQuality)
            }
            this.adaptBitrate(lossRate, rttMs, availableBitrate)
        } catch (err) {
            console.error('[远程控屏] 网络质量监测失败:', err)
        }
    }

    adaptBitrate(lossRate, rttMs, availableBitrate) {
        if (this.role !== 'host') return
        if (!this.peerConnection) return
        let newBitrate = this._currentBitrate
        if (lossRate > RC_BANDWIDTH.LOSS_THRESHOLD_POOR) {
            newBitrate = Math.max(RC_BANDWIDTH.MIN_BITRATE, this._currentBitrate * 0.7)
        } else if (lossRate > RC_BANDWIDTH.LOSS_THRESHOLD_AVERAGE || rttMs > RC_BANDWIDTH.RTT_THRESHOLD_AVERAGE) {
            newBitrate = Math.max(RC_BANDWIDTH.MIN_BITRATE, this._currentBitrate * 0.85)
        } else if (lossRate < 0.02 && rttMs < 100) {
            newBitrate = Math.min(RC_BANDWIDTH.MAX_BITRATE, this._currentBitrate * 1.1)
        }
        newBitrate = Math.max(RC_BANDWIDTH.MIN_BITRATE, Math.min(RC_BANDWIDTH.MAX_BITRATE, newBitrate))
        if (newBitrate !== this._currentBitrate) {
            this._currentBitrate = newBitrate
            const senders = this.peerConnection.getSenders()
            senders.forEach(sender => {
                if (sender.track && sender.track.kind === 'video') {
                    try {
                        const params = sender.getParameters()
                        if (!params || !params.encodings || params.encodings.length === 0) {
                            params.encodings = [{}]
                        }
                        params.encodings[0].maxBitrate = newBitrate
                        sender.setParameters(params).catch(() => {})
                    } catch (e) {}
                }
            })
            this.log(`码率调整: ${Math.round(newBitrate / 1000)}kbps`)
        }
    }

    async handleOfferRequest() {
        if (!this.peerConnection || this.role !== 'host') return
        try {
            this.cleanupPeerConnection()
            this.createPeerConnection()
            if (this.localStream) {
                this.localStream.getVideoTracks().forEach(track => {
                    this.peerConnection.addTrack(track, this.localStream)
                })
            }
            this.peerConnection.ondatachannel = (event) => {
                this.dataChannel = event.channel
                this.setupDataChannel()
            }
        } catch (err) {
            console.error('[远程控屏] 处理重连请求失败:', err)
        }
    }

    setupDataChannel() {
        if (!this.dataChannel) return
        this.dataChannel.onopen = () => {
            this._dcOpened = true
            this.log('控制通道已建立')
        }
        this.dataChannel.onclose = () => {
            this.log('控制通道已关闭')
            // 通道异常关闭：先释放被控端输入，再结束会话（主动 cleanup 时会先置空 onclose）
            if (this._dcOpened) {
                this._dcOpened = false
                this.releaseAllInput()
                if (this.isActive) this.stopControl('控制通道已关闭')
            }
        }
        this.dataChannel.onmessage = (event) => {
            try { this.handleDataChannelMessage(JSON.parse(event.data)) } catch (e) {}
        }
    }

    async handleRemoteICE(msg) {
        if (!this.peerConnection) return
        if (!this.peerConnection.currentRemoteDescription) {
            if (this._pendingIceCandidates.length < RC_CONFIG.MAX_ICE_CANDIDATES) {
                this._pendingIceCandidates.push(msg.candidate)
            }
            return
        }
        try { await this.peerConnection.addIceCandidate(new RTCIceCandidate(msg.candidate)) } catch (err) {}
    }

    handleDataChannelMessage(msg) {
        if (this.role !== 'host' || !this.isElectron || !this.isActive) {
            if (msg && msg.type) rcHostMetrics.inactiveDropped++ // RC-METRICS
            return
        }
        if (msg && msg.type) rcHostMetrics.received[msg.type] = (rcHostMetrics.received[msg.type] || 0) + 1 // RC-METRICS
        const api = window.electronAPI
        const call = (fn, ...args) => {
            if (typeof fn !== 'function') return
            const start = performance.now() // RC-METRICS
            try {
                const p = fn(...args)
                if (p && typeof p.catch === 'function') p.catch(() => {})
            } catch (e) { /* ignore */ }
            // RC-METRICS-START
            const cost = performance.now() - start
            rcHostMetrics.ipcTotalMs += cost
            if (cost > rcHostMetrics.ipcMaxMs) rcHostMetrics.ipcMaxMs = cost
            // RC-METRICS-END
        }
        switch (msg.type) {
            case 'mouse_move': call(api.rcMouseMove, msg.x, msg.y); break
            case 'mouse_down': call(api.rcMouseDown, msg.button || 'left'); break
            case 'mouse_up': call(api.rcMouseUp, msg.button || 'left'); break
            case 'mouse_click': call(api.rcMouseClick, msg.button || 'left', msg.double || false); break
            case 'mouse_scroll': call(api.rcMouseScroll, msg.deltaY || 0, msg.deltaX || 0, msg.deltaMode || 0); break
            case 'key_down': call(api.rcKeyDown, this.resolveKeyVk(msg)); break
            case 'key_up': call(api.rcKeyUp, this.resolveKeyVk(msg)); break
            case 'key_tap': call(api.rcKeyTap, this.resolveKeyVk(msg), msg.modifier || null); break
            case 'type_text': call(api.rcTypeText, msg.text); break
            case 'release_all': this.releaseAllInput(); break
        }
    }

    mapKey(key) {
        if (typeof key !== 'string') return null
        const keyMap = {
            'ArrowUp': 'up', 'ArrowDown': 'down',
            'ArrowLeft': 'left', 'ArrowRight': 'right',
            ' ': 'space', 'Enter': 'enter', 'Escape': 'escape', 'Tab': 'tab',
            'Backspace': 'backspace', 'Delete': 'delete',
            'Insert': 'insert', 'Home': 'home', 'End': 'end',
            'PageUp': 'pageup', 'PageDown': 'pagedown',
            'Shift': 'shift', 'Control': 'control', 'Alt': 'alt',
            'Meta': 'meta', 'OS': 'meta', 'Win': 'win',
            'CapsLock': 'capslock',
            'F1': 'f1', 'F2': 'f2', 'F3': 'f3', 'F4': 'f4',
            'F5': 'f5', 'F6': 'f6', 'F7': 'f7', 'F8': 'f8',
            'F9': 'f9', 'F10': 'f10', 'F11': 'f11', 'F12': 'f12'
        }
        return keyMap[key] || key.toLowerCase()
    }

    /** 优先用物理键 code 映射 VK；不支持时回退到 key 名称 */
    resolveKeyVk(msg) {
        if (!msg) return null
        if (msg.code && CODE_VK_MAP[msg.code] != null) return CODE_VK_MAP[msg.code]
        return this.mapKey(msg.key)
    }

    /** 布局变化（resize/全屏/视频元数据）后调用，避免用旧的显示矩形做映射 */
    invalidateVideoRect() {
        this._rectCache = null
    }

    /**
     * 计算被控端“真实屏幕内容”在页面里的显示矩形（带 300ms 缓存）。
     *
     * 分两步：
     * 1. object-fit: contain 之后，采集帧（video.videoWidth/Height）在 <video> 元素里的显示矩形；
     * 2. 如果采集帧宽高比与屏幕宽高比不一致（Chromium 把画面居中塞进固定 16:9 帧会产生黑边），
     *    再按屏幕宽高比扣掉帧内部的黑边，得到真正对应屏幕内容的那块矩形。
     *
     * 少了第 2 步就会出现“鼠标越离画面中心越偏、越靠中心越准”的中心对称缩放误差。
     */
    getVideoDisplayRect(videoEl) {
        const video = videoEl || this.remoteVideo
        if (!video) return { left: 0, top: 0, width: 0, height: 0 }
        const now = (typeof performance !== 'undefined' ? performance.now() : Date.now())
        const cache = this._rectCache
        if (cache && cache.video === video && now - cache.at < 300 &&
            cache.vw === video.videoWidth && cache.vh === video.videoHeight) {
            return cache.rect
        }
        const rect = video.getBoundingClientRect()
        if (rect.width <= 0 || rect.height <= 0) {
            return { left: 0, top: 0, width: 0, height: 0 }
        }
        const vw = video.videoWidth
        const vh = video.videoHeight
        const screenRatio = this.hostScreenWidth / this.hostScreenHeight
        const frameRatio = (vw > 0 && vh > 0) ? vw / vh : screenRatio

        // 第 1 步：object-fit: contain
        const containerRatio = rect.width / rect.height
        let frameWidth, frameHeight, frameX, frameY
        if (frameRatio > containerRatio) {
            frameWidth = rect.width
            frameHeight = frameWidth / frameRatio
            frameX = 0
            frameY = (rect.height - frameHeight) / 2
        } else {
            frameHeight = rect.height
            frameWidth = frameHeight * frameRatio
            frameX = (rect.width - frameWidth) / 2
            frameY = 0
        }

        // 第 2 步：采集帧内部的黑边（帧比例 != 屏幕比例时，内容按比例居中）
        let contentWidth = frameWidth
        let contentHeight = frameHeight
        let contentX = 0
        let contentY = 0
        if (frameRatio > screenRatio) {
            // 帧比屏幕更宽：左右黑边
            contentWidth = frameHeight * screenRatio
            contentX = (frameWidth - contentWidth) / 2
        } else if (frameRatio < screenRatio) {
            // 帧比屏幕更高：上下黑边
            contentHeight = frameWidth / screenRatio
            contentY = (frameHeight - contentHeight) / 2
        }

        const displayRect = {
            left: rect.left + frameX + contentX,
            top: rect.top + frameY + contentY,
            width: contentWidth,
            height: contentHeight
        }

        if (Math.abs(frameRatio - screenRatio) > 0.001 && !this._aspectWarned) {
            this._aspectWarned = true
            this.log('采集帧比例(' + frameRatio.toFixed(3) + ')与屏幕比例(' + screenRatio.toFixed(3) +
                ')不一致，已按内容区映射（建议检查采集约束）')
        }

        this._rectCache = {
            video, at: now,
            vw: video.videoWidth, vh: video.videoHeight,
            rect: displayRect
        }
        return displayRect
    }

    /**
     * 视口坐标 -> 被控端屏幕坐标
     * 返回 { x, y, inside }；inside=false 表示点在黑边/画面之外，调用方应丢弃该事件
     */
    mapToScreen(clientX, clientY, videoEl) {
        const displayRect = this.getVideoDisplayRect(videoEl)
        if (displayRect.width <= 0 || displayRect.height <= 0) return null
        if (!this._mapLogged) {
            this._mapLogged = true
            this.log('坐标映射: 画面内容 ' + Math.round(displayRect.width) + 'x' + Math.round(displayRect.height) +
                ' → 屏幕 ' + this.hostScreenWidth + 'x' + this.hostScreenHeight +
                (Math.abs((displayRect.width / displayRect.height) - (this.hostScreenWidth / this.hostScreenHeight)) > 0.001
                    ? '（宽高比不一致，已按内容区映射）' : ''))
        }
        const inside = clientX >= displayRect.left && clientX <= displayRect.left + displayRect.width &&
                       clientY >= displayRect.top && clientY <= displayRect.top + displayRect.height
        const scaleX = this.hostScreenWidth / displayRect.width
        const scaleY = this.hostScreenHeight / displayRect.height
        const x = Math.round((clientX - displayRect.left) * scaleX)
        const y = Math.round((clientY - displayRect.top) * scaleY)
        return {
            x: Math.max(0, Math.min(x, this.hostScreenWidth)),
            y: Math.max(0, Math.min(y, this.hostScreenHeight)),
            inside
        }
    }

    /** 供 Vue 组件复用坐标换算（原先调用的是不存在的方法，这里补齐） */
    getControlEventHelpers() {
        return {
            getVideoDisplayRect: (videoEl) => this.getVideoDisplayRect(videoEl),
            mapToScreen: (clientX, clientY, videoEl) => this.mapToScreen(clientX, clientY, videoEl)
        }
    }

    /** 释放被控端所有按下的按键与鼠标按钮 */
    releaseAllInput() {
        if (!this.isElectron || !window.electronAPI) return
        const api = window.electronAPI
        try {
            if (typeof api.rcReleaseAll === 'function') {
                const p = api.rcReleaseAll()
                if (p && typeof p.catch === 'function') p.catch(() => {})
                return
            }
            ;['left', 'right', 'middle'].forEach(button => {
                const p = api.rcMouseUp(button)
                if (p && typeof p.catch === 'function') p.catch(() => {})
            })
        } catch (e) { /* ignore */ }
    }

    /** 控制端：结束前通知被控端释放所有按下的键与鼠标按钮（两种形态都走统一入口） */
    sendReleaseAll() {
        this.sendControlInput({ type: 'release_all' })
    }

    stopControl(reason) {
        if (!this.isActive) return
        // 控制端：先让被控端释放按下的键/按钮，再关通道
        if (this.role === 'controller') this.sendReleaseAll()
        this.isActive = false
        if (this.dataChannel) this.dataChannel.onmessage = null
        this.cancelReconnect()
        this.clearOfferTimeout()
        clearTimeout(this._restoreTimeout)
        this._restoreTimeout = null
        this.stopHeartbeat()
        this.stopNetworkMonitoring()
        const endMsg = { type: 'control_end', reason: reason || '' }
        if (this.sessionId) endMsg.sessionId = this.sessionId
        this.sendSignal(endMsg)
        this.log('已停止: ' + (reason || ''))
        this.onControlEnded && this.onControlEnded(reason)
        this.cleanup()
    }

    cleanupPeerConnection() {
        if (this.dataChannel) {
            this.dataChannel.onopen = null
            this.dataChannel.onclose = null
            this.dataChannel.onmessage = null
            this.dataChannel.close()
            this.dataChannel = null
        }
        if (this.peerConnection) {
            this.peerConnection.onicecandidate = null
            this.peerConnection.ontrack = null
            this.peerConnection.onconnectionstatechange = null
            this.peerConnection.ondatachannel = null
            this.peerConnection.oniceconnectionstatechange = null
            this.peerConnection.onicegatheringstatechange = null
            this.peerConnection.onnegotiationneeded = null
            this.peerConnection.close()
            this.peerConnection = null
        }
        this._pendingIceCandidates = []
        this._iceCandidatesProcessed = false
        this._dcOpened = false
        this._connectedOnce = false
        clearTimeout(this._restoreDelayTimer)
        this._restoreDelayTimer = null
    }

    cleanup() {
        this.cleanupPeerConnection()
        // 作废所有还在进行的异步进房与回调，避免会话结束后才把 TRTC 房间建起来（孤儿在房）
        this._rcEpoch++
        if (this.rcRtc) {
            const rtc = this.rcRtc
            this.rcRtc = null
            Promise.resolve(rtc.leave()).catch(() => {})
        }
        if (this.localStream) {
            this.localStream.getTracks().forEach(t => t.stop())
            this.localStream = null
        }
        this._pendingOffer = null
        this._rectCache = null
        this._aspectWarned = false
        this._mapLogged = false
        this._controllerOfferSent = false
        clearTimeout(this._restoreTimeout)
        this._restoreTimeout = null
        clearTimeout(this._restoreDelayTimer)
        this._restoreDelayTimer = null
        // 只有被控端注入过本地输入，才有必要释放
        if (this.role === 'host') this.releaseAllInput()
        if (this.remoteVideo) {
            this.remoteVideo.srcObject = null
            this.remoteVideo.style.display = 'none'
        }
        if (this.localPreview) {
            this.localPreview.srcObject = null
            this.localPreview.style.display = 'none'
        }
        this.role = null
        this.remoteUser = null
        this.mediaMode = 'native'
        this.sessionId = null
        this.rtcConfig = null
        this.peerConfig.iceServers = RC_ICE_SERVERS
    }

    disconnect() {
        // 页面卸载时不等待 leave() 的异步退房，直接把退出信令尽量发出去
        if (this.rcRtc) {
            try { this.rcRtc.leaveOnUnload() } catch (e) { /* ignore */ }
        }
        this.stopControl('主动断开')
        if (this.socket) {
            this.socket.onclose = null
            this.socket.close()
            this.socket = null
        }
    }

    log(msg) {
        console.log('[远程控屏] ' + msg)
        if (this.onLog) this.onLog(msg)
    }
}