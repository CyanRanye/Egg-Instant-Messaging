<template>
  <div class="auto-login" :class="{ 'auto-login--form': phase === 'form' }">
    <div class="auto-card" :class="{ 'auto-card--form': phase === 'form' }">
      <div v-if="phase !== 'form'" class="auto-bar">
        <img src="@/img/头像.png" alt="EIM" class="auto-logo">
        <button
          v-if="phase !== 'loading'"
          type="button"
          class="auto-back"
          title="返回账号列表"
          @click="goSelector"
        >
          <i class="fas fa-chevron-left"></i>
          <span>账号列表</span>
        </button>
      </div>
      <div v-else class="auto-bar auto-bar--form">
        <button type="button" class="auto-back" title="返回账号列表" @click="goSelector">
          <i class="fas fa-chevron-left"></i>
          <span>返回账号选择</span>
        </button>
      </div>

      <template v-if="phase === 'loading'">
        <div class="auto-avatar">
          <img v-if="avatar" :src="avatar" :alt="displayName">
          <span v-else>{{ displayName.charAt(0).toUpperCase() }}</span>
        </div>
        <h1 class="auto-title">{{ displayName }}</h1>
        <p class="auto-sub">
          <i class="fas fa-circle-notch fa-spin"></i>
          正在自动登录...
        </p>
      </template>

      <template v-else-if="phase === 'failed'">
        <div class="auto-avatar failed">
          <i class="fas fa-exclamation-triangle"></i>
        </div>
        <h1 class="auto-title">自动登录失败</h1>
        <p class="auto-sub fail-text">{{ failReason }}</p>
        <div class="auto-actions">
          <button type="button" class="btn primary" @click="retry">
            <i class="fas fa-redo"></i>
            重试
          </button>
          <button type="button" class="btn ghost" @click="usePassword">改用密码登录</button>
        </div>
      </template>

      <!-- 凭据失效时不再跳登录页，直接在本窗口原地重登：同分区、同窗口，登完即进主界面 -->
      <template v-else>
        <div class="auto-form">
          <DesktopAuthPanel initial-mode="login" :on-after-login="onAfterLogin" />
        </div>
        <!-- 失效原因放在表单下方一行，不占表单本身的高度，版式与「添加账号」完全一致 -->
        <p class="auto-msg">{{ notice }}</p>
      </template>
    </div>
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import DesktopAuthPanel from '@/components/DesktopAuthPanel.vue'
import { saveAccountToDevice } from '@/js/common/account-save.js'
import { bootstrapAuth, BootstrapResult } from '@/js/common/token-manager.js'
import { getAdminProfile } from '@/api/AutoLogin.js'

const router = useRouter()
const route = useRoute()
// 「用这个账号进控制台」：窗口先隐藏，管理员身份验过了才显示
const consoleTarget = route.query.to === 'admin'

const phase = ref('loading')
const displayName = ref('正在恢复登录')
const avatar = ref('')
const failReason = ref('')
const notice = ref('登录凭据已失效，请重新登录')

/**
 * 需要用户动手时（失效重登 / 自动登录失败）把窗口缩成登录窗尺寸：
 * 整屏窗口里放一张小卡片既空荡，也容易让人以为主界面卡住了。
 * 登录成功后再放回最大化（见 onAfterLogin）。
 */
function setCompact(on) {
  const e = window.electronAPI
  if (e && e.setWindowCompact) e.setWindowCompact(on).catch(() => {})
}
watch(phase, (p) => {
  if (p === 'form' || p === 'failed') setCompact(true)
})

/**
 * 失效提示的措辞
 * 服务端对「被顶号」与「自然过期」都只回 401（旧 refreshToken 被覆盖后一律判定无效），
 * 所以不能硬说成过期，也不能断言被顶号，用「可能已在其他设备登录」覆盖两种可能
 */
function expiredNotice(cause) {
  const who = displayName.value || '该账号'
  if (cause === 'no_credential') return `${who}在本机的登录信息已清理，请重新登录`
  return `${who}的登录状态已失效，可能已在其他设备登录，请重新登录`
}

/** 精确读取本窗口对应的账号展示信息（主进程按窗口标记的 accountId 查表） */
async function resolveAccount() {
  try {
    if (!window.electronAPI || !window.electronAPI.getCurrentAccount) return
    const account = await window.electronAPI.getCurrentAccount()
    if (account) {
      displayName.value = account.nickname || account.username || displayName.value
      avatar.value = account.avatar || ''
    }
  } catch (e) {
    console.error('[自动登录] 读取账号信息失败:', e)
  }
}

async function autoLogin() {
  phase.value = 'loading'
  if (consoleTarget) return enterConsole()
  try {
    const { result, cause } = await bootstrapAuth()
    if (result === BootstrapResult.OK) {
      // 失败态里点「重试」成功时窗口还停在小尺寸，进主界面前先放回最大化
      setCompact(false)
      router.replace('/logging')
      return
    }
    if (result === BootstrapResult.NO_CREDENTIAL) {
      // 凭据没了：原地展开登录表单，不打断用户
      notice.value = expiredNotice(cause)
      phase.value = 'form'
      return
    }
    failReason.value = '暂时无法连接服务器，请检查网络后重试。'
    console.warn('[自动登录] 失败，原因:', cause)
    phase.value = 'failed'
  } catch (e) {
    console.error('[自动登录] 异常:', e)
    failReason.value = '自动登录过程出现异常，请重新登录。'
    phase.value = 'failed'
  }
}

/**
 * 用当前账号进控制台
 * 窗口此刻是隐藏的：登录态有效且确实是管理员才显示，否则关窗回账号列表说明原因
 */
async function enterConsole() {
  try {
    const { result, cause } = await bootstrapAuth()
    if (result !== BootstrapResult.OK) {
      console.warn('[进入控制台] 登录态不可用:', cause)
      return denyConsole(result === BootstrapResult.NO_CREDENTIAL ? 'expired' : 'network')
    }

    try {
      await getAdminProfile()
    } catch (e) {
      // 403：该账号没有管理员身份；401：会话已失效；fetch 抛 TypeError 表示网络异常
      if (e instanceof TypeError) return denyConsole('network')
      return denyConsole(e.status === 401 ? 'expired' : 'not-admin')
    }

    await router.replace('/admin')
    if (window.electronAPI && window.electronAPI.revealWindow) {
      await window.electronAPI.revealWindow()
    }
  } catch (e) {
    console.error('[进入控制台] 异常:', e)
    denyConsole('network')
  }
}

function denyConsole(reason) {
  const eapi = window.electronAPI
  if (eapi && eapi.consoleDenied) {
    eapi.consoleDenied(reason)
    return
  }
  router.replace('/login')
}

function retry() {
  autoLogin()
}

function usePassword() {
  notice.value = `${displayName.value}，请重新登录`
  phase.value = 'form'
}

/** 原地重登成功了：把窗口放回主界面尺寸，再继续进主界面 */
async function onAfterLogin(uname) {
  await saveAccountToDevice(uname)
  setCompact(false)
}

async function goSelector() {
  try {
    if (window.electronAPI && window.electronAPI.backToSelector) {
      await window.electronAPI.backToSelector()
    } else {
      router.replace('/login')
    }
  } catch (e) {
    console.error('[自动登录] 返回账号列表失败:', e)
    router.replace('/login')
  }
}

onMounted(async () => {
  await resolveAccount()
  autoLogin()
})
</script>

<style scoped>
.auto-login {
  --line: #edeff3;

  box-sizing: border-box;
  width: 100%;
  height: 100%;
  min-height: 100vh;
  padding: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  background:
    radial-gradient(680px 420px at 88% -10%, rgba(56, 189, 248, 0.22), transparent 62%),
    radial-gradient(620px 420px at 0% 20%, rgba(14, 165, 233, 0.14), transparent 64%),
    linear-gradient(180deg, #ffffff 0%, #f0f8ff 46%, #eaf5ff 100%);
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: #1f2430;
  user-select: none;
}
/* 表单态沿用桌面登录页的 12px 外边距，让卡片与「添加账号」完全同尺寸 */
.auto-login--form {
  padding: 12px;
  align-items: stretch;
}

.auto-card {
  width: 100%;
  max-width: 424px;
  max-height: calc(100vh - 40px);
  box-sizing: border-box;
  padding: 22px 24px 24px;
  display: flex;
  flex-direction: column;
  align-items: center;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 20px;
  box-shadow: 0 18px 48px rgba(15, 23, 42, 0.1);
  overflow: hidden;
}
.auto-card--form {
  align-items: stretch;
  height: 100%;
  max-height: none;
  padding: 26px 24px 18px;
}

.auto-bar {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18px;
  flex: 0 0 auto;
}
/* 表单态：66px 的头部区只放一颗返回胶囊，和「添加账号」完全一致 */
.auto-bar--form {
  height: 66px;
  margin-bottom: 0;
  justify-content: flex-start;
}
.auto-logo {
  width: 36px;
  height: 36px;
  border-radius: 11px;
}
.auto-back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 12px 0 9px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: #fff;
  color: #8a91a0;
  font-size: 12.5px;
  cursor: pointer;
  transition: color 0.16s, border-color 0.16s, background 0.16s;
}
.auto-back i { font-size: 10px; }
.auto-back:hover {
  color: #2f6bff;
  border-color: #cdddfb;
  background: #f7faff;
}

.auto-avatar {
  width: 72px;
  height: 72px;
  border-radius: 50%;
  overflow: hidden;
  background: linear-gradient(135deg, #7fb8f5, #4a90dd);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 30px;
  font-weight: 600;
  margin: 8px 0 16px;
}
.auto-avatar img { width: 100%; height: 100%; object-fit: cover; }
.auto-avatar.failed { background: #fff3e8; color: #e08a2e; }

.auto-title { margin: 0; font-size: 19px; font-weight: 600; color: #1d3a5c; }
.auto-sub { margin: 10px 0 0; font-size: 13.5px; color: #7a8ba0; }
.auto-sub i { margin-right: 6px; }
.fail-text { line-height: 1.6; text-align: center; color: #a06a4a; }

.auto-actions {
  margin-top: 24px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}
.btn {
  width: 100%;
  height: 40px;
  border-radius: 9px;
  font-size: 14px;
  cursor: pointer;
  border: 1px solid transparent;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}
.btn.primary { background: #3f8ce0; color: #fff; }
.btn.primary:hover { background: #3379c8; }
.btn.ghost { background: #fff; border-color: #cddced; color: #3974b8; }
.btn.ghost:hover { background: #f4f9ff; }

.auto-msg {
  margin: 8px 0 0;
  flex: 0 0 auto;
  text-align: center;
  font-size: 12px;
  color: #a06a2a;
}

.auto-form {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
</style>
