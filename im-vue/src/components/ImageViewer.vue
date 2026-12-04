<template>
  <Teleport to="body">
    <Transition name="iv-fade">
      <div v-if="modelValue" class="iv-overlay" @click.self="close">
        <img
          :src="modelValue"
          :alt="alt"
          class="iv-image"
          :class="{ 'iv-image-zoomed': scale > 1 }"
          :style="{ transform: `scale(${scale})` }"
          draggable="false"
          @click.stop
          @dblclick.stop="toggleZoom"
          @wheel.prevent="onWheel"
        />

        <button class="iv-btn iv-close" title="关闭（Esc）" @click="close">
          <i class="fas fa-times"></i>
        </button>

        <div class="iv-toolbar" @click.stop>
          <button class="iv-btn" title="缩小" :disabled="scale <= MIN_SCALE" @click="zoomBy(-0.25)">
            <i class="fas fa-magnifying-glass-minus"></i>
          </button>
          <span class="iv-scale">{{ Math.round(scale * 100) }}%</span>
          <button class="iv-btn" title="放大" :disabled="scale >= MAX_SCALE" @click="zoomBy(0.25)">
            <i class="fas fa-magnifying-glass-plus"></i>
          </button>
          <button class="iv-btn" title="还原" :disabled="scale === 1" @click="reset">
            <i class="fas fa-rotate-left"></i>
          </button>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { ref, watch, onBeforeUnmount } from 'vue'

const props = defineProps({
  // 空字符串表示关闭，传入图片地址即打开
  modelValue: { type: String, default: '' },
  alt: { type: String, default: '图片预览' }
})

const emit = defineEmits(['update:modelValue'])

const MIN_SCALE = 1
const MAX_SCALE = 4
const scale = ref(1)

function close() {
  emit('update:modelValue', '')
}

function zoomBy(delta) {
  const next = Math.min(MAX_SCALE, Math.max(MIN_SCALE, Number((scale.value + delta).toFixed(2))))
  if (next !== scale.value) scale.value = next
}

function reset() {
  scale.value = 1
}

function toggleZoom() {
  scale.value = scale.value === 1 ? 2 : 1
}

function onWheel(event) {
  zoomBy(event.deltaY < 0 ? 0.25 : -0.25)
}

function onKeydown(event) {
  if (event.key === 'Escape') close()
}

watch(
  () => props.modelValue,
  (url) => {
    scale.value = 1
    if (url) {
      window.addEventListener('keydown', onKeydown)
      document.body.style.overflow = 'hidden'
    } else {
      window.removeEventListener('keydown', onKeydown)
      document.body.style.overflow = ''
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})
</script>

<style scoped>
.iv-overlay {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 56px 32px;
  background: rgba(10, 12, 18, 0.92);
}

.iv-image {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  border-radius: 6px;
  cursor: zoom-in;
  user-select: none;
  transition: transform 0.18s ease;
}

.iv-image-zoomed {
  cursor: zoom-out;
}

.iv-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.14);
  color: #fff;
  font-size: 14px;
  cursor: pointer;
  transition: background 0.15s ease, opacity 0.15s ease;
}

.iv-btn:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.26);
}

.iv-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.iv-close {
  position: absolute;
  top: 18px;
  right: 20px;
}

.iv-toolbar {
  position: absolute;
  bottom: 24px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  backdrop-filter: blur(8px);
}

.iv-scale {
  min-width: 48px;
  color: #fff;
  font-size: 13px;
  text-align: center;
}

.iv-fade-enter-active,
.iv-fade-leave-active {
  transition: opacity 0.18s ease;
}

.iv-fade-enter-from,
.iv-fade-leave-to {
  opacity: 0;
}
</style>
