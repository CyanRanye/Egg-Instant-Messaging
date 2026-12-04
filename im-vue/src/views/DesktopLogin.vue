<template>
  <div class="dl" :class="{ leaving }">
    <div class="dl-card">
      <!-- 头部区高度固定：账号态显示问候语，表单态换成返回条，两者交叉淡入，切换时不跳动 -->
      <header class="dl-head">
        <Transition name="head" mode="out-in">
          <div v-if="view !== 'form'" key="greet" class="dl-greet">
            <img class="dl-logo" :src="logo" alt="EIM">
            <div class="dl-head-text">
              <h1>{{ greeting }}</h1>
              <p>{{ headHint }}</p>
            </div>
          </div>

          <div v-else key="bar" class="dl-bar">
            <button type="button" class="dl-back" @click="toList">
              <i class="fas fa-chevron-left"></i>
              <span>{{ accounts.length ? '返回账号选择' : '返回' }}</span>
            </button>
          </div>
        </Transition>
      </header>

      <div class="dl-body">
        <div v-if="!loaded" class="dl-loading">
          <i class="fas fa-circle-notch fa-spin"></i>
        </div>
        <Transition v-else name="view">
          <!-- 有账号：账号列表 -->
          <div v-if="view === 'accounts'" key="accounts" class="dl-view">
            <div class="dl-list">
              <div class="dl-rows">
              <div
                v-for="acc in accounts"
                :key="acc.id"
                class="dl-row"
                :class="{ busy: busyId === acc.id, pending: acc.id === autoTargetId }"
                @click="onSelect(acc)"
              >
                <div class="dl-avatar-wrap">
                  <div class="dl-avatar">
                    <img v-if="acc.avatar" :src="acc.avatar" :alt="acc.nickname || acc.username">
                    <span v-else>{{ initialOf(acc) }}</span>
                  </div>
                  <!-- 3 秒倒计时：头像外圈扫一圈进度环，QQ 登录窗那种「正在进入」的观感 -->
                  <svg v-if="acc.id === autoTargetId" class="dl-ring" viewBox="0 0 48 48" aria-hidden="true">
                    <circle class="dl-ring-track" cx="24" cy="24" r="22" />
                    <circle class="dl-ring-bar" cx="24" cy="24" r="22" />
                  </svg>
                </div>
                <div class="dl-row-text">
                  <div class="dl-row-name">{{ acc.nickname || acc.username }}</div>
                  <div class="dl-row-id">
                    <template v-if="acc.id === autoTargetId">{{ autoText }}</template>
                    <template v-else>
                      <span class="dl-row-acc">{{ acc.username }}</span>
                      <span v-if="verifyingId === acc.id" class="dl-verify">
                        <i class="fas fa-circle-notch fa-spin"></i>验证中
                      </span>
                      <button
                        v-else
                        type="button"
                        class="dl-console"
                        title="用该账号进入管理控制台"
                        @click.stop="onConsole(acc)"
                      >
                        <i class="fas fa-desktop"></i>
                        <span>控制台</span>
                      </button>
                    </template>
                  </div>
                </div>
                <button
                  v-if="acc.id === autoTargetId"
                  type="button"
                  class="dl-cancel"
                  @click.stop="cancelAuto"
                >
                  取消
                </button>
                <template v-else>
                  <button
                    type="button"
                    class="dl-auto"
                    :class="{ on: acc.id === defaultId }"
                    role="checkbox"
                    :aria-checked="acc.id === defaultId"
                    :disabled="!!busyId"
                    title="开机启动时跳过账号选择，直接用该账号登录"
                    @click.stop="onToggleDefault(acc)"
                  >
                    <span class="dl-auto-box"><i class="fas fa-check"></i></span>
                    <span>下次自动登录</span>
                  </button>
                  <button
                    type="button"
                    class="dl-del"
                    title="移除此账号"
                    :disabled="!!busyId"
                    @click.stop="onRemove(acc)"
                  >
                    <i class="fas fa-times"></i>
                  </button>
                </template>
              </div>
              </div>
            </div>

            <button type="button" class="dl-add-row" :disabled="!!busyId" @click="toForm">
              <i class="fas fa-plus"></i>
              <span>添加账号</span>
            </button>
          </div>

          <!-- 无账号：一个大 + 号 -->
          <div v-else-if="view === 'empty'" key="empty" class="dl-view dl-view--empty">
            <button type="button" class="dl-plus" @click="toForm">
              <i class="fas fa-plus"></i>
            </button>
            <p class="dl-plus-title">添加账号</p>
          </div>

          <!-- 表单：桌面端独立实现，不与 Web 登录页共用组件 -->
          <div v-else key="form" class="dl-view dl-view--form">
            <DesktopAuthPanel :on-after-login="onAfterLogin" />
          </div>
        </Transition>
      </div>

      <p v-if="message" class="dl-msg" :class="{ error: messageError }">{{ message }}</p>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import DesktopAuthPanel from '@/components/DesktopAuthPanel.vue'
import { saveAccountToDevice } from '@/js/common/account-save.js'
import logo from '@/img/头像.png'

const accounts = ref([])
const defaultId = ref('')
const busyId = ref('')
const view = ref('empty')
const loaded = ref(false)
const message = ref('')
const messageError = ref(false)

// 自动登录的 3 秒缓冲：给用户反应时间，别让他来不及看清就成了别的账号
const AUTO_WAIT = 3
const autoTargetId = ref('')
const countdown = ref(0)
const leaving = ref(false)
const verifyingId = ref('')
let autoTimer = null
let verifyTimer = null
let autoArmed = false
let offConsoleDenied = null

const autoText = computed(() =>
  leaving.value ? '正在进入…' : `${countdown.value} 秒后自动登录`
)

const eapi = () => window.electronAPI

// 问候语 + 配套的一句话：与时间对应，账号页与空态共用
const greetingInfo = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return { title: '夜深了', desc: '早点休息对身体更好哦' }
  if (h < 8) return { title: '晨光熹微', desc: '今天也是元气满满的一天呢' }
  if (h < 11.5) return { title: '上午好', desc: '消息已整装待发，随时准备为您传递' }
  if (h < 13.67) return { title: '中午好', desc: '午休时间，别忘了回复重要消息' }
  if (h < 17) return { title: '下午好', desc: '高效沟通可以事半功倍' }
  if (h < 19) return { title: '傍晚好', desc: '忙碌了一天，和朋友分享今日趣事吧' }
  if (h < 22) return { title: '晚上好', desc: '夜晚的时光，最适合和重要的人聊聊天了' }
  return { title: '夜深了', desc: '早点休息对身体更好哦' }
})

const greeting = computed(() => greetingInfo.value.title)
const headHint = computed(() => greetingInfo.value.desc)

function notify(text, isError = false) {
  message.value = text
  messageError.value = isError
}

function initialOf(acc) {
  return String(acc.nickname || acc.username || '?').charAt(0).toUpperCase()
}

/** 读取账号表与「启动时自动登录」的账号 */
async function loadAccounts(silent = false) {
  try {
    if (eapi() && eapi().getAccounts) {
      accounts.value = (await eapi().getAccounts()) || []
    }
    if (eapi() && eapi().getDefaultAccount) {
      defaultId.value = (await eapi().getDefaultAccount()) || ''
    }
  } catch (e) {
    console.error('[桌面登录] 读取账号表失败:', e)
    if (!silent) notify('读取账号列表失败', true)
    return
  } finally {
    // 首帧不能先闪一个「大 + 号」再变成列表：读完才渲染主体
    loaded.value = true
  }

  // 只在用户没主动进表单时，按账号数量决定展示哪一屏
  if (view.value !== 'form') {
    view.value = accounts.value.length ? 'accounts' : 'empty'
  }
}

function toList() {
  message.value = ''
  view.value = accounts.value.length ? 'accounts' : 'empty'
}

function toForm() {
  if (busyId.value) return
  cancelAuto()
  message.value = ''
  view.value = 'form'
}

function clearAutoTimer() {
  if (autoTimer) {
    clearInterval(autoTimer)
    autoTimer = null
  }
}

/** 取消这次自动登录：只回退到普通账号列表，不影响「下次自动登录」的勾选 */
function cancelAuto() {
  clearAutoTimer()
  if (!autoTargetId.value) return
  autoTargetId.value = ''
  countdown.value = 0
  leaving.value = false
  if (eapi() && eapi().cancelAutoLogin) {
    eapi().cancelAutoLogin().catch(() => {})
  }
}

/**
 * 启动 3 秒倒计时
 * 期间用户点「取消」或直接点别的账号都会中止，保证用户有反应时间
 */
function armAutoLogin(acc) {
  clearAutoTimer()
  autoTargetId.value = acc.id
  countdown.value = AUTO_WAIT
  autoTimer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value > 0) return
    clearAutoTimer()
    enterAccount(acc)
  }, 1000)
}

/** 倒计时结束：卡片右收淡出（QQ 登录窗收起的观感），随后开主窗口 */
function enterAccount(acc) {
  leaving.value = true
  setTimeout(() => onSelect(acc), 260)
}

async function onSelect(acc) {
  if (busyId.value) return
  clearAutoTimer()
  busyId.value = acc.id
  try {
    const result = await eapi().launchAccount(acc.id)
    if (!result || !result.success) {
      notify((result && result.error) || '启动账号失败', true)
      busyId.value = ''
      // 没进去就退回账号列表，别让卡片停在「正在进入」
      leaving.value = false
      autoTargetId.value = ''
      countdown.value = 0
    }
    // 正常情况下本窗口由主进程关掉；若它复用了已有账号窗口、本页仍存活，
    // 必须把 busy 复位，否则整页按钮会一直处于禁用状态（看起来像卡死）
    if (result && result.reused) {
      busyId.value = ''
      loadAccounts(true)
    }
  } catch (e) {
    console.error('[桌面登录] 启动账号失败:', e)
    notify('启动账号失败，请重试', true)
    busyId.value = ''
    leaving.value = false
    autoTargetId.value = ''
    countdown.value = 0
  }
}

/**
 * 用这个账号进控制台
 * 主进程会先开一个隐藏窗口验「登录态 + 管理员身份」：验过就接管并关掉本页，
 * 验不过会推 console-denied 回来，这里提示原因
 */
async function onConsole(acc) {
  if (busyId.value || verifyingId.value) return
  cancelAuto()
  message.value = ''
  verifyingId.value = acc.id

  try {
    const e = eapi()
    if (!e || !e.launchConsole) throw new Error('当前版本不支持')
    const result = await e.launchConsole(acc.id)
    if (!result || !result.success) throw new Error((result && result.error) || '进入控制台失败')
    // 校验结果回来之前保持「正在验证」，兜底 12 秒后恢复按钮
    if (verifyTimer) clearTimeout(verifyTimer)
    verifyTimer = setTimeout(() => { verifyingId.value = '' }, 12000)
  } catch (err) {
    console.error('[桌面登录] 进入控制台失败:', err)
    verifyingId.value = ''
    notify(err.message || '进入控制台失败，请重试', true)
  }
}

/** 控制台校验未通过：把原因翻译成人话 */
function onConsoleDenied(payload) {
  if (verifyTimer) {
    clearTimeout(verifyTimer)
    verifyTimer = null
  }
  verifyingId.value = ''
  const reason = payload && payload.reason
  if (reason === 'expired') notify('该账号登录状态已失效，请重新登录后再试', true)
  else if (reason === 'timeout') notify('进入控制台超时，请重试', true)
  else if (reason === 'network') notify('网络异常，暂时无法进入控制台', true)
  else notify('该账号不是管理员', true)
}

async function onToggleDefault(acc) {
  if (busyId.value) return
  cancelAuto()
  const next = acc.id === defaultId.value ? '' : acc.id
  try {
    const result = await eapi().setDefaultAccount(next)
    if (!result || !result.success) throw new Error('保存失败')
    // 主进程会校验账号是否仍存在，以它返回的结果为准
    defaultId.value = result.accountId || ''
    notify(next ? `下次启动自动登录：${acc.nickname || acc.username}` : '已取消自动登录')
  } catch (e) {
    console.error('[桌面登录] 设置自动登录失败:', e)
    notify('设置失败，请重试', true)
  }
}

async function onRemove(acc) {
  if (busyId.value) return
  cancelAuto()
  const name = acc.nickname || acc.username
  if (!window.confirm(`确定移除账号「${name}」吗？\n该账号将不再出现在列表中，本地登录凭据会被清除。`)) return

  busyId.value = acc.id
  try {
    const result = await eapi().removeAccount(acc.id)
    if (!result || !result.success) throw new Error('移除失败')
    accounts.value = accounts.value.filter(a => a.id !== acc.id)
    if (defaultId.value === acc.id) defaultId.value = ''
    notify('已移除账号')
    if (!accounts.value.length) view.value = 'empty'
  } catch (e) {
    console.error('[桌面登录] 移除账号失败:', e)
    notify('移除账号失败，请重试', true)
  } finally {
    // 必须解除忙碌态，否则整页按钮会一直禁用
    busyId.value = ''
  }
}

