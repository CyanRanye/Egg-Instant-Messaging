<template>
  <div class="apcp">
    <header class="apcp-bar">
      <button class="apcp-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
        <span>修改密码</span>
      </button>
    </header>

    <div class="apcp-body">
      <div class="apcp-form">
        <div class="apcp-field">
          <label>原密码</label>
          <input
            type="password"
            v-model="passwordForm.oldPassword"
            placeholder="请输入当前密码"
          />
        </div>

        <div class="apcp-field">
          <label>新密码</label>
          <input
            type="password"
            v-model="passwordForm.newPassword"
            placeholder="包含大小写字母和数字，至少8位"
          />
          <div class="apcp-checks">
            <span :class="passwordChecks.length ? 'ok' : 'no'">至少8个字符</span>
            <span :class="passwordChecks.uppercase ? 'ok' : 'no'">大写</span>
            <span :class="passwordChecks.lowercase ? 'ok' : 'no'">小写</span>
            <span :class="passwordChecks.number ? 'ok' : 'no'">数字</span>
          </div>
        </div>

        <div class="apcp-field">
          <label>确认新密码</label>
          <input
            type="password"
            v-model="passwordForm.confirmPassword"
            placeholder="再次输入新密码"
          />
          <div v-if="passwordForm.confirmPassword" class="apcp-checks">
            <span :class="passwordChecks.match ? 'ok' : 'no'">密码匹配</span>
          </div>
        </div>

        <p v-if="passwordError" class="apcp-error">{{ passwordError }}</p>

        <button
          class="apcp-submit"
          :disabled="!passwordFormValid"
          @click="handleChangePassword"
        >
          确认修改
        </button>
      </div>
    </div>

    <transition name="apcp-toast">
      <div v-if="toast.visible" class="apcp-toast" :class="`is-${toast.type}`">
        <i :class="toast.type === 'error' ? 'fas fa-circle-exclamation' : 'fas fa-circle-check'"></i>
        <span>{{ toast.text }}</span>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, reactive, computed } from 'vue'
import { api } from '@/js/common/api-client.js'

const emit = defineEmits(['close'])

const passwordError = ref('')
const toast = ref({ visible: false, text: '', type: 'info' })
let toastTimer = null

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

const passwordChecks = computed(() => {
  const pwd = passwordForm.newPassword
  return {
    length: pwd.length >= 8,
    uppercase: /[A-Z]/.test(pwd),
    lowercase: /[a-z]/.test(pwd),
    number: /\d/.test(pwd),
    match: pwd !== '' && pwd === passwordForm.confirmPassword
  }
})

const passwordFormValid = computed(() => {
  const c = passwordChecks.value
  return (
    c.length && c.uppercase && c.lowercase && c.number && c.match &&
    passwordForm.oldPassword.trim() !== ''
  )
})

function showToast(text, type = 'info') {
  toast.value = { visible: true, text, type }
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value.visible = false
  }, 2000)
}

async function handleChangePassword() {
  passwordError.value = ''
  if (!passwordFormValid.value) {
    passwordError.value = '请正确填写所有密码字段'
    return
  }
  try {
    const response = await api.post('/users/changePassword', {
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword
    })
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '修改失败')
    }
    showToast('密码修改成功', 'success')
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirmPassword = ''

    // 提示后返回上个页面
    setTimeout(() => {
      if (toastTimer) clearTimeout(toastTimer)
      emit('close')
    }, 1200)
  } catch (error) {
    passwordError.value = error.message || '修改密码失败'
  }
}
</script>

<style scoped>
.apcp {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  background: #f6f7f9;
  overflow: hidden;
}
.apcp-bar {
  flex: 0 0 auto;
  height: 50px;
  display: flex;
  align-items: center;
  padding: 0 8px;
  border-bottom: 1px solid #eef2f7;
  background: #fff;
}
.apcp-back {
  display: flex;
  align-items: center;
  gap: 8px;
  border: none;
  background: transparent;
  font-size: 15px;
  font-weight: 600;
  color: #1f2d3d;
  padding: 6px 8px;
}
.apcp-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px;
}
.apcp-form {
  background: #fff;
  border-radius: 14px;
  padding: 18px 16px;
}
.apcp-field {
  margin-bottom: 16px;
}
.apcp-field label {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 6px;
}
.apcp-field input {
  width: 100%;
  box-sizing: border-box;
  height: 44px;
  padding: 0 12px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  font-size: 15px;
  color: #1f2937;
  outline: none;
  background: #fbfcfe;
}
.apcp-field input:focus {
  border-color: #2563eb;
  background: #fff;
}
.apcp-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.apcp-checks span {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 8px;
}
.apcp-checks span.ok {
  color: #0f9d58;
  background: #e6f4ec;
}
.apcp-checks span.no {
  color: #94a3b8;
  background: #f1f5f9;
}
.apcp-error {
  color: #f5573e;
  font-size: 13px;
  margin: 0 0 12px;
}
.apcp-submit {
  width: 100%;
  height: 46px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #2563eb, #3b82f6);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
}
.apcp-submit:disabled {
  background: #cbd5e1;
  cursor: not-allowed;
}
.apcp-toast {
  position: absolute;
  left: 50%;
  bottom: calc(24px + env(safe-area-inset-bottom, 0px));
  transform: translateX(-50%);
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 16px;
  border-radius: 999px;
  background: rgba(30, 41, 59, 0.92);
  color: #fff;
  font-size: 13px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.24);
}
.apcp-toast.is-error {
  background: rgba(185, 28, 28, 0.94);
}
.apcp-toast-enter-active,
.apcp-toast-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.apcp-toast-enter-from,
.apcp-toast-leave-to {
  opacity: 0;
  transform: translateX(-50%) translateY(8px);
}
</style>