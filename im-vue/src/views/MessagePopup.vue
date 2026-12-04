<template>
  <transition name="msg-popup">
    <div
      v-if="popup.visible"
      class="message-popup-wrapper"
      @click="handleClick"
    >
      <div class="message-popup">
        <div class="popup-avatar" :style="popup.avatar ? { backgroundImage: `url(${popup.avatar})`, backgroundSize: 'cover', backgroundPosition: 'center' } : {}">
          <template v-if="!popup.avatar">
            {{ getAvatarLetter(popup.sender || popup.senderUsername) }}
          </template>
        </div>
        <div class="popup-content">
          <div class="popup-username">{{ popup.sender || popup.senderUsername }}</div>
          <div class="popup-message">{{ popup.content || '[图片消息]' }}</div>
        </div>
      </div>
    </div>
  </transition>
</template>

<script setup>
import { computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import { useAvatar } from '@/composables/useAvatar.js'

const router = useRouter()
const popupStore = useMessagePopupStore()

const popup = computed(() => popupStore.popupData)
const { getAvatarLetter } = useAvatar()

function handleClick() {
  const username = popup.value.senderUsername || popup.value.sender
  if (!username) return

  popupStore.stopElectronFlash()
  popupStore.hidePopup()
  popupStore.setPendingChatUser(username)
  router.push('/main')
}

let offWindowFocused = null

onMounted(() => {
  if (window.electronAPI && window.electronAPI.onWindowFocused) {
    offWindowFocused = window.electronAPI.onWindowFocused(() => {
      popupStore.stopElectronFlash()
    })
  }
})

onUnmounted(() => {
  if (offWindowFocused) {
    offWindowFocused()
    offWindowFocused = null
  }
})
</script>

<style scoped>
.message-popup-wrapper {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 10000;
  cursor: pointer;
}

.message-popup {
  display: flex;
  align-items: center;
  gap: 12px;
  background: rgba(255, 255, 255, 0.95);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border-radius: 16px;
  padding: 12px 20px;
  min-width: 300px;
  max-width: 420px;
  box-shadow:
    0 8px 32px rgba(0, 0, 0, 0.12),
    0 2px 8px rgba(0, 0, 0, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.3);
}

.popup-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 1rem;
  flex-shrink: 0;
  background-size: cover;
  background-position: center;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}

.popup-content {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.popup-username {
  font-weight: 600;
  font-size: 0.9rem;
  color: #1a1a1a;
  margin-bottom: 2px;
}

.popup-message {
  font-size: 0.82rem;
  color: #5f6368;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.msg-popup-enter-active {
  animation: popupSlideIn 0.4s cubic-bezier(0.16, 1, 0.3, 1);
}

.msg-popup-leave-active {
  animation: popupSlideOut 0.35s cubic-bezier(0.55, 0, 1, 0.45);
}

@keyframes popupSlideIn {
  0% {
    opacity: 0;
    transform: translateX(-50%) translateY(-30px) scale(0.9);
  }
  100% {
    opacity: 1;
    transform: translateX(-50%) translateY(0) scale(1);
  }
}

@keyframes popupSlideOut {
  0% {
    opacity: 1;
    transform: translateX(-50%) translateY(0) scale(1);
  }
  100% {
    opacity: 0;
    transform: translateX(-50%) translateY(-20px) scale(0.95);
  }
}
</style>