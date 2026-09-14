<template>
  <div class="ap-permissions">
    <!-- 顶部栏 -->
    <header class="ap-permissions-head">
      <button class="ap-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <span class="ap-permissions-title">权限管理</span>
    </header>

    <div class="ap-permissions-body">
      <!-- 权限列表 -->
      <div class="ap-pcard">
        <h3 class="ap-psection"><i class="fas fa-shield-alt"></i> 系统权限</h3>
        <p class="ap-psub">在安卓系统中，以下权限需要你主动授权后才能使用对应功能。</p>

        <div
          v-for="item in permissionItems"
          :key="item.key"
          class="ap-pitem"
        >
          <div class="ap-pitem-icon" :style="{ background: item.color }">
            <i :class="item.icon"></i>
          </div>
          <div class="ap-pitem-info">
            <div class="ap-pitem-label">{{ item.label }}</div>
            <div class="ap-pitem-desc">{{ item.desc }}</div>
          </div>
          <div class="ap-pitem-control">
            <span :class="['ap-pstate', status[item.key] ? 'granted' : 'denied']">
              <i :class="status[item.key] ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>
              {{ status[item.key] ? '已授权' : '未授权' }}
            </span>
            <button
              v-if="!status[item.key]"
              class="ap-grant"
              :disabled="requesting[item.key]"
              @click="grantItem(item.key)"
            >
              <i :class="requesting[item.key] ? 'fas fa-spinner fa-spin' : 'fas fa-plus-circle'"></i>
              {{ requesting[item.key] ? '请求中' : '授权' }}
            </button>
          </div>
        </div>
      </div>

      <!-- 一次性全部授权 -->
      <div class="ap-pcard">
        <h3 class="ap-psection"><i class="fas fa-bolt"></i> 快速授权</h3>
        <div class="ap-pitem">
          <div class="ap-pitem-icon" :style="{ background: '#6366f1' }">
            <i class="fas fa-hand-pointer"></i>
          </div>
          <div class="ap-pitem-info">
            <div class="ap-pitem-label">授权所有权限</div>
            <div class="ap-pitem-desc">一次性请求全部系统权限</div>
          </div>
          <div class="ap-pitem-control">
            <button class="ap-grant" :disabled="requestingAll" @click="grantAll">
              <i :class="requestingAll ? 'fas fa-spinner fa-spin' : 'fas fa-plus-circle'"></i>
              {{ requestingAll ? '请求中' : '全部授权' }}
            </button>
          </div>
        </div>
      </div>

      <!-- 刷新状态 -->
      <button class="ap-refresh" @click="load">
        <i class="fas fa-sync-alt"></i> 刷新权限状态
      </button>
    </div>

    <!-- 轻提示 -->
    <transition name="toast">
      <div v-if="toast.visible" class="ap-toast" :class="`is-${toast.type}`">
        <i :class="toast.type === 'error' ? 'fas fa-circle-exclamation' : 'fas fa-circle-check'"></i>
        <span>{{ toast.text }}</span>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount } from 'vue'
import { isAndroidApp } from '@/js/common/env.js'
import {
  PERMISSION_KEYS,
  queryPermissions,
  requestPermissions,
  onPermissionsChange,
} from '@/js/common/lifecycle.js'

const emit = defineEmits(['close'])

const toast = ref({ visible: false, text: '', type: 'info' })
let toastTimer = null

function showToast(text, type = 'info') {
  toast.value = { visible: true, text, type }
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value.visible = false
  }, 2000)
}

/** 权限条目展示配置 */
const permissionItems = [
  {
    key: PERMISSION_KEYS.MICROPHONE,
    label: '麦克风',
    desc: '用于语音通话与录音',
    icon: 'fas fa-microphone',
    color: 'linear-gradient(135deg,#f59e0b,#d97706)',
  },
  {
    key: PERMISSION_KEYS.CAMERA,
    label: '摄像头',
    desc: '用于视频通话与拍摄',
    icon: 'fas fa-video',
    color: 'linear-gradient(135deg,#10b981,#059669)',
  },
  {
    key: PERMISSION_KEYS.STORAGE,
    label: '存储',
    desc: '用于读取照片、视频和文件',
    icon: 'fas fa-folder-open',
    color: 'linear-gradient(135deg,#4299e1,#3182ce)',
  },
  {
    key: PERMISSION_KEYS.LOCATION,
    label: '位置',
    desc: '用于获取设备定位信息',
    icon: 'fas fa-map-marker-alt',
    color: 'linear-gradient(135deg,#8b5cf6,#7c3aed)',
  },
  {
    key: PERMISSION_KEYS.NOTIFICATION,
    label: '通知',
    desc: '用于接收消息推送提醒',
    icon: 'fas fa-bell',
    color: 'linear-gradient(135deg,#ef4444,#dc2626)',
  },
]