/**
 * 登录成功回调：本机登录过的账号一律入列表
 * 勾了「下次自动登录」的，顺手设成本机启动账号（等于以前的记住我）
 */
async function onAfterLogin(uname, { remember } = {}) {
  const result = await saveAccountToDevice(uname)
  if (!remember) return
  const accountId = result && result.account && result.account.id
  if (!accountId) return
  try {
    await eapi().setDefaultAccount(accountId)
  } catch (e) {
    console.error('[桌面登录] 设置下次自动登录失败:', e)
  }
}

/** 窗口重新获得焦点时静默刷新，账号从其他窗口新增后这里能立刻看到 */
function refreshOnFocus() {
  if (busyId.value || view.value === 'form') return
  loadAccounts(true)
}

/** 启动时带了自动登录目标：亮完账号列表就开始 3 秒倒计时（只倒一次） */
async function armAutoLoginIfNeeded() {
  if (autoArmed) return
  autoArmed = true
  const e = eapi()
  if (!e || !e.getAutoLogin) return

  let targetId = ''
  try {
    targetId = (await e.getAutoLogin()) || ''
  } catch (err) {
    console.error('[桌面登录] 读取自动登录目标失败:', err)
    return
  }
  if (!targetId) return
  const acc = accounts.value.find(a => a.id === targetId)
  if (!acc) return
  armAutoLogin(acc)
}

onMounted(async () => {
  await loadAccounts()
  armAutoLoginIfNeeded()
  window.addEventListener('focus', refreshOnFocus)

  const e = eapi()
  if (e && e.onConsoleDenied) offConsoleDenied = e.onConsoleDenied(onConsoleDenied)
  // 本页可能是为「控制台校验失败」才被重新拉起的，主动取一次原因
  if (e && e.takeConsoleDenial) {
    e.takeConsoleDenial()
      .then((denial) => { if (denial) onConsoleDenied(denial) })
      .catch(() => {})
  }
})

onUnmounted(() => {
  clearAutoTimer()
  if (verifyTimer) clearTimeout(verifyTimer)
  if (offConsoleDenied) offConsoleDenied()
  window.removeEventListener('focus', refreshOnFocus)
})
</script>

<style scoped>
.dl {
  --accent: #2f6bff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --line: #edeff3;
  --hover: #f4f5f8;

  box-sizing: border-box;
  width: 100%;
  height: 100%;
  padding: 12px;
  display: flex;
  align-items: stretch;
  justify-content: center;
  background:
    radial-gradient(680px 420px at 88% -10%, rgba(56, 189, 248, 0.22), transparent 62%),
    radial-gradient(620px 420px at 0% 20%, rgba(14, 165, 233, 0.14), transparent 64%),
    linear-gradient(180deg, #ffffff 0%, #f0f8ff 46%, #eaf5ff 100%);
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--text);
  user-select: none;
  overflow: hidden;
}

.dl-card {
  position: relative;
  box-sizing: border-box;
  width: 100%;
  max-width: 424px;
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 26px 24px 18px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 20px;
  box-shadow: 0 18px 48px rgba(15, 23, 42, 0.1);
  overflow: hidden;
  transition: transform 0.26s cubic-bezier(0.4, 0, 0.2, 1), opacity 0.26s ease;
}

.dl-head {
  position: relative;
  flex: 0 0 auto;
  height: 66px;
  box-sizing: border-box;
}
.dl-greet,
.dl-bar {
  position: absolute;
  inset: 0 2px;
  display: flex;
  align-items: center;
}
.dl-greet { gap: 12px; }
.dl-logo {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  flex: 0 0 auto;
}
.dl-head-text h1 {
  margin: 0;
  font-size: 19px;
  font-weight: 600;
  letter-spacing: 0.2px;
}
.dl-head-text p {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--text-2);
}

