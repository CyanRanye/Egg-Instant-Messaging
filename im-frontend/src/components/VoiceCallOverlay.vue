<template>
  <Teleport to="body">
    <!-- 全局提示：不锁屏时也要能看到麦克风/连接类提示 -->
    <div v-if="flash" class="vc-flash" :class="'vc-flash-' + flash.type">
      <i :class="flashIcon"></i>
      <span>{{ flash.text }}</span>
    </div>

    <!-- 通话锁屏层：呼叫中 / 振铃中 / 接通中 / 通话中 全程覆盖，阻断其他操作 -->
    <div
      v-if="isCallLocked"
      class="vc-lock"
      role="dialog"
      aria-modal="true"
      aria-label="语音通话"
      @click.stop
      @mousedown.stop
      @contextmenu.prevent
    >
      <div class="vc-card" :class="'tone-' + callStatusTone">
        <div class="vc-avatar-wrap" :class="{ ringing: isRinging }">
          <span v-if="isRinging" class="vc-ring"></span>
          <span v-if="isRinging" class="vc-ring delay"></span>
          <div class="vc-avatar" :style="getAvatarStyle(displayUser)">
            <template v-if="!avatarCache[displayUser]">{{ getAvatarLetter(displayUser) }}</template>
          </div>
        </div>

        <h2 class="vc-name">{{ displayUser || '未知用户' }}</h2>
        <p class="vc-status">{{ callStatusText || '准备中...' }}</p>
        <p v-if="showTimer" class="vc-timer">{{ callTimerText }}</p>

        <div v-if="showBars" class="vc-bars">
          <span
            v-for="(level, index) in audioLevels"
            :key="index"
            class="vc-bar"
            :style="{ height: Math.max(6, level) + '%' }"
          ></span>
        </div>

        <div class="vc-actions">
          <template v-if="phase === CallPhase.INCOMING">
            <button class="vc-btn reject" title="拒绝" @click="rejectIncomingCall">
              <i class="fas fa-phone-slash"></i>
            </button>
            <button class="vc-btn accept" title="接听" @click="acceptIncomingCall">
              <i class="fas fa-phone"></i>
            </button>
          </template>
          <template v-else-if="phase !== CallPhase.ENDING">
            <button
              class="vc-btn mute"
              :class="{ off: isMicMuted }"
              :title="isMicMuted ? '取消静音' : '静音'"
              @click="toggleMicrophone"
            >
              <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
            </button>
            <button class="vc-btn hangup" title="挂断" @click="hangUp">
              <i class="fas fa-phone-slash"></i>
            </button>
          </template>
        </div>

        <p class="vc-hint">
          <template v-if="phase === CallPhase.ENDING">通话已结束，即将返回</template>
          <template v-else>通话期间已锁定其他操作，请先结束通话</template>
        </p>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { computed, watch, onBeforeUnmount } from 'vue'
import { useVoiceCall, CallPhase } from '@/composables/useVoiceCall.js'

const {
  phase,
  peerUser,
  lastPeerName,
  incomingCaller,
  callStatusText,
  callStatusTone,
  callTimerText,
  isMicMuted,
  isCallLocked,
  audioLevels,
  flash,
  avatarCache,
  acceptIncomingCall,
  rejectIncomingCall,
  hangUp,
  toggleMicrophone,
  getAvatarLetter,
  getAvatarStyle,
} = useVoiceCall()

const displayUser = computed(() => {
  if (phase.value === CallPhase.INCOMING) return incomingCaller.value
  return peerUser.value || lastPeerName.value
})

const isRinging = computed(
  () => phase.value === CallPhase.INCOMING || phase.value === CallPhase.OUTGOING
)

const showTimer = computed(() =>
  [CallPhase.OUTGOING, CallPhase.CONNECTING, CallPhase.ACTIVE].includes(phase.value)
)

const showBars = computed(
  () => phase.value === CallPhase.CONNECTING || phase.value === CallPhase.ACTIVE
)

const flashIcon = computed(() => {
  const icons = {
    success: 'fas fa-check-circle',
    error: 'fas fa-exclamation-circle',
    warning: 'fas fa-exclamation-triangle',
    info: 'fas fa-info-circle',
  }
  return icons[flash.value?.type] || icons.info
})

// 锁屏期间阻断应用内的键盘快捷键，只放行浏览器/系统级快捷键
function blockKeys(event) {
  if (event.ctrlKey || event.metaKey || event.key === 'F5' || event.key === 'F12') return
  event.stopPropagation()
}

function bindKeyBlock(locked) {
  if (typeof window === 'undefined') return
  if (locked) window.addEventListener('keydown', blockKeys, true)
  else window.removeEventListener('keydown', blockKeys, true)
}

watch(isCallLocked, (locked) => bindKeyBlock(locked), { immediate: true })

onBeforeUnmount(() => bindKeyBlock(false))
</script>

<style scoped>
.vc-lock {
  position: fixed;
  inset: 0;
  z-index: 100000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(244, 246, 249, 0.94);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  cursor: default;
  user-select: none;
}

.vc-card {
  width: 360px;
  max-width: calc(100vw - 40px);
  padding: 36px 28px 22px;
  border-radius: 20px;
  background: #ffffff;
  border: 1px solid #e8eaed;
  box-shadow: 0 12px 40px rgba(15, 23, 42, 0.08);
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}

/* ---------- 头像与振铃动画 ---------- */
.vc-avatar-wrap {
  position: relative;
  width: 96px;
  height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vc-avatar {
  width: 84px;
  height: 84px;
  border-radius: 50%;
  background: linear-gradient(135deg, #1a73e8, #64b5f6);
  color: #ffffff;
  font-size: 32px;
  font-weight: 500;
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1;
}

.vc-ring {
  position: absolute;
  inset: 2px;
  border-radius: 50%;
  border: 2px solid rgba(26, 115, 232, 0.35);
  animation: vc-pulse 2s ease-out infinite;
}

.vc-ring.delay {
  animation-delay: 1s;
}

@keyframes vc-pulse {
  0% {
    transform: scale(0.9);
    opacity: 0.9;
  }
  100% {
    transform: scale(1.45);
    opacity: 0;
  }
}

/* ---------- 文本 ---------- */
.vc-name {
  margin: 16px 0 0;
  font-size: 20px;
  font-weight: 500;
  color: #1a1a1a;
  letter-spacing: 0.3px;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.vc-status {
  margin: 8px 0 0;
  font-size: 14px;
  color: #5f6368;
  min-height: 20px;
}

.tone-warn .vc-status {
  color: #b06000;
}

.tone-error .vc-status {
  color: #d93025;
}

.vc-timer {
  margin: 6px 0 0;
  font-size: 15px;
  font-variant-numeric: tabular-nums;
  color: #1a73e8;
  letter-spacing: 1px;
  font-weight: 500;
}

/* ---------- 音量条 ---------- */
.vc-bars {
  margin-top: 20px;
  height: 56px;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 4px;
}

.vc-bar {
  width: 5px;
  min-height: 3px;
  border-radius: 3px;
  background: #1a73e8;
  opacity: 0.75;
  transition: height 0.08s linear;
}

/* ---------- 操作按钮 ---------- */
.vc-actions {
  margin-top: 26px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 32px;
  min-height: 60px;
}

.vc-btn {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  border: none;
  cursor: pointer;
  font-size: 20px;
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
}

.vc-btn:hover {
  transform: translateY(-2px);
}

.vc-btn:active {
  transform: translateY(0);
}

.vc-btn.accept {
  background: #34a853;
  box-shadow: 0 6px 18px rgba(52, 168, 83, 0.28);
}

.vc-btn.reject,
.vc-btn.hangup {
  background: #d93025;
  box-shadow: 0 6px 18px rgba(217, 48, 37, 0.28);
}

.vc-btn.mute {
  background: #f1f3f4;
  color: #1a1a1a;
}

.vc-btn.mute.off {
  background: #fce8e6;
  color: #d93025;
}

/* ---------- 提示 ---------- */
.vc-hint {
  margin: 22px 0 0;
  font-size: 12px;
  color: #9aa0a6;
}

/* ---------- 全局提示条 ---------- */
.vc-flash {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100001;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid #e8eaed;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.12);
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  font-size: 13px;
  color: #1a1a1a;
}

.vc-flash-success i {
  color: #34a853;
}

.vc-flash-error i {
  color: #d93025;
}

.vc-flash-warning i {
  color: #f9ab00;
}

.vc-flash-info i {
  color: #1a73e8;
}
</style>