/** 当前授权状态（逻辑键 -> bool） */
const status = reactive({})
/** 各权限是否正在请求 */
const requesting = reactive({})
/** 是否正在请求全部授权 */
const requestingAll = ref(false)

async function load() {
  const next = await queryPermissions()
  Object.keys(next).forEach((k) => (status[k] = next[k]))
}

async function grantItem(key) {
  if (requesting[key]) return
  requesting[key] = true
  try {
    await requestPermissions([key])
    // 授权结果由原生经 onPermissionsChange 推送，这里不重复刷新
  } catch (e) {
    console.error('[AppPermissions] 请求权限失败:', key, e)
    showToast('请求权限失败，请重试', 'error')
  } finally {
    requesting[key] = false
  }
}

async function grantAll() {
  if (requestingAll.value) return
  requestingAll.value = true
  try {
    await requestPermissions(permissionItems.map((i) => i.key))
  } catch (e) {
    console.error('[AppPermissions] 请求全部权限失败:', e)
    showToast('请求权限失败，请重试', 'error')
  } finally {
    requestingAll.value = false
  }
}

let offPermissions = null

onMounted(() => {
  load()
  // 原生授权结果推送 → 刷新状态
  offPermissions = onPermissionsChange((next) => {
    Object.keys(next).forEach((k) => (status[k] = next[k]))
  })
})

onBeforeUnmount(() => {
  if (offPermissions) offPermissions()
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<style scoped>
.ap-permissions {
  /* 渲染在 AppMain 内容区内：绝对定位填充内容区（上方头部、下方导航保留） */
  position: absolute;
  inset: 0;
  bottom: calc(56px + env(safe-area-inset-bottom, 0px));
  z-index: 100;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}

/* 顶部栏 */
.ap-permissions-head {
  flex: 0 0 auto;
  height: 52px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 12px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.04);
}
.ap-back {
  width: 34px;
  height: 34px;
  border: none;
  background: #f1f5f9;
  border-radius: 50%;
  color: #1f2d3d;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-back:active {
  background: #e2e8f0;
}
.ap-permissions-title {
  font-size: 16px;
  font-weight: 700;
  color: #1f2d3d;
}

/* 内容区 */
.ap-permissions-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ap-pcard {
  background: #fff;
  border-radius: 14px;
  padding: 16px;
}
.ap-psection {
  margin: 0 0 6px;
  font-size: 15px;
  font-weight: 700;
  color: #1f2d3d;
  display: flex;
  align-items: center;
  gap: 8px;
}
.ap-psection i {
  color: #64748b;
}
.ap-psub {
  margin: 0 0 12px;
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.5;
}

/* 权限条目 */
.ap-pitem {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px solid #f8fafc;
}
.ap-pitem:last-child {
  border-bottom: none;
}
.ap-pitem-icon {
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 15px;
}
.ap-pitem-info {
  flex: 1;
  min-width: 0;
}
.ap-pitem-label {
  font-size: 14px;
  font-weight: 600;
  color: #1f2d3d;
}
.ap-pitem-desc {
  margin-top: 2px;
  font-size: 12px;
  color: #94a3b8;
}

.ap-pitem-control {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.ap-pstate {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
}
.ap-pstate.granted {
  background: #ecfdf5;
  color: #059669;
}
.ap-pstate.denied {
  background: #fef2f2;
  color: #dc2626;
}

.ap-grant {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 12px;
  border: 1px solid #a7f3d0;
  background: #ecfdf5;
  border-radius: 8px;
  font-size: 12px;
  color: #059669;
  cursor: pointer;
}
.ap-grant:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.ap-grant:hover:not(:disabled) {
  background: #d1fae5;
}

.ap-refresh {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 12px;
  background: #fff;
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  font-size: 13px;
  color: #475569;
  cursor: pointer;
}
.ap-refresh:active {
  background: #f8fafc;
}

/* Toast */
.ap-toast {
  position: fixed;
  left: 50%;
  bottom: calc(84px + env(safe-area-inset-bottom, 0px));
  transform: translateX(-50%);
  z-index: 600;
  max-width: 78%;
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
.ap-toast.is-error {
  background: rgba(185, 28, 28, 0.94);
}

.toast-enter-active,
.toast-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translateX(-50%) translateY(8px);
}
</style>