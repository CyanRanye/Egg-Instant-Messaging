/**
 * 聊天消息提示音
 * ============================================================
 *   - localStorage key 前缀不同（eim_sound_* / eim_group_sound_*）
 *   - 初始值不同（私聊默认开启 chime，群聊默认关闭 off）
 *   - 私聊切换设置时还要同步到全局弹窗 store
 *
 * @param {object} opts
 * @param {string} opts.storageKey  localStorage 前缀，如 'eim_sound'
 * @param {boolean} opts.defaultEnabled  默认是否开启
 * @param {string} opts.defaultSetting  默认提示音（chime/ding/soft/off）
 * @param {Function} [opts.onSettingsChange] 设置变化回调(soundEnabled, soundSetting)，用于同步全局 store
 * @param {boolean} [opts.offForcesSetting] enabled=0 时是否把 setting 强制为 'off'（私聊=true，群聊=false）
 */
import { ref } from 'vue'

export const SOUND_OPTIONS = [
  { value: 'chime', label: '清脆铃声' },
  { value: 'ding', label: '经典提示' },
  { value: 'soft', label: '柔和提示' },
  { value: 'off', label: '关闭声音' },
]

export function useChatSound({
  storageKey = 'eim_sound',
  defaultEnabled = true,
  defaultSetting = 'chime',
  onSettingsChange = null,
  offForcesSetting = true,
} = {}) {
  const soundEnabled = ref(defaultEnabled)
  const soundPanelVisible = ref(false)
  const soundSetting = ref(defaultSetting)
  const soundOptions = SOUND_OPTIONS
  let audioContext = null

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

  function syncSettings() {
    if (onSettingsChange) onSettingsChange(soundEnabled.value, soundSetting.value)
  }

  function previewSound(value) {
    const prevEnabled = soundEnabled.value
    const prevSetting = soundSetting.value
    soundEnabled.value = true
    soundSetting.value = value
    switch (value) {
      case 'chime': playChime(); break
      case 'ding': playDing(); break
      case 'soft': playSoft(); break
    }
    soundEnabled.value = prevEnabled
    soundSetting.value = prevSetting
  }

  function onSoundChange() {
    soundEnabled.value = soundSetting.value !== 'off'
    localStorage.setItem(`${storageKey}_setting`, soundSetting.value)
    localStorage.setItem(`${storageKey}_enabled`, soundEnabled.value ? '1' : '0')
    syncSettings()
  }

  function toggleSoundPanel() {
    soundPanelVisible.value = !soundPanelVisible.value
  }

  function loadSoundSettings() {
    const saved = localStorage.getItem(`${storageKey}_setting`)
    const enabled = localStorage.getItem(`${storageKey}_enabled`)
    if (saved) soundSetting.value = saved
    if (enabled !== null) {
      soundEnabled.value = enabled === '1'
      if (enabled === '0' && offForcesSetting) soundSetting.value = 'off'
    }
    syncSettings()
  }

  /** 页面卸载时释放 WebAudio 资源 */
  function closeAudio() {
    if (audioContext) {
      audioContext.close()
      audioContext = null
    }
  }

  return {
    soundEnabled, soundPanelVisible, soundSetting, soundOptions,
    playMessageSound, previewSound, onSoundChange, toggleSoundPanel,
    loadSoundSettings, closeAudio,
  }
}

export default useChatSound
