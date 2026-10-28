import { attachHeartbeat } from '../utils/wsHeartbeat'
import { buildWsUrl } from './common/ws-url.js'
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

const RC_BANDWIDTH = {
    MIN_BITRATE: 500 * 1024, START_BITRATE: 2000 * 1024, MAX_BITRATE: 10000 * 1024,
    LOSS_THRESHOLD_POOR: 0.1, LOSS_THRESHOLD_AVERAGE: 0.05,
    RTT_THRESHOLD_POOR: 300, RTT_THRESHOLD_AVERAGE: 150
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
        this._eventsBound = false
        this.hostScreenWidth = 1920
        this.hostScreenHeight = 1080
        this.frameRate = 30
        this._pendingOffer = null
        this._keyDown = null
        this._keyUp = null
        this._blur = null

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
        this._reconnectTimer = setTimeout(() => {
            this.connectionState = RC_ConnectionState.RECONNECTING
            this.connectSocket(token)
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
                this.onControlRequest && this.onControlRequest(msg.from)
                break
            case 'control_accepted':
                this.log('对方已接受控制请求')
                this.clearOfferTimeout()
                this.onControlAccepted && this.onControlAccepted(msg.from)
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
                if (this.role === 'host') {
                    this.handleOffer(msg)
                } else if (this.role === 'controller') {
                    this.handleRenegotiationOffer(msg)
                }
                break
            case 'answer':
                if (this.role === 'controller') {
                    if (msg.screenWidth) this.hostScreenWidth = msg.screenWidth
                    if (msg.screenHeight) this.hostScreenHeight = msg.screenHeight
                    this.clearOfferTimeout()
                    this.handleAnswer(msg)
                }
                break
            case 'ice_candidate':
                this.handleRemoteICE(msg)
                break
            case 'request_offer':
                if (this.role === 'host' && this.peerConnection) {
                    this.handleOfferRequest()
                }
                break
            default:
                console.log('[远程控屏] 收到未知类型消息:', msg.type)
        }
    }

    async requestControl(targetUsername) {
        this.role = 'controller'
        this.remoteUser = targetUsername
        if (!this.socket || this.socket.readyState !== WebSocket.OPEN) {
            throw new Error('信令连接未建立')
        }
        this.sendSignal({ type: 'control_request', target: targetUsername })
        this.log('已发送控制请求给: ' + targetUsername)
    }

    async startControllerConnection() {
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
        try {
            this.log('收到重协商 Offer')
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'offer', sdp: msg.sdp })
            )
            const answer = await this.peerConnection.createAnswer()
            await this.peerConnection.setLocalDescription(answer)
            this.sendSignal({ type: 'answer', target: this.remoteUser, sdp: answer.sdp })
            this.log('已发送重协商 Answer')
        } catch (err) {
            console.error('[远程控屏] 处理重协商 Offer 失败:', err)
        }
    }

    async handleAnswer(msg) {
        if (!this.peerConnection) return
        try {
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'answer', sdp: msg.sdp })
            )
            this.log('WebRTC 连接已建立')
        } catch (err) {
            console.error('[远程控屏] 处理 Answer 失败:', err)
        }
    }

    async acceptControl(controllerUsername) {
        this.role = 'host'
        this.remoteUser = controllerUsername
        this.sendSignal({ type: 'control_response', target: controllerUsername, accepted: true })
        try {
            this.createPeerConnection()
            this.peerConnection.ondatachannel = (event) => {
                this.dataChannel = event.channel
                this.setupDataChannel()
            }
            await this.startScreenCapture()
            if (this.localStream) {
                this.localStream.getVideoTracks().forEach(track => {
                    this.peerConnection.addTrack(track, this.localStream)
                })
            }
            this.isActive = true
            this.log('已接受控制，等待连接...')
        } catch (err) {
            console.error('[远程控屏] 接受控制失败:', err)
            this.cleanupPeerConnection()
            this.sendSignal({ type: 'control_response', target: controllerUsername, accepted: false })
        }
    }

    rejectControl(controllerUsername) {
        this.sendSignal({ type: 'control_response', target: controllerUsername, accepted: false })
        this.log('已拒绝控制请求')
    }

    async handleOffer(msg) {
        if (!this.peerConnection) {
            this.log('收到 Offer 但连接未就绪，缓存等待...')
            this._pendingOffer = msg
            return
        }
        try {
            await this.peerConnection.setRemoteDescription(
                new RTCSessionDescription({ type: 'offer', sdp: msg.sdp })
            )
            const answer = await this.peerConnection.createAnswer()
            await this.peerConnection.setLocalDescription(answer)
            let screenWidth = 1920, screenHeight = 1080
            if (this.isElectron) {
                try {
                    const size = await window.electronAPI.rcGetScreenSize()
                    screenWidth = size.width
                    screenHeight = size.height
                } catch (e) {}
            }
            this.sendSignal({
                type: 'answer', target: this.remoteUser,
                sdp: answer.sdp, screenWidth, screenHeight
            })
            this.log('已发送 Answer')
        } catch (err) {
            console.error('[远程控屏] 处理 Offer 失败:', err)
        }
    }

    async startScreenCapture() {
        try {
            let stream
            if (this.isElectron) {
                const sources = await window.electronAPI.getScreenSources({
                    types: ['screen'], thumbnailSize: { width: 1920, height: 1080 }
                })
                if (!sources || sources.length === 0) throw new Error('没有找到屏幕源')
                stream = await navigator.mediaDevices.getUserMedia({
                    audio: false,
                    video: {
                        mandatory: {
                            chromeMediaSource: 'desktop', chromeMediaSourceId: sources[0].id,
                            minWidth: 1280, maxWidth: 1920, minHeight: 720, maxHeight: 1080,
                            minFrameRate: this.frameRate, maxFrameRate: this.frameRate
                        }
                    }
                })
            } else {
                stream = await navigator.mediaDevices.getDisplayMedia({
                    video: { width: { ideal: 1920 }, height: { ideal: 1080 }, frameRate: { ideal: this.frameRate }, displaySurface: 'monitor' },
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
            await videoTrack.applyConstraints({
                width: { ideal: 1920, min: 1280, max: 1920 },
                height: { ideal: 1080, min: 720, max: 1080 },
                frameRate: { ideal: this.frameRate, min: 15, max: this.frameRate }
            })
            this.log('屏幕捕获已启动')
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

        this.peerConnection.onnegotiationneeded = async () => {
            if (this.role !== 'host') return
            if (!this.peerConnection) return
            try {
                this.log('触发重协商...')
                const offer = await this.peerConnection.createOffer()
                await this.peerConnection.setLocalDescription(offer)
                this.sendSignal({ type: 'offer', target: this.remoteUser, sdp: offer.sdp })
                this.log('已发送重协商 Offer')
            } catch (err) {
                console.error('[远程控屏] 重协商失败:', err)
            }
        }

        this.peerConnection.onconnectionstatechange = () => {
            const state = this.peerConnection.connectionState
            this.log('WebRTC 状态: ' + state)
            switch (state) {
                case 'connected':
                    this.clearOfferTimeout()
                    this.startNetworkMonitoring()
                    break
                case 'failed':
                    this.log('WebRTC 连接失败，尝试恢复...')
                    this.stopNetworkMonitoring()
                    this.tryRestoreConnection()
                    break
                case 'disconnected':
                    this.log('WebRTC 连接断开，尝试恢复...')
                    this.stopNetworkMonitoring()
                    this.tryRestoreConnection()
                    break
                case 'closed':
                    this.stopNetworkMonitoring()
                    break
            }
        }

        this.peerConnection.oniceconnectionstatechange = () => {
            this.log('ICE 状态: ' + this.peerConnection.iceConnectionState)
            if (this.peerConnection.iceConnectionState === 'failed') {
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
                this.bindControlEvents()
                this.onRemoteVideoReady && this.onRemoteVideoReady()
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
        if (!this.isActive || this.connectionState === RC_ConnectionState.RECONNECTING) return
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
        this.dataChannel.onopen = () => this.log('控制通道已建立')
        this.dataChannel.onclose = () => this.log('控制通道已关闭')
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
        if (this.role !== 'host' || !this.isElectron || !this.isActive) return
        const api = window.electronAPI
        switch (msg.type) {
            case 'mouse_move': api.rcMouseMove(msg.x, msg.y); break
            case 'mouse_down': api.rcMouseDown(msg.button || 'left'); break
            case 'mouse_up': api.rcMouseUp(msg.button || 'left'); break
            case 'mouse_click': api.rcMouseClick(msg.button || 'left', msg.double || false); break
            case 'mouse_scroll': api.rcMouseScroll(msg.deltaY || 0); break
            case 'key_down': api.rcKeyDown(this.mapKey(msg.key)); break
            case 'key_up': api.rcKeyUp(this.mapKey(msg.key)); break
            case 'key_tap': api.rcKeyTap(this.mapKey(msg.key), msg.modifier || null); break
            case 'type_text': api.rcTypeText(msg.text); break
            case 'release_all': break
        }
    }

    mapKey(key) {
        const keyMap = {
            'ArrowUp': 'up', 'ArrowDown': 'down',
            'ArrowLeft': 'left', 'ArrowRight': 'right',
            ' ': 'space', 'Enter': 'enter', 'Escape': 'escape', 'Tab': 'tab',
            'Backspace': 'backspace', 'Delete': 'delete',
            'Insert': 'insert', 'Home': 'home', 'End': 'end',
            'PageUp': 'pageup', 'PageDown': 'pagedown',
            'Shift': 'shift', 'Control': 'control', 'Alt': 'alt', 'Meta': 'command',
            'CapsLock': 'capslock',
            'F1': 'f1', 'F2': 'f2', 'F3': 'f3', 'F4': 'f4',
            'F5': 'f5', 'F6': 'f6', 'F7': 'f7', 'F8': 'f8',
            'F9': 'f9', 'F10': 'f10', 'F11': 'f11', 'F12': 'f12'
        }
        return keyMap[key] || key.toLowerCase()
    }

    bindControlEvents() {
        if (this._eventsBound || this.role !== 'controller') return
        if (!this.remoteVideo) return
        this._eventsBound = true
        const video = this.remoteVideo

        const send = (msg) => {
            if (this.dataChannel && this.dataChannel.readyState === 'open') {
                try { this.dataChannel.send(JSON.stringify(msg)) } catch (e) {}
            }
        }

        let lastMoveTime = 0
        const MOVE_THROTTLE = 16

        const getVideoDisplayRect = () => {
            const containerRect = video.getBoundingClientRect()
            if (containerRect.width <= 0 || containerRect.height <= 0) {
                return { left: 0, top: 0, width: 1, height: 1 }
            }
            const vw = video.videoWidth
            const vh = video.videoHeight
            const naturalRatio = (vw > 0 && vh > 0)
                ? vw / vh
                : this.hostScreenWidth / this.hostScreenHeight
            const containerRatio = containerRect.width / containerRect.height
            let displayWidth, displayHeight, displayX, displayY
            if (naturalRatio > containerRatio) {
                displayWidth = containerRect.width
                displayHeight = displayWidth / naturalRatio
                displayX = 0
                displayY = (containerRect.height - displayHeight) / 2
            } else {
                displayHeight = containerRect.height
                displayWidth = displayHeight * naturalRatio
                displayX = (containerRect.width - displayWidth) / 2
                displayY = 0
            }
            return { left: containerRect.left + displayX, top: containerRect.top + displayY, width: displayWidth, height: displayHeight }
        }

        const mapToScreen = (clientX, clientY) => {
            const displayRect = getVideoDisplayRect()
            if (displayRect.width <= 0 || displayRect.height <= 0) return { x: 0, y: 0 }
            const scaleX = this.hostScreenWidth / displayRect.width
            const scaleY = this.hostScreenHeight / displayRect.height
            const x = Math.round((clientX - displayRect.left) * scaleX)
            const y = Math.round((clientY - displayRect.top) * scaleY)
            return { x: Math.max(0, Math.min(x, this.hostScreenWidth)), y: Math.max(0, Math.min(y, this.hostScreenHeight)) }
        }

        const overlay = this.controlOverlay
        if (!overlay) return

        overlay.addEventListener('mousemove', (e) => {
            if (!this.isActive) return
            const now = Date.now()
            if (now - lastMoveTime < MOVE_THROTTLE) return
            lastMoveTime = now
            const pos = mapToScreen(e.clientX, e.clientY)
            send({ type: 'mouse_move', x: pos.x, y: pos.y })
        })

        const btnMap = { 0: 'left', 1: 'middle', 2: 'right' }
        overlay.addEventListener('mousedown', (e) => {
            if (!this.isActive) return
            send({ type: 'mouse_down', button: btnMap[e.button] || 'left' })
        })
        overlay.addEventListener('mouseup', (e) => {
            if (!this.isActive) return
            send({ type: 'mouse_up', button: btnMap[e.button] || 'left' })
        })
        overlay.addEventListener('click', (e) => {
            if (!this.isActive) return
            send({ type: 'mouse_click', button: btnMap[e.button] || 'left' })
        })
        overlay.addEventListener('dblclick', () => {
            if (!this.isActive) return
            send({ type: 'mouse_click', button: 'left', double: true })
        })
        overlay.addEventListener('wheel', (e) => {
            if (!this.isActive) return
            e.preventDefault()
            send({ type: 'mouse_scroll', deltaY: e.deltaY })
        }, { passive: false })
        overlay.addEventListener('contextmenu', (e) => e.preventDefault())

        let lastTouchTime = 0
        let activeTouchId = null
        overlay.addEventListener('touchstart', (e) => {
            if (!this.isActive) return
            e.preventDefault()
            const touch = e.changedTouches[0]
            if (!touch) return
            activeTouchId = touch.identifier
            const pos = mapToScreen(touch.clientX, touch.clientY)
            send({ type: 'mouse_move', x: pos.x, y: pos.y })
            send({ type: 'mouse_down', button: 'left' })
        }, { passive: false })
        overlay.addEventListener('touchmove', (e) => {
            if (!this.isActive) return
            e.preventDefault()
            const now = Date.now()
            if (now - lastTouchTime < MOVE_THROTTLE) return
            let touch = null
            for (let i = 0; i < e.changedTouches.length; i++) {
                if (e.changedTouches[i].identifier === activeTouchId) { touch = e.changedTouches[i]; break }
            }
            if (!touch && e.touches.length > 0) touch = e.touches[0]
            if (!touch) return
            lastTouchTime = now
            const pos = mapToScreen(touch.clientX, touch.clientY)
            send({ type: 'mouse_move', x: pos.x, y: pos.y })
        }, { passive: false })
        overlay.addEventListener('touchend', (e) => {
            if (!this.isActive) return; e.preventDefault(); activeTouchId = null; send({ type: 'mouse_up', button: 'left' })
        }, { passive: false })
        overlay.addEventListener('touchcancel', (e) => {
            if (!this.isActive) return; e.preventDefault(); activeTouchId = null; send({ type: 'mouse_up', button: 'left' })
        }, { passive: false })

        const handleKey = (e, type) => {
            if (!this.isActive) return
            if (e.key === 'Escape') { if (type === 'keydown') this.stopControl('用户主动断开'); return }
            if (['F5', 'F11', 'F12', 'Tab', 'PrintScreen'].includes(e.key)) e.preventDefault()
            send({ type: type === 'keydown' ? 'key_down' : 'key_up', key: e.key })
        }

        this._keyDown = (e) => handleKey(e, 'keydown')
        this._keyUp = (e) => handleKey(e, 'keyup')
        this._blur = () => send({ type: 'release_all' })

        document.addEventListener('keydown', this._keyDown)
        document.addEventListener('keyup', this._keyUp)
        window.addEventListener('blur', this._blur)
        this.log('控制事件已绑定，按 ESC 断开连接')
    }

    stopControl(reason) {
        if (!this.isActive) return
        this.isActive = false
        if (this.dataChannel) this.dataChannel.onmessage = null
        this.cancelReconnect()
        this.clearOfferTimeout()
        this.stopHeartbeat()
        this.stopNetworkMonitoring()
        this.sendSignal({ type: 'control_end', reason: reason || '' })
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
    }

    cleanup() {
        this.cleanupPeerConnection()
        if (this.localStream) {
            this.localStream.getTracks().forEach(t => t.stop())
            this.localStream = null
        }
        this._eventsBound = false
        this._pendingOffer = null
        if (this._keyDown) { document.removeEventListener('keydown', this._keyDown); this._keyDown = null }
        if (this._keyUp) { document.removeEventListener('keyup', this._keyUp); this._keyUp = null }
        if (this._blur) { window.removeEventListener('blur', this._blur); this._blur = null }
        if (this.isElectron && window.electronAPI) {
            try {
                window.electronAPI.rcMouseUp('left')
                window.electronAPI.rcMouseUp('right')
                window.electronAPI.rcMouseUp('middle')
            } catch (e) {}
        }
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
    }

    disconnect() {
        this.stopControl('主动断开')
        if (this.socket) {
            this.socket.onclose = null
            this.socket.close()
            this.socket = null
        }
    }

    log(msg) {
        console.log('[远程控屏] ' + msg)
        if (this.onStatusChange) this.onStatusChange(msg)
    }
}