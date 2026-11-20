<template>
  <transition name="secret-popup">
    <div
      v-if="secretStore.popupVisible && !secretStore.inSecretChat"
      class="secret-popup-wrapper"
      @click="handleClick"
    >
      <div class="secret-popup">
        <div class="secret-popup-icon"><i class="fas fa-lock"></i></div>
        <div class="secret-popup-content">
          <div class="secret-popup-title">密聊</div>
          <div class="secret-popup-message">有新的密聊消息</div>
        </div>
      </div>
    </div>
  </transition>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { useSecretChatStore } from '@/stores/secretChat.js'

const router = useRouter()
const secretStore = useSecretChatStore()

function handleClick() {
  secretStore.requestOpen()
  if (router.currentRoute.value.path !== '/main') {
    router.push('/main')
  }
}
</script>

<style scoped>
.secret-popup-wrapper {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 10001;
  cursor: pointer;
}
.secret-popup {
  display: flex;
  align-items: center;
  gap: 12px;
  background: rgba(28, 34, 48, 0.92);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border-radius: 16px;
  padding: 12px 20px;
  min-width: 260px;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.2);
  color: #fff;
}
.secret-popup-icon {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: #2f6fed;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 1.1rem;
  flex-shrink: 0;
}
.secret-popup-content { flex: 1; min-width: 0; }
.secret-popup-title { font-weight: 600; font-size: 0.9rem; margin-bottom: 2px; }
.secret-popup-message { font-size: 0.82rem; opacity: 0.85; }
.secret-popup-enter-active { animation: spIn 0.35s cubic-bezier(0.16, 1, 0.3, 1); }
.secret-popup-leave-active { animation: spOut 0.3s cubic-bezier(0.55, 0, 1, 0.45); }
@keyframes spIn {
  0% { opacity: 0; transform: translateX(-50%) translateY(-30px) scale(0.9); }
  100% { opacity: 1; transform: translateX(-50%) translateY(0) scale(1); }
}
@keyframes spOut {
  0% { opacity: 1; transform: translateX(-50%) translateY(0) scale(1); }
  100% { opacity: 0; transform: translateX(-50%) translateY(-20px) scale(0.95); }
}
</style>
