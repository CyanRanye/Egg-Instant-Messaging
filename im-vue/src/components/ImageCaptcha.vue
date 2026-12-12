<template>
  <div class="ic-field" :class="{ shaking }">
    <label class="ic-label" :for="inputId">验证码</label>
    <div class="ic-row">
      <input
        :id="inputId"
        v-model="code"
        class="ic-input"
        type="text"
        maxlength="8"
        autocomplete="off"
        placeholder="请输入验证码"
        aria-label="图形验证码"
        @input="emitChange"
        @keyup.enter="refresh"
      >
      <button
        type="button"
        class="ic-image"
        :disabled="loading"
        title="点击刷新验证码"
        @click="refresh"
      >
        <img v-if="image" :src="`data:image/png;base64,${image}`" alt="点击刷新验证码">
        <i v-else class="fas fa-spinner fa-spin"></i>
      </button>
    </div>
    <p v-if="error" class="ic-error">{{ error }}</p>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onUnmounted, useId } from 'vue'
import { getCaptchaImage } from '@/api/components/ImageCaptcha.js'

const props = defineProps({
  modelValue: {
    type: Object,
    default: () => ({ captchaId: '', captchaCode: '' })
  },
  /** 父级未填验证码就提交时置 true，这里抖一下提醒 */
  alert: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue'])

const inputId = `ic-captcha-${useId()}`
const captchaId = ref(props.modelValue?.captchaId || '')
const code = ref(props.modelValue?.captchaCode || '')
const image = ref('')
const loading = ref(false)
const error = ref('')
const shaking = ref(false)
let shakeTimer = null

function emitChange() {
  emit('update:modelValue', {
    captchaId: captchaId.value,
    captchaCode: code.value.trim()
  })
}

async function refresh() {
  loading.value = true
  error.value = ''
  try {
    const data = await getCaptchaImage()
    if (!data || !data.captchaId || !data.image) {
      throw new Error('验证码加载失败')
    }
    captchaId.value = data.captchaId
    image.value = data.image
    code.value = ''
    emitChange()
  } catch (e) {
    captchaId.value = ''
    image.value = ''
    code.value = ''
    error.value = /json|fetch|network|failed/i.test(e?.message || '')
      ? '验证码服务暂不可用，请稍后重试'
      : (e?.message || '验证码加载失败')
    emitChange()
  } finally {
    loading.value = false
  }
}

function triggerShake() {
  shaking.value = false
  clearTimeout(shakeTimer)
  requestAnimationFrame(() => { shaking.value = true })
  shakeTimer = setTimeout(() => { shaking.value = false }, 450)
}

watch(code, emitChange)
watch(() => props.alert, (val) => { if (val) triggerShake() })

onMounted(refresh)
onUnmounted(() => clearTimeout(shakeTimer))

defineExpose({
  refresh,
  /** 服务端判定验证码失效时清空输入，由调用方决定是否重新出图 */
  clear() {
    code.value = ''
    emitChange()
  }
})
</script>

<style scoped>
.ic-field {
  margin-bottom: 14px;
}

.ic-label {
  display: block;
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 500;
  color: #6b7280;
}

.ic-row {
  display: flex;
  gap: 8px;
  height: 44px;
}

.ic-input {
  flex: 1;
  min-width: 0;
  box-sizing: border-box;
  height: 44px;
  padding: 0 12px;
  border: 1px solid #dbe6ff;
  border-radius: 10px;
  background: #fff;
  color: #1f2430;
  font-size: 13px;
  outline: none;
  transition: border-color 0.2s ease;
}

.ic-input:focus {
  border-color: #2f6bff;
}

.ic-input::placeholder {
  color: #adb3c0;
}

.ic-image {
  flex: 0 0 120px;
  width: 120px;
  height: 44px;
  box-sizing: border-box;
  padding: 2px;
  border: 1px solid #dbe6ff;
  border-radius: 10px;
  background: #f7faff;
  cursor: pointer;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #2f6bff;
  transition: border-color 0.2s ease;
}

.ic-image:hover:not(:disabled) {
  border-color: #2f6bff;
}

.ic-image:disabled {
  cursor: default;
  opacity: 0.7;
}

.ic-image img {
  width: 100%;
  height: 100%;
  object-fit: fill;
  display: block;
  border-radius: 7px;
}

.ic-error {
  margin: 5px 0 0;
  font-size: 11.5px;
  color: #b0454a;
}

.shaking {
  animation: ic-shake 0.4s ease both;
}

@keyframes ic-shake {
  0%, 100% { transform: translateX(0); }
  20% { transform: translateX(-6px); }
  40% { transform: translateX(6px); }
  60% { transform: translateX(-4px); }
  80% { transform: translateX(4px); }
}

@media (prefers-reduced-motion: reduce) {
  .shaking { animation-duration: 0.01ms !important; }
}
</style>
