/**
 * 测试环境准备
 *
 * jsdom 缺少 Web Audio API，而消息提示音是「开关 / 档位」的重要行为，
 * 这里用可观测的桩替代，测试通过 window.__audioLog 断言到底有没有出声、出了几个音。
 */

const audioLog = { contexts: 0, oscillators: [] }

class FakeAudioContext {
  constructor() {
    audioLog.contexts += 1
    this.state = 'running'
    this.currentTime = 0
    this.destination = { connect() {} }
  }

  resume() {
    this.state = 'running'
  }

  createOscillator() {
    const osc = {
      type: '',
      frequency: {
        value: 0,
        setValueAtTime() {},
        linearRampToValueAtTime() {},
      },
      connect() {},
      start() {},
      stop() {},
    }
    audioLog.oscillators.push(osc)
    return osc
  }

  createGain() {
    return {
      gain: {
        setValueAtTime() {},
        exponentialRampToValueAtTime() {},
      },
      connect() {},
    }
  }
}

window.AudioContext = FakeAudioContext
window.__audioLog = audioLog
window.__resetAudioLog = () => {
  audioLog.contexts = 0
  audioLog.oscillators.length = 0
}

beforeEach(() => {
  window.__resetAudioLog()
  localStorage.clear()
  delete window.electronAPI
})

afterEach(() => {
  vi.useRealTimers()
})