.dl-back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 12px 0 9px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: #fff;
  color: var(--text-2);
  font-size: 12.5px;
  cursor: pointer;
  transition: color 0.16s, border-color 0.16s, background 0.16s;
}
.dl-back i { font-size: 10px; }
.dl-back:hover {
  color: var(--accent);
  border-color: #cdddfb;
  background: #f7faff;
}
.dl-body {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

/* 三个视图叠在同一块区域上做交叉淡入，切换时不会先把内容抽空再塞进来 */
.dl-view {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.dl-loading {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #b3bdca;
  font-size: 22px;
}

/* 账号列表：可滚动，条目间距紧凑 */
.dl-list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
  scrollbar-width: thin;
  margin: 0 -4px;
  padding: 0 4px;
}
/* 账号少时整组垂直居中，账号多时自动贴顶滚动（auto 外边距在溢出时会归零） */
.dl-rows {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  margin: auto 0;
}
.dl-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border-radius: 12px;
  cursor: pointer;
  transition: background 0.15s;
}
.dl-row + .dl-row { margin-top: 2px; }
.dl-row:hover { background: var(--hover); }
.dl-row.busy { opacity: 0.5; pointer-events: none; }

.dl-avatar {
  width: 42px;
  height: 42px;
  flex: 0 0 42px;
  border-radius: 50%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #7fb8f5, #4a90dd);
  color: #fff;
  font-size: 17px;
  font-weight: 600;
}
.dl-avatar img { width: 100%; height: 100%; object-fit: cover; }

