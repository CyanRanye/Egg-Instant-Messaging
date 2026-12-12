import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import {
  attachHeartbeat,
  markSessionEnded,
  isSessionEnded,
  resetWsSession,
  PING_FRAME,
  HEARTBEAT_INTERVAL_MS,
} from '@/utils/wsHeartbeat.js'

/**
 * WebSocket 应用层心跳与会话终结判定
 *
 * 心跳发早了浪费带宽、发晚了会被 Tomcat 按 10 分钟空闲断开；
 * 把「握手被拒」和「建立后断开」混为一谈，则会在弱网下把用户踢回登录页，
 * 或者反过来对已吊销的凭证无限重连 —— 都不会抛异常。
 */

function createFakeWs(readyState = 1) {
  const listeners = {}
  return {
    readyState,
    sent: [],
    addEventListener(type, cb) {
      ;(listeners[type] ||= []).push(cb)
    },
    emit(type, event) {
      for (const cb of listeners[type] || []) cb(event)
    },
    send(frame) {
      this.sent.push(frame)
    },
  }
}

describe('心跳定时器', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    resetWsSession()
  })

  afterEach(() => {
    resetWsSession()
  })

  it('每 8 分钟发一次 __ping__', () => {
    const ws = createFakeWs()
    attachHeartbeat(ws)

    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS - 1)
    expect(ws.sent).toHaveLength(0)

    vi.advanceTimersByTime(1)
    expect(ws.sent).toEqual([PING_FRAME])

    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    expect(ws.sent).toEqual([PING_FRAME, PING_FRAME])
  })

  it('CONNECTING 期间不发帧，open 之后才开始心跳', () => {
    const ws = createFakeWs(0)
    attachHeartbeat(ws)

    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    expect(ws.sent).toHaveLength(0)

    ws.readyState = 1
    ws.emit('open', {})
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    expect(ws.sent).toEqual([PING_FRAME])
  })

  it('握手完成后进入 CLOSING 的那一拍不写入', () => {
    const ws = createFakeWs(0)
    attachHeartbeat(ws)
    ws.readyState = 1
    ws.emit('open', {})

    ws.readyState = 2
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    expect(ws.sent).toHaveLength(0)
  })

  it('连接关闭后停止心跳，不再往死连接里写', () => {
    const ws = createFakeWs()
    attachHeartbeat(ws)

    ws.emit('close', { code: 1006 })
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2)
    expect(ws.sent).toHaveLength(0)
  })

  it('返回的 stop 可手动停止（组件卸载场景）', () => {
    const ws = createFakeWs()
    const stop = attachHeartbeat(ws)

    stop()
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2)
    expect(ws.sent).toHaveLength(0)
  })

  it('建连完成后才 attach 时立即补上定时器', () => {
    const ws = createFakeWs(1)
    attachHeartbeat(ws)

    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    expect(ws.sent).toEqual([PING_FRAME])
  })

  it('传入空对象不抛异常，返回空函数', () => {
    const stop = attachHeartbeat(null)
    expect(typeof stop).toBe('function')
    expect(() => stop()).not.toThrow()
    expect(HEARTBEAT_INTERVAL_MS).toBe(8 * 60 * 1000)
  })
})

describe('会话终结标志', () => {
  beforeEach(() => resetWsSession())

  it('markSessionEnded / resetWsSession 可切换', () => {
    expect(isSessionEnded()).toBe(false)
    markSessionEnded()
    expect(isSessionEnded()).toBe(true)
    resetWsSession()
    expect(isSessionEnded()).toBe(false)
  })
})

describe('顶号与握手被拒的区分', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    resetWsSession()
  })

  afterEach(() => resetWsSession())

  it('从未握手成功就 error = 握手被拒：派发事件并冻结重连', () => {
    const ws = createFakeWs(0)
    const handler = vi.fn()
    window.addEventListener('eim:handshake-rejected', handler)

    attachHeartbeat(ws)
    ws.emit('error', {})

    expect(handler).toHaveBeenCalledTimes(1)
    expect(isSessionEnded()).toBe(true)

    window.removeEventListener('eim:handshake-rejected', handler)
  })

  it('建立成功后再断开不算握手被拒，不触发登出', () => {
    const rejected = vi.fn()
    window.addEventListener('eim:handshake-rejected', rejected)

    const ws = createFakeWs(0)
    attachHeartbeat(ws)
    ws.readyState = 1
    ws.emit('open', {})
    ws.emit('close', { code: 1006 })

    expect(rejected).not.toHaveBeenCalled()
    expect(isSessionEnded()).toBe(false)

    window.removeEventListener('eim:handshake-rejected', rejected)
  })

  it('收到 kick 帧 = 顶号：派发 eim:kicked 并冻结', () => {
    const kicked = vi.fn()
    window.addEventListener('eim:kicked', kicked)

    const ws = createFakeWs()
    attachHeartbeat(ws)
    ws.emit('message', { data: JSON.stringify({ type: 'kick', reason: '其他设备登录' }) })

    expect(kicked).toHaveBeenCalledTimes(1)
    expect(kicked.mock.calls[0][0].detail).toMatchObject({ type: 'kick' })
    expect(isSessionEnded()).toBe(true)

    window.removeEventListener('eim:kicked', kicked)
  })

  it('非 kick 帧、非 JSON 帧、二进制帧都忽略', () => {
    const kicked = vi.fn()
    window.addEventListener('eim:kicked', kicked)

    const ws = createFakeWs()
    attachHeartbeat(ws)
    ws.emit('message', { data: JSON.stringify({ type: 'message', content: 'kick 只是正文' }) })
    ws.emit('message', { data: '__pong__' })
    ws.emit('message', { data: new ArrayBuffer(4) })

    expect(kicked).not.toHaveBeenCalled()
    expect(isSessionEnded()).toBe(false)

    window.removeEventListener('eim:kicked', kicked)
  })

  it('关闭原因里出现「其他设备」时按顶号处理（帧丢失的兜底）', () => {
    const kicked = vi.fn()
    window.addEventListener('eim:kicked', kicked)

    const ws = createFakeWs()
    attachHeartbeat(ws)
    ws.emit('open', {})
    ws.emit('close', { code: 1000, reason: '账号在其他设备登录' })

    expect(kicked).toHaveBeenCalledTimes(1)
    expect(isSessionEnded()).toBe(true)

    window.removeEventListener('eim:kicked', kicked)
  })
})