/* 倒计时进度环包住头像：环画在头像外侧，不被 overflow 裁掉 */
.dl-avatar-wrap {
  position: relative;
  width: 42px;
  height: 42px;
  flex: 0 0 42px;
}
.dl-ring {
  position: absolute;
  left: -5px;
  top: -5px;
  width: 52px;
  height: 52px;
  transform: rotate(-90deg);
  pointer-events: none;
  overflow: visible;
}
.dl-ring circle { fill: none; stroke-width: 2.4; }
.dl-ring-track { stroke: #e4ecfd; }
.dl-ring-bar {
  stroke: var(--accent);
  stroke-linecap: round;
  /* 2πr，r=22：一整圈正好 3 秒走完，和倒计时同步 */
  stroke-dasharray: 138.2;
  stroke-dashoffset: 138.2;
  animation: dl-ring-sweep 3s linear forwards;
}
@keyframes dl-ring-sweep {
  to { stroke-dashoffset: 0; }
}

/* 正在倒计时的账号：淡蓝底 + 内描边，避免加边框导致行高跳动 */
.dl-row.pending,
.dl-row.pending:hover {
  background: #f3f8ff;
  box-shadow: inset 0 0 0 1px #d8e5ff;
}
.dl-row.pending .dl-row-id {
  color: var(--accent);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.dl-cancel {
  flex: 0 0 auto;
  height: 26px;
  padding: 0 11px;
  border: 1px solid #d7e0ee;
  border-radius: 13px;
  background: #fff;
  color: #5b6270;
  font-size: 12px;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s, background 0.15s;
}
.dl-cancel:hover {
  color: var(--accent);
  border-color: #cdddfb;
  background: #f7faff;
}

/* 自动登录真的要进去了：卡片向右收起淡出（QQ 登录窗收起的观感） */
.dl.leaving .dl-card {
  transform: translateX(26px) scale(0.97);
  opacity: 0;
}

.dl-row-text {
  flex: 1;
  min-width: 0;
}
.dl-row-name {
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.dl-row-id {
  margin-top: 2px;
  min-height: 21px;
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 11.5px;
  color: var(--text-2);
  white-space: nowrap;
  overflow: hidden;
}
.dl-row-acc {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
}
/* 每个账号都有的「控制台」入口：小胶囊，比裸文字更像可点的按钮；
   margin-left:auto 让它贴着文字区右端，各账号长度不同也排成一列 */
.dl-console {
  flex: 0 0 auto;
  margin-left: auto;
  box-sizing: border-box;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 21px;
  padding: 0 8px;
  border: 1px solid #d9e6f8;
  border-radius: 6px;
  background: #f5f9ff;
  color: #3b74bd;
  font-size: 11px;
  line-height: 1;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s, color 0.15s, box-shadow 0.15s;
}
.dl-console i { font-size: 9px; }
.dl-console:hover {
  background: #eaf3ff;
  border-color: #b9d6f7;
  color: var(--accent);
  box-shadow: 0 2px 6px rgba(47, 107, 255, 0.14);
}
.dl-console:active { background: #e1edff; }
.dl-verify {
  flex: 0 0 auto;
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: #7d8899;
}
.dl-verify i { font-size: 10px; }
/* 「下次自动登录」：直接可见的勾选项，勾上即成为开机自动登录的账号 */
.dl-auto {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 26px;
  padding: 0 8px 0 6px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: #a3adbb;
  font-size: 10.5px;
  white-space: nowrap;
  cursor: pointer;
  transition: color 0.15s, background 0.15s, border-color 0.15s;
}
.dl-auto:hover { background: #eef4ff; color: var(--accent); }
.dl-auto.on { color: var(--accent); }
.dl-auto:disabled { cursor: default; }
.dl-auto-box {
  width: 14px;
  height: 14px;
  flex: 0 0 14px;
  border: 1.5px solid #cbd3e0;
  border-radius: 4px;
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.15s, border-color 0.15s;
}
.dl-auto-box i {
  font-size: 8px;
  color: #fff;
  opacity: 0;
  transform: scale(0.6);
  transition: opacity 0.15s, transform 0.15s;
}
.dl-auto.on .dl-auto-box {
  background: var(--accent);
  border-color: var(--accent);
}
.dl-auto.on .dl-auto-box i { opacity: 1; transform: scale(1); }

.dl-del {
  flex: 0 0 22px;
  width: 22px;
  height: 22px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: #cbd3e0;
  font-size: 11px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transition: opacity 0.15s, background 0.15s, color 0.15s;
}
.dl-row:hover .dl-del,
.dl-row:focus-within .dl-del { opacity: 1; }
.dl-del:hover { background: #ffecec; color: #e05252; }
.dl-del:disabled { cursor: default; }

.dl-add-row {
  margin-top: 10px;
  height: 42px;
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  border: 1px dashed #cbdff7;
  border-radius: 12px;
  background: #fbfdff;
  color: #3b74bd;
  font-size: 13.5px;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s;
}
.dl-add-row:hover { background: #f4f9ff; border-color: #a9c9ef; }
.dl-add-row:disabled { opacity: 0.5; cursor: default; }

/* 空态：一个大 + 号 */
.dl-view--empty {
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding-bottom: 24px;
}
.dl-plus {
  width: 96px;
  height: 96px;
  border-radius: 50%;
  border: 1.5px dashed #c4d9f3;
  background: #f8fbff;
  color: #8db4e3;
  font-size: 32px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.2s ease, border-color 0.2s, color 0.2s, background 0.2s;
}
.dl-plus:hover {
  transform: translateY(-2px) scale(1.03);
  border-color: var(--accent);
  color: var(--accent);
  background: #f2f8ff;
}
.dl-plus:active { transform: scale(0.98); }
.dl-plus-title {
  margin: 14px 0 0;
  font-size: 14.5px;
  font-weight: 600;
}
/* 表单态：桌面端独立表单自己控制内边距与底栏 */
.dl-view--form {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.dl-msg {
  margin: 8px 0 0;
  flex: 0 0 auto;
  min-height: 16px;
  text-align: center;
  font-size: 12px;
  color: #2f9e68;
}
.dl-msg.error { color: #d9534f; }

/* 状态切换：真正的交叉淡入（两个视图同时存在），带一点点位移与缩放，观感更连贯 */
.view-enter-active {
  transition: opacity 0.34s cubic-bezier(0.22, 1, 0.36, 1),
              transform 0.34s cubic-bezier(0.22, 1, 0.36, 1);
}
.view-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
  pointer-events: none;
}
.view-enter-from {
  opacity: 0;
  transform: translateY(14px) scale(0.985);
}
.view-leave-to {
  opacity: 0;
  transform: translateY(-6px) scale(0.995);
}

/* 头部：问候语与返回条交叉淡入，高度不变，切换时下方内容不跳动 */
.head-enter-active {
  transition: opacity 0.26s ease, transform 0.26s cubic-bezier(0.22, 1, 0.36, 1);
}
.head-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}
.head-enter-from {
  opacity: 0;
  transform: translateY(8px);
}
.head-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

@media (max-height: 680px) {
  .dl-card { padding: 18px 20px 12px; }
  .dl-head { height: 58px; }
  .dl-plus { width: 80px; height: 80px; font-size: 28px; }
}

@media (prefers-reduced-motion: reduce) {
  .dl-plus,
  .view-enter-active,
  .view-leave-active,
  .head-enter-active,
  .head-leave-active {
    transition-duration: 0.01ms !important;
  }
}
</style>
