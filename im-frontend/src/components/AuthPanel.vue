<template>
      <section class="form-side" :class="{ compact }">
        <!-- 扫码登录入口：只在密码/邮箱登录态显示，注册与控制台不干扰 -->
        <button
          v-if="mode === 'login' || mode === 'email'"
          type="button"
          class="qr-entry"
          :class="{ on: qrOpen }"
          title="扫码登录"
          @click="openQr"
        >
          <i class="fas fa-qrcode"></i>
        </button>

        <Transition name="qr-swap">
          <QrLoginPanel
            v-if="qrOpen"
            @close="qrOpen = false"
            @success="handleQrSuccess"
          />
        </Transition>

        <div class="form-inner" :class="swapDirClass">
        <div class="brand-mini" v-if="showBrandMini">
          <div class="brand-mark sm"><img class="brand-logo" :src="brandLogo" alt="EIM"></div>
          <div class="brand-name">EIM<span>即时通讯平台</span></div>
        </div>

        <!-- 标题：与表单同步交叉淡入淡出（不做 out-in，避免中途高度塌陷导致下方内容跳动） -->
        <div class="head-swap">
          <Transition name="mode-head">
            <header class="form-head" :key="mode">
              <h1 class="form-title">{{ modeTitle }}</h1>
              <p class="form-subtitle">{{ modeSubtitle }}</p>
            </header>
          </Transition>
        </div>

        <!-- 密码登录 / 邮箱验证码 / 控制台 三选一（常驻，滑块自滑动） -->
        <div class="seg" v-if="mode !== 'register'" :class="'pos-' + segIndex">
          <span class="seg-thumb" :class="'pos-' + segIndex"></span>
          <button type="button" class="seg-item" :class="{ on: mode === 'login' }" @click="switchTo('login')">密码登录</button>
          <button type="button" class="seg-item" :class="{ on: mode === 'email' }" @click="switchTo('email')">邮箱验证码</button>
          <button type="button" class="seg-item" :class="{ on: mode === 'admin' }" @click="switchTo('admin')">控制台</button>
        </div>

        <!-- 表单区：高度形变容器 + 真正的交叉过渡（旧页在上层淡出，新页同时在原位淡入） -->
        <div class="mode-swap" ref="swapRef">
          <Transition
            name="mode"
            @before-leave="onSwapBeforeLeave"
            @enter="onSwapEnter"
            @after-enter="onSwapSettle"
            @enter-cancelled="onSwapSettle"
            @leave-cancelled="onSwapSettle"
          >
        <div class="mode-panel" :key="mode">
          <!-- ===== 密码登录 ===== -->
          <template v-if="mode === 'login'">
            <form class="auth-form" @submit.prevent="handleLogin">
              <div class="field">
                <label class="field-label" for="loginUsername">账户号</label>
                <div class="control">
                  <i class="fas fa-user lead"></i>
                  <input
                    ref="loginUsernameRef"
                    id="loginUsername"
                    class="input"
                    type="text"
                    v-model="username"
                    placeholder="请输入账户号或邮箱"
                    autocomplete="username"
                    required
                    @input="filterInput"
                  >
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="loginPassword">密码</label>
                <div class="control">
                  <i class="fas fa-lock lead"></i>
                  <input
                    id="loginPassword"
                    class="input"
                    :type="showPassword ? 'text' : 'password'"
                    v-model="password"
                    placeholder="请输入密码"
                    autocomplete="current-password"
                    required
                    @input="filterPassword"
                  >
                  <button
                    type="button"
                    class="trail"
                    :title="showPassword ? '隐藏密码' : '显示密码'"
                    @click="showPassword = !showPassword"
                  >
                    <i :class="showPassword ? 'fas fa-eye-slash' : 'fas fa-eye'"></i>
                  </button>
                </div>
              </div>

              <div class="row-between">
                <label class="check" for="rememberMe">
                  <input type="checkbox" id="rememberMe" v-model="rememberMe">
                  <span>记住我</span>
                </label>
                <label class="check" v-if="showSaveAccount" for="saveAccount" title="保存到此设备后，启动时可从账号列表一键登录">
                  <input type="checkbox" id="saveAccount" v-model="saveAccount">
                  <span>保存账号到此设备</span>
                </label>
              </div>

              <label class="check agree">
                <input type="checkbox" id="agreeTerms" v-model="agreeTerms">
                <span>
                  我已阅读并同意
                  <a href="javascript:;" class="link" @click.prevent="openTerms('user')">《用户协议》</a>
                  和
                  <a href="javascript:;" class="link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
                </span>
              </label>

              <SlideCaptcha
                v-model="captchaPassed"
                :alert="captchaAlert"
                :verified-label="captchaVerifiedLabel"
                @verified="onCaptchaVerified"
              />

              <button type="submit" class="submit" :disabled="isLoading">
                <i class="fas fa-spinner fa-spin" v-if="isLoading"></i>
                {{ isLoading ? '登录中...' : '登 录' }}
              </button>

              <div class="msg" :class="resultClass">{{ resultMessage }}</div>
            </form>

            <div class="switch-row">
              <p class="switch-line">
                还没有账号？
                <a href="javascript:;" @click="switchTo('register')">立即注册</a>
              </p>
              <p class="switch-line">
                <a href="javascript:;" @click="goToOfficialSite">平台官网</a>
                <span class="site-hint">查看官网首页</span>
              </p>
            </div>
          </template>

          <!-- ===== 注册 ===== -->
          <template v-else-if="mode === 'register'">
            <form class="auth-form" @submit.prevent="handleRegister">
              <div class="field">
                <label class="field-label" for="regUsername">账户号</label>
                <div class="control">
                  <i class="fas fa-user lead"></i>
                  <input
                    ref="regUsernameRef"
                    id="regUsername"
                    class="input"
                    type="text"
                    v-model="username"
                    placeholder="字母、数字、下划线，注册后不可修改"
                    autocomplete="username"
                    required
                    @input="onUsernameInput"
                  >
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="regNickname">昵称</label>
                <div class="control">
                  <i class="fas fa-id-badge lead"></i>
                  <input
                    id="regNickname"
                    class="input"
                    type="text"
                    v-model="regNickname"
                    :placeholder="`最多 36 个字符${nicknameCount ? '（' + nicknameCount + '/36）' : ''}`"
                    autocomplete="nickname"
                    maxlength="36"
                  >
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="regPassword">密码</label>
                <div class="control">
                  <i class="fas fa-lock lead"></i>
                  <input
                    id="regPassword"
                    class="input"
                    :type="regShowPassword ? 'text' : 'password'"
                    v-model="password"
                    placeholder="请输入密码"
                    autocomplete="new-password"
                    required
                    @input="onPasswordInput"
                  >
                  <button
                    type="button"
                    class="trail"
                    :title="regShowPassword ? '隐藏密码' : '显示密码'"
                    @click="regShowPassword = !regShowPassword"
                  >
                    <i :class="regShowPassword ? 'fas fa-eye-slash' : 'fas fa-eye'"></i>
                  </button>
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="regConfirmPassword">确认密码</label>
                <div class="control">
                  <i class="fas fa-lock lead"></i>
                  <input
                    id="regConfirmPassword"
                    class="input"
                    :type="regShowPassword ? 'text' : 'password'"
                    v-model="confirmPassword"
                    placeholder="请再次输入密码"
                    autocomplete="new-password"
                    required
                    @input="onConfirmPasswordInput"
                  >
                </div>
              </div>

              <div class="requirements">
                <div class="requirement" :class="{ met: lengthValid }">
                  <i :class="lengthValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i><span>至少8个字符</span>
                </div>
                <div class="requirement" :class="{ met: uppercaseValid }">
                  <i :class="uppercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i><span>包含大写字母</span>
                </div>
                <div class="requirement" :class="{ met: lowercaseValid }">
                  <i :class="lowercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i><span>包含小写字母</span>
                </div>
                <div class="requirement" :class="{ met: numberValid }">
                  <i :class="numberValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i><span>包含至少1位数字</span>
                </div>
                <div class="requirement" :class="{ met: matchValid }">
                  <i :class="matchValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i><span>两次密码一致</span>
                </div>
              </div>

              <button type="submit" class="submit" :disabled="!allRequirementsMet || isLoading">
                <i class="fas fa-spinner fa-spin" v-if="isLoading"></i>
                {{ isLoading ? '注册中...' : '立即注册' }}
              </button>

              <div class="msg" :class="resultClass">{{ resultMessage }}</div>
            </form>

            <p class="switch-line">
              已有账号？
              <a href="javascript:;" @click="switchTo('login')">直接登录</a>
            </p>
          </template>

          <!-- ===== 邮箱验证码登录 ===== -->
          <template v-else-if="mode === 'email'">
            <form class="auth-form" @submit.prevent="handleEmailLogin">
              <div class="field">
                <label class="field-label" for="emailUsername">账户号</label>
                <div class="control">
                  <i class="fas fa-user lead"></i>
                  <input
                    ref="emailUsernameRef"
                    id="emailUsername"
                    class="input"
                    type="text"
                    v-model="username"
                    placeholder="请输入账户号"
                    autocomplete="username"
                    required
                    @input="filterInput"
                  >
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="emailVerifyCode">验证码</label>
                <div class="control">
                  <i class="fas fa-shield-alt lead"></i>
                  <input
                    id="emailVerifyCode"
                    class="input code"
                    type="text"
                    v-model="verifyCode"
                    placeholder="请输入6位验证码"
                    autocomplete="off"
                    maxlength="6"
                    inputmode="numeric"
                    required
                    @input="onCodeInput"
                  >
                  <button
                    type="button"
                    class="code-btn"
                    :disabled="sendCodeDisabled"
                    @click="sendVerifyCode"
                  >{{ sendCodeText }}</button>
                </div>
              </div>

              <label class="check agree">
                <input type="checkbox" id="emailAgreeTerms" v-model="agreeTerms">
                <span>
                  我已阅读并同意
                  <a href="javascript:;" class="link" @click.prevent="openTerms('user')">《用户协议》</a>
                  和
                  <a href="javascript:;" class="link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
                </span>
              </label>

              <label class="check" v-if="showSaveAccount" for="saveAccountEmail" title="保存到此设备后，启动时可从账号列表一键登录">
                <input type="checkbox" id="saveAccountEmail" v-model="saveAccount">
                <span>保存账号到此设备</span>
              </label>

              <SlideCaptcha
                v-model="captchaPassed"
                :alert="captchaAlert"
                :verified-label="captchaVerifiedLabel"
                @verified="onCaptchaVerified"
              />

              <button type="submit" class="submit" :disabled="isLoading">
                <i class="fas fa-spinner fa-spin" v-if="isLoading"></i>
                {{ isLoading ? '登录中...' : '登 录' }}
              </button>

              <div class="msg" :class="resultClass">{{ resultMessage }}</div>
            </form>

            <p class="switch-line">
              账号没有邮箱？
              <a href="javascript:;" @click="switchTo('login')">返回密码登录</a>
            </p>
          </template>

          <!-- ===== 管理员控制台 ===== -->
          <template v-else>
            <form class="auth-form" @submit.prevent="handleAdminLogin">
              <div class="field">
                <label class="field-label" for="adminUsername">管理员账户号</label>
                <div class="control">
                  <i class="fas fa-user-shield lead"></i>
                  <input
                    ref="adminUsernameRef"
                    id="adminUsername"
                    class="input"
                    type="text"
                    v-model="username"
                    placeholder="请输入授权账户号"
                    autocomplete="username"
                    required
                    @input="filterInput"
                  >
                </div>
              </div>

              <div class="field">
                <label class="field-label" for="adminPassword">密码</label>
                <div class="control">
                  <i class="fas fa-lock lead"></i>
                  <input
                    id="adminPassword"
                    class="input"
                    type="password"
                    v-model="password"
                    placeholder="请输入密码"
                    autocomplete="current-password"
                    required
                    @input="filterPassword"
                  >
                </div>
              </div>

              <button type="submit" class="submit" :disabled="isLoading">
                <i class="fas fa-spinner fa-spin" v-if="isLoading"></i>
                {{ isLoading ? '登录中...' : '登 录' }}
              </button>

              <div class="msg" :class="resultClass">{{ resultMessage }}</div>
            </form>
          </template>
        </div>
          </Transition>
        </div>
        </div>
        <!-- 强制登录弹窗 -->
    <div class="dialog-mask" :class="{ show: showForceLoginModal }">
      <div class="dialog">
        <div class="dialog-icon warn"><i class="fas fa-exclamation"></i></div>
        <h3 class="dialog-title">账号已在其他地方登录</h3>
        <p class="dialog-text">
          该账号当前已在其他设备登录。强制登录将使另一设备的会话下线。<br>是否继续？
        </p>
        <div class="dialog-actions">
          <button class="btn ghost" @click="cancelForceLogin">取消</button>
          <button class="btn primary" @click="confirmForceLogin">强制登录</button>
        </div>
      </div>
    </div>

        <TermsModal :visible="showTerms" :initial-tab="termsType" @close="showTerms = false" />
      </section>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import {
  getCaptchaStatus,
  checkAccountBan,
  verifyCredentials,
  checkAccountLogin,
  login,
  forceLogin,
  sendEmailCode,
  loginByEmail,
  loginAsAdmin,
  registerUser
} from '@/api/components/AuthPanel.js'
import { setAccessToken } from '@/js/common/token-manager.js'
import TermsModal from '@/components/TermsModal.vue'
import SlideCaptcha from '@/components/SlideCaptcha.vue'
import QrLoginPanel from '@/components/QrLoginPanel.vue'
import { getCaptchaPass, setCaptchaPass, clearCaptchaPass, describeCaptchaRemain } from '@/js/common/captcha-store.js'
import { ensureDeviceId } from '@/js/common/device-id.js'
import brandLogo from '@/img/头像.png'

const router = useRouter()
const route = useRoute()

// 模式：'login' | 'register' | 'email' | 'admin'（默认登录）
const mode = ref('login')
// 顶部三段切换的位置：密码登录 0 / 邮箱验证码 1 / 控制台 2
const segIndex = computed(() => Math.max(0, ['login', 'email', 'admin'].indexOf(mode.value)))

// 响应式状态
const username = ref('')
/** 注册时的昵称（可留空，后端会默认跟随账户号）；不限语言，最多 36 个字符 */
const regNickname = ref('')
const nicknameCount = computed(() => Array.from(String(regNickname.value || '')).length)
const password = ref('')
const confirmPassword = ref('')
const verifyCode = ref('')
const rememberMe = ref(false)
// 保存账号（仅 Electron 普通用户体系可用）：登录成功后把本窗口分区提升为正式账号
const saveAccount = ref(false)
const agreeTerms = ref(false)
const showPassword = ref(false)
const regShowPassword = ref(false)
const isLoading = ref(false)
const resultMessage = ref('')
const resultType = ref('')
const showForceLoginModal = ref(false)
const showTerms = ref(false)
const termsType = ref('user')
// captchaPassed  ：当前是否已完成拼图验证（由 SlideCaptcha 通过 v-model 写入）
// captchaPassInfo：本地保存的免验证凭证（设备级、带有效期），有效期内无需再次滑动
// captchaAlert   ：未验证就提交时置 true，让验证条抖动提醒
const captchaPassed = ref(false)
const captchaPassInfo = ref(null)
const captchaAlert = ref(false)
let captchaAlertTimer = null

/** 已通过时的文案：直接把剩余有效期展示出来 */
const captchaVerifiedLabel = computed(() => {
  const remain = captchaPassInfo.value
    ? describeCaptchaRemain(captchaPassInfo.value.remainSeconds)
    : ''
  return remain ? `本设备已验证 · ${remain}` : '安全验证已通过'
})

/** 同步本地凭证状态（登录续期、服务端判定失效后都要重新读一次） */
function refreshCaptchaPass() {
  captchaPassInfo.value = getCaptchaPass()
  captchaPassed.value = !!captchaPassInfo.value
}

/**
 * 静默向服务端确认本地凭证是否仍被认可
 * （服务端记录被清理或凭证被吊销时，避免登录页一直显示“免验证”）
 */
async function verifyCaptchaPassRemote() {
  const pass = captchaPassInfo.value
  if (!pass) return
  try {
    const data = await getCaptchaStatus({
      token: pass.token,
      deviceId: ensureDeviceId()
    })
    if (!data || !data.valid) {
      dropCaptchaPass()
      return
    }
    if (Number.isFinite(data.expiresAt)) {
      setCaptchaPass({ token: pass.token, expiresAt: data.expiresAt })
      refreshCaptchaPass()
    }
  } catch (e) {
    // 网络异常不做降级处理：本地按剩余时间判断，登录时由服务端最终裁决
  }
}

const regUsernameRef = ref(null)
const loginUsernameRef = ref(null)
const emailUsernameRef = ref(null)
const adminUsernameRef = ref(null)

/* ---- 模式切换动效 ---- */

// 表单区容器（用于高度形变：切换时平滑地长高/收短，而不是瞬间跳变）
const swapRef = ref(null)

// 切换方向：login ↔ email 是左右换页（与分段控件滑块同向），其余为上下进出
const swapDirClass = ref('')


function onSwapBeforeLeave() {
  const el = swapRef.value
  if (!el) return
  el.style.height = el.offsetHeight + 'px'
  el.classList.add('is-animating')
}

function onSwapEnter(el) {
  const wrap = swapRef.value
  if (!wrap) return
  wrap.style.height = el.offsetHeight + 'px'
}

function onSwapSettle() {
  const wrap = swapRef.value
  if (!wrap) return
  wrap.style.height = ''
  wrap.classList.remove('is-animating')
}

// 邮箱验证码倒计时
const sendCodeDisabled = ref(false)
const sendCodeText = ref('发送验证码')
let countdownTimer = null
let countdownValue = 0

/**
 * 组件契约
 * ------------------------------------------------------------
 * AuthPanel 由 Web 登录页与桌面登录页共用，因此不直接感知运行环境：
 * 是否出现「保存账号」勾选由父组件决定，登录成功后的落盘动作也由父组件注入，
 * 这里只负责「认证」一件事，保证两端行为不会各自漂移。
 */
const props = defineProps({
  // 是否展示「保存账号到此设备」（桌面端开启）
  showSaveAccount: { type: Boolean, default: false },
  // 是否展示窄屏紧凑品牌标识（Web 窄屏需要，桌面卡片不需要）
  showBrandMini: { type: Boolean, default: true },
  // URL 未带 mode 时的初始模式
  initialMode: { type: String, default: 'login' },
  // 登录成功后的回调，签名 (username, { save })，完成后组件才跳转
  onAfterLogin: { type: Function, default: null },
  // 卡片内紧凑排版（桌面登录页使用）
  compact: { type: Boolean, default: false }
})

// 模式变化通知父组件：Web 端左侧品牌文案需要跟随模式切换
const emit = defineEmits(['mode-change'])

// 保存账号隐含记住账号，避免出现「账号列表有但登录页没记住账号」的割裂感
watch(saveAccount, (val) => { if (val) rememberMe.value = true })

// 当前登录信息（用于强制登录）
let currentDeviceId = null

// 计算属性
const resultClass = computed(() => {
  if (!resultMessage.value) return ''
  return `${resultType.value} show`
})

const greeting = ref('欢迎回来')
const subtitle = ref('我们已为您准备好一切')

// 密码强度校验（注册）
const lengthValid = computed(() => password.value.length >= 8)
const uppercaseValid = computed(() => /[A-Z]/.test(password.value))
const lowercaseValid = computed(() => /[a-z]/.test(password.value))
const numberValid = computed(() => /\d/.test(password.value))
const matchValid = computed(() => password.value === confirmPassword.value && password.value !== '')
const allRequirementsMet = computed(() =>
  lengthValid.value && uppercaseValid.value && lowercaseValid.value && numberValid.value && matchValid.value
)

// 标题 / 副标题（按模式）
const modeTitle = computed(() => {
  if (mode.value === 'register') return '创建账号'
  if (mode.value === 'email') return '邮箱登录'
  if (mode.value === 'admin') return '控制台验证'
  return greeting.value
})

const modeSubtitle = computed(() => {
  if (mode.value === 'register') return '注册即可开始您的即时通讯之旅'
  if (mode.value === 'email') return '使用邮箱验证码登录，无需记忆密码'
  if (mode.value === 'admin') return '系统高级管理权限'
  return subtitle.value
})

// 左侧品牌区文案（按模式切换，与原介绍面板内容一致）
const BRAND_CONTENT = {
  login: {
    title: '连接世界，沟通无界',
    desc: '随时随地与他人保持联系',
    features: [
      { icon: 'fas fa-comment', title: '在线聊天', desc: '消息毫秒级收发' },
      { icon: 'fas fa-broadcast-tower', title: '实时直播', desc: '超低延迟互动' },
      { icon: 'fas fa-file-export', title: '文件共享', desc: '快速传输下载' },
      { icon: 'fas fa-phone', title: '高清语音', desc: '稳定流畅通话' }
    ]
  },
  register: {
    title: '加入 EIM',
    desc: '立即注册，体验安全、高效的即时通讯服务',
    features: [
      { icon: 'fas fa-shield-alt', title: '安全保障', desc: '端到端加密保护隐私' },
      { icon: 'fas fa-bolt', title: '极速体验', desc: '消息毫秒级到达' },
      { icon: 'fas fa-sync-alt', title: '多端同步', desc: '跨设备实时同步' },
      { icon: 'fas fa-brain', title: '智能助手', desc: 'AI提升沟通效率' }
    ]
  },
  email: {
    title: '安全便捷',
    desc: '使用邮箱验证码登录，无需记忆密码',
    features: [
      { icon: 'fas fa-shield-alt', title: '安全保障', desc: '验证码一次性有效' },
      { icon: 'fas fa-bolt', title: '快速登录', desc: '验证码秒级登录' },
      { icon: 'fas fa-sync-alt', title: '多端同步', desc: '跨设备实时同步' },
      { icon: 'fas fa-check-circle', title: '便捷操作', desc: '无需记忆密码' }
    ]
  },
  admin: {
    title: 'EIM 管理控制台',
    desc: '超级管理员 · 高级权限访问',
    features: [
      { icon: 'fas fa-cogs', title: '系统配置', desc: '全面控制系统参数' },
      { icon: 'fas fa-users-cog', title: '用户管理', desc: '管理所有账户权限' },
      { icon: 'fas fa-database', title: '数据管理', desc: '访问核心系统数据' },
      { icon: 'fas fa-shield-alt', title: '审计处理', desc: '查看和处理事件' }
    ]
  }
}

const brandContent = computed(() => BRAND_CONTENT[mode.value] || BRAND_CONTENT.login)

// 从 URL query 同步模式
// 从 URL query 同步模式（Web 端专用）
// 桌面卡片不参与 URL：模式由父组件与分段控件决定，避免上次残留的 ?mode= 影响下次进入
watch(
  () => route.query.mode,
  (m) => {
    if (props.compact) {
      mode.value = props.initialMode || 'login'
      emit('mode-change', mode.value)
      clearMessage()
      refreshCaptchaPass()
      return
    }
    mode.value = (m === 'register' || m === 'email' || m === 'admin') ? m : (props.initialMode || 'login')
    emit('mode-change', mode.value)
    clearMessage()
    // 换登录方式不影响设备级凭证，只重新同步一次本地状态
    refreshCaptchaPass()
  },
  { immediate: true }
)

// 切换登录/注册/邮箱/管理员模式
function switchTo(target) {
  if (mode.value === target) return

  // 方向：login ↔ email 走横向（去 email 向右、回 login 向左），其余纵向
  if ((mode.value === 'login' && target === 'email') || (mode.value === 'email' && target === 'login')) {
    swapDirClass.value = target === 'email' ? 'swap-x swap-right' : 'swap-x swap-left'
  } else {
    swapDirClass.value = ''
  }

  mode.value = target
  emit('mode-change', target)
  verifyCode.value = ''
  clearMessage()
  // 桌面卡片不把模式写进 URL，避免脏 query 影响下次打开
  if (!props.compact) router.replace({ query: { ...route.query, mode: target } })
  nextTick(() => {
    const inputRef = target === 'register' ? regUsernameRef
      : target === 'email' ? emailUsernameRef
      : target === 'admin' ? adminUsernameRef
      : loginUsernameRef
    if (inputRef.value) inputRef.value.focus()
  })
}

// 获取问候语
function getGreeting() {
  const hour = new Date().getHours()
  let g, s

  if (hour >= 6 && hour < 8) {
    g = "晨光熹微"
    s = "今天也是元气满满的一天呢~"
  } else if (hour >= 8 && hour < 11.5) {
    g = "上午好"
    s = "消息已整装待发，随时准备为您传递"
  } else if (hour >= 11.5 && hour < 13.67) {
    g = "中午好"
    s = "午休时间，别忘了回复重要消息"
  } else if (hour >= 13.67 && hour < 17) {
    g = "下午好"
    s = "高效沟通可以事半功倍,已为您准备好一切"
  } else if (hour >= 17 && hour < 19) {
    g = "傍晚好"
    s = "忙碌了一天，和朋友分享今日趣事吧"
  } else if (hour >= 19 && hour < 22) {
    g = "晚上好"
    s = "夜晚的时光，最适合和重要的人聊聊天了~"
  } else {
    g = "夜深了"
    s = "早点休息对身体更好哦"
  }

  greeting.value = g
  subtitle.value = s
}

// 输入过滤（登录账户号/邮箱）
function filterInput() {
  username.value = username.value
      .replace(/[\u4e00-\u9fa5]/g, '')
      .replace(/[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\`\^\{\}$$$$\?\+\=\%\s]/g, '')
}

// 输入过滤（登录密码）
function filterPassword() {
  password.value = password.value
      .replace(/[\u4e00-\u9fa5]/g, '')
      .replace(/[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\@\`\^\{\}$$$$\?\+\=\%\s]/g, '')
}

// 验证登录输入
function validateInput(input) {
  const forbiddenChars = /[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\`\^\{\}$$$$\?\+\=\%\s]/g
  const hasChinese = /[\u4e00-\u9fa5]/.test(input)
  const sqlKeywords = /\b(select|insert|update|delete|drop|alter|create|exec|union|where|and|or|not|null|having|group by|order by|from|into|values|set|table|database|schema|procedure|function|trigger|view|index|constraint|foreign key|primary key)\b/gi

  if (hasChinese) return { valid: false, message: "账户号或密码不能包含中文" }
  if (forbiddenChars.test(input)) return { valid: false, message: "包含非法字符（如：' \" ; < >等）" }
  if (sqlKeywords.test(input)) return { valid: false, message: "检测到可疑关键词" }
  return { valid: true }
}

// 显示错误消息
function showError(message) {
  resultMessage.value = message
  resultType.value = 'error'
}

// 显示成功消息
function showSuccess(message) {
  resultMessage.value = message
  resultType.value = 'success'
}

// 清除消息
function clearMessage() {
  resultMessage.value = ''
  resultType.value = ''
}

/**
 * 取本次登录可用的免验证凭证。
 *
 * 凭证是「设备级 + 带有效期」的，不在提交时消费：同一设备在有效期内多次登录
 * （包括密码错几次重试）都不用重复滑动，过期或服务端判定失效后才会重新要求验证。
 *
 * @returns {string} 空字符串表示需要先完成滑动验证
 */
function ensureCaptcha() {
  const pass = getCaptchaPass()
  if (pass) {
    captchaPassInfo.value = pass
    captchaPassed.value = true
    return pass.token
  }

  captchaPassInfo.value = null
  captchaPassed.value = false
  showError('请先完成滑动验证')
  captchaAlert.value = false
  nextTick(() => { captchaAlert.value = true })
  clearTimeout(captchaAlertTimer)
  captchaAlertTimer = setTimeout(() => { captchaAlert.value = false }, 600)
  return ''
}

/** 滑动验证通过：把服务端签发的凭证落到本地，下次登录免验证 */
function onCaptchaVerified(payload) {
  if (payload && payload.token && Number.isFinite(payload.expiresAt)) {
    setCaptchaPass({ token: payload.token, expiresAt: payload.expiresAt })
  }
  refreshCaptchaPass()
}

/** 服务端判定凭证失效（登录返回 428）时清掉本地，让用户重新验证 */
function dropCaptchaPass() {
  clearCaptchaPass()
  refreshCaptchaPass()
}

// 存储登录数据
async function storeLoginData(uname, remember) {
  try {
    // 只写本窗口分区内的 localStorage：桌面端每个账号窗口分区独立，
    // 若走主进程全局存储，多个账号会互相看到对方的「记住我」账号
    if (remember) {
      localStorage.setItem('rememberedUsername', uname)
    } else {
      localStorage.removeItem('rememberedUsername')
    }
  } catch (error) {
    console.error('存储登录数据失败:', error)
  }
}

/**
 * 把当前登录窗口提升为正式账号（QQ 式账号列表）。
 * 拉取 /profile 拿昵称与头像路径，头像交主进程下载转 base64 后落盘；
 * 本窗口的分区（已含登录 Cookie）就此与该账号绑定。
 * 仅普通用户体系调用；控制台登录不得入列表。
 */
/** 登录成功钩子：落盘动作交给父组件（桌面端保存账号，Web 端无动作） */
async function afterLogin(uname) {
  if (!props.onAfterLogin) return
  try {
    await props.onAfterLogin(uname, { save: props.showSaveAccount && saveAccount.value })
  } catch (e) {
    console.error('[登录] 登录后处理失败:', e)
  }
}

// 执行登录
async function performLogin(uname, pwd, deviceId, remember, captchaToken) {
  try {
    await storeLoginData(uname, remember)

    // 执行登录（封禁状态已在 handleLogin 中优先检查过）
    const data = await login({
      username: uname,
      password: pwd,
      deviceId,
      remember,
      captchaToken
    })

    if (data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

      // 登录成功后的落盘交给父组件（桌面端在此保存账号）
      await afterLogin(uname)

      // 服务端在登录成功时会续期免验证凭证，换成新的有效期
      if (data.captchaToken && Number.isFinite(data.captchaExpiresAt)) {
        setCaptchaPass({
          token: data.captchaToken,
          expiresAt: data.captchaExpiresAt,
          deviceId: data.deviceId
        })
        refreshCaptchaPass()
      }

      showSuccess('登录成功，正在连接服务器...')

      setTimeout(() => {
        router.push('/logging')
      }, 800)
    } else {
      showError((data && data.message) || '登录失败')
      isLoading.value = false
    }
  } catch(error) {
    if (error.status === 428) {
      // 428：服务端要求先完成人机验证（凭证过期/被吊销/设备不匹配）
      dropCaptchaPass()
      showError(error.message || '请先完成滑动验证')
    } else {
      showError(error.message || '网络错误，请稍后重试')
    }
    isLoading.value = false
    console.error('登录错误:', error)
  }
}

// ── 扫码登录 ──
const qrOpen = ref(false)

// 切换到注册/控制台时收起二维码面板，避免与表单叠在一起
watch(mode, () => {
  qrOpen.value = false
})

function openQr() {
  qrOpen.value = true
}

/**
 * 扫码登录成功。
 *
 * <p>凭证由 QrLoginPanel 从服务端轮询获得（服务端确认旧设备下线后才签发），
 * 这里只负责落盘与跳转，与密码登录走同一条收尾路径。</p>
 */
async function handleQrSuccess(data) {
  if (!data || !data.accessToken) {
    qrOpen.value = false
    showError('扫码登录未完成，请重试')
    return
  }
  try {
    setAccessToken(data.accessToken)
    localStorage.setItem('deviceId', data.deviceId)
    const uname = data.username || ''
    if (uname) {
      await storeLoginData(uname, rememberMe.value)
      await afterLogin(uname)
    }
    qrOpen.value = false
    showSuccess('登录成功，正在连接服务器...')
    setTimeout(() => {
      router.push('/logging')
    }, 800)
  } catch (e) {
    console.error('[扫码登录] 登录后处理失败:', e)
    qrOpen.value = false
    showError(e?.message || '登录后处理失败，请重试')
  }
}

// 打开用户协议/隐私政策弹窗
function openTerms(type) {
  termsType.value = type
  showTerms.value = true
}

// 记住协议同意状态（勾选一次，下次登录自动勾选）
watch(agreeTerms, (val) => {
  if (val) {
    localStorage.setItem('agreedToTerms', '1')
  } else {
    localStorage.removeItem('agreedToTerms')
  }
})

// 处理登录表单提交
async function handleLogin() {
  clearMessage()
  const captchaToken = ensureCaptcha()
  if (!captchaToken) return

  // 必须同意用户协议与隐私政策
  if (!agreeTerms.value) {
    showError('请先阅读并同意《用户协议》和《隐私政策》')
    return
  }

  const usernameCheck = validateInput(username.value)
  if (!usernameCheck.valid) {
    showError(usernameCheck.message)
    return
  }

  const passwordCheck = validateInput(password.value)
  if (!passwordCheck.valid) {
    showError(passwordCheck.message)
    return
  }

  isLoading.value = true
  // 设备标识必须持久化：服务端签发的免验证凭证按 deviceId 绑定，
  // 每次登录都换新 ID 会让凭证永远对不上
  currentDeviceId = ensureDeviceId()

  try {
    // 最优先：检查账号封禁状态
    const banCheckData = await checkAccountBan(username.value)
    if (banCheckData && banCheckData.isBanned) {
      showError('该账号已封禁，禁止登录')
      isLoading.value = false
      return
    }

    // 验证凭证
    await verifyCredentials({ username: username.value, password: password.value })

    // 检查登录状态：查询失败不阻断后续登录
    let checkData = null
    try {
      checkData = await checkAccountLogin({ username: username.value })
    } catch (e) {
      // 与原逻辑一致：在线状态查询失败时静默忽略
    }

    if (checkData && checkData.isOnline) {
      showForceLoginModal.value = true
      isLoading.value = false
      return
    }

    // 执行登录（封禁状态已在前面检查过，无需重复查）
    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value, captchaToken)
  } catch(error) {
    showError(error.message || '网络错误')
    isLoading.value = false
    console.error('登录错误:', error)
  }
}

// 取消强制登录
function cancelForceLogin() {
  showForceLoginModal.value = false
  showError('登录已取消')
}

// 确认强制登录
async function confirmForceLogin() {
  showForceLoginModal.value = false
  // 凭证是设备级的，正常情况下仍有效；若弹窗停留过久已过期，这里会重新要求验证
  const captchaToken = ensureCaptcha()
  if (!captchaToken) return
  isLoading.value = true

  try {
    // 强制登录
    await forceLogin({
      username: username.value,
      deviceId: currentDeviceId
    })

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value, captchaToken)
  } catch(error) {
    showError(error.message || '强制登录失败')
    isLoading.value = false
    console.error('强制登录错误:', error)
  }
}

// 跳转平台官网（首页）
function goToOfficialSite() {
  router.push('/')
}

// ===== 邮箱登录逻辑 =====

// 验证码输入过滤（仅数字，最多6位）
function onCodeInput() {
  verifyCode.value = verifyCode.value.replace(/\D/g, '').substring(0, 6)
}

// 验证码倒计时
function startCountdown(seconds) {
  sendCodeDisabled.value = true
  countdownValue = seconds
  sendCodeText.value = `${countdownValue}s`
  countdownTimer = setInterval(() => {
    countdownValue--
    if (countdownValue <= 0) {
      clearInterval(countdownTimer)
      countdownTimer = null
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
    } else {
      sendCodeText.value = `${countdownValue}s`
    }
  }, 1000)
}

// 发送邮箱验证码
async function sendVerifyCode() {
  const uname = username.value.trim()
  if (!uname) {
    showError('请先输入账户号')
    return
  }

  sendCodeDisabled.value = true
  sendCodeText.value = '校验中...'
  clearMessage()

  try {
    const banCheckData = await checkAccountBan(uname)
    if (banCheckData && banCheckData.isBanned) {
      showError('该账号已封禁，禁止登录')
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
      return
    }

    sendCodeText.value = '发送中...'
    const data = await sendEmailCode({ username: uname })
    if (data) {
      showSuccess(data.message || '验证码已发送到您的邮箱')
      startCountdown(60)
    } else {
      showError('发送失败')
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
    }
  } catch (error) {
    showError(error.message || '网络错误，请稍后重试')
    sendCodeDisabled.value = false
    sendCodeText.value = '重新发送'
  }
}

// 邮箱验证码登录
async function handleEmailLogin() {
  clearMessage()
  // 邮箱登录同样要求本设备已完成人机验证；通过后设备会被记住，后续无需重复滑动
  if (!ensureCaptcha()) return

  // 必须同意用户协议与隐私政策
  if (!agreeTerms.value) {
    showError('请先阅读并同意《用户协议》和《隐私政策》')
    return
  }

  const uname = username.value.trim()
  const code = verifyCode.value.trim()

  if (!uname) {
    showError('请输入账户号')
    return
  }
  if (!code || code.length < 6) {
    showError('请输入完整的6位验证码')
    return
  }

  isLoading.value = true

  try {
    const data = await loginByEmail({ username: uname, code })

    if (data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

      // 登录成功后的落盘交给父组件（桌面端在此保存账号）
      await afterLogin(uname)

      showSuccess('登录成功，正在连接服务器...')

      setTimeout(() => {
        router.push('/logging')
      }, 800)
    } else {
      showError((data && data.message) || '登录失败')
      isLoading.value = false
    }
  } catch (error) {
    showError(error.message || '网络错误，请稍后重试')
    isLoading.value = false
    console.error('邮箱登录错误:', error)
  }
}

// 管理员登录
async function handleAdminLogin() {
  clearMessage()

  const usernameCheck = validateInput(username.value)
  if (!usernameCheck.valid) {
    showError(usernameCheck.message)
    return
  }

  const passwordCheck = validateInput(password.value)
  if (!passwordCheck.valid) {
    showError(passwordCheck.message)
    return
  }

  isLoading.value = true

  try {
    const data = await loginAsAdmin({ username: username.value, password: password.value })

    if (data && data.accessToken) {
      setAccessToken(data.accessToken)

      showSuccess('控制台登录成功，正在跳转...')

      setTimeout(() => {
        router.push('/admin')
      }, 1000)
    } else {
      showError((data && data.message) || '控制台登录失败')
      isLoading.value = false
    }
  } catch (error) {
    showError(error.message || '网络错误，请稍后重试')
    isLoading.value = false
    console.error('控制台登录错误:', error)
  }
}

// ===== 注册相关逻辑 =====

const SQL_INJECTION_KEYWORDS = [
  'SELECT', 'INSERT', 'UPDATE', 'DELETE', 'DROP', 'UNION', 'OR', 'AND',
  'EXEC', 'EXECUTE', 'TRUNCATE', 'CREATE', 'ALTER', 'SHUTDOWN', 'XP_',
  '--', '/*', '*/', 'WAITFOR', 'DELAY', 'CHAR', 'CONVERT', 'CAST'
]

function sanitizeInput(input, maxLength = 50) {
  if (typeof input !== 'string') return ''
  if (input.length > maxLength) {
    input = input.substring(0, maxLength)
  }
  input = input.trim()
  input = input.replace(/[\\'"<>;]/g, '')
  const upperInput = input.toUpperCase()
  for (const keyword of SQL_INJECTION_KEYWORDS) {
    if (upperInput.includes(keyword)) {
      throw new Error('检测到潜在的不安全输入')
    }
  }
  return input
}

function validateUsername(username) {
  try {
    username = sanitizeInput(username, 20)
    const chineseRegex = /[\u4e00-\u9fa5]/
    const allowedChars = /^[a-zA-Z0-9_]+$/
    if (chineseRegex.test(username) || !allowedChars.test(username)) {
      return { valid: false, message: '账户号不能包含中文，只能使用字母、数字和下划线' }
    }
    return { valid: true, message: '' }
  } catch (error) {
    return { valid: false, message: '输入包含不安全字符' }
  }
}

function onUsernameInput() {
  try {
    const sanitized = sanitizeInput(username.value, 20)
    username.value = sanitized
    const validation = validateUsername(sanitized)
    if (!validation.valid) {
      showError(validation.message)
    } else {
      clearMessage()
    }
  } catch (error) {
    showError('输入包含不安全字符')
  }
}

function onPasswordInput() {
  try {
    password.value = sanitizeInput(password.value, 50)
  } catch (error) {
    showError('输入包含不安全字符')
  }
}

function onConfirmPasswordInput() {
  try {
    confirmPassword.value = sanitizeInput(confirmPassword.value, 50)
  } catch (error) {
    showError('输入包含不安全字符')
  }
}

async function handleRegister() {
  clearMessage()

  try {
    const sanitizedUsername = sanitizeInput(username.value, 20)
    const sanitizedPassword = sanitizeInput(password.value, 50)
    const sanitizedConfirm = sanitizeInput(confirmPassword.value, 50)

    const usernameValidation = validateUsername(sanitizedUsername)
    if (!usernameValidation.valid) {
      showError(usernameValidation.message)
      return
    }

    if (!allRequirementsMet.value) {
      showError('请满足所有密码要求')
      return
    }

    isLoading.value = true

    // 昵称不做 SQL 关键字过滤（"Orange" 这类正常昵称会被误伤），
    // 只做去空白与长度校验，XSS 由渲染层的文本转义兜底
    const nicknameValue = String(regNickname.value || '').trim()
    if (Array.from(nicknameValue).length > 36) {
      showError('昵称最多 36 个字符')
      return
    }

    let data
    try {
      data = await registerUser({
        username: sanitizedUsername,
        password: sanitizedPassword,
        nickname: nicknameValue || null
      })
    } catch (error) {
      showError(error.message || '注册失败')
      isLoading.value = false
      return
    }

    if (data) {
      showSuccess('注册成功！正在切换到登录...')
      // 预填账户号，丝滑切回登录模式
      username.value = sanitizedUsername
      password.value = ''
      confirmPassword.value = ''
      setTimeout(() => {
        isLoading.value = false
        switchTo('login')
        showSuccess('注册成功，请登录')
      }, 1000)
    } else {
      showError('注册失败')
      isLoading.value = false
    }
  } catch (error) {
    showError('注册失败: 发生错误')
    isLoading.value = false
    console.error('注册错误:', error)
  }
}

// 页面加载时初始化
onMounted(() => {
  getGreeting()

  // 恢复本设备的免验证凭证：有效期内不需要再滑动，同时静默向服务端确认一次
  refreshCaptchaPass()
  verifyCaptchaPassRemote()

  // 恢复记住的账户号（仅本窗口分区内，避免多账号窗口互相污染）
  const rememberedUsername = localStorage.getItem('rememberedUsername')
  if (rememberedUsername) {
    username.value = rememberedUsername
    rememberMe.value = true
  }

  // 恢复协议同意状态（仅本窗口分区内）
  if (localStorage.getItem('agreedToTerms') === '1') {
    agreeTerms.value = true
  }

  // 聚焦当前模式的输入框
  nextTick(() => {
    const inputRef = mode.value === 'register' ? regUsernameRef
      : mode.value === 'email' ? emailUsernameRef
      : mode.value === 'admin' ? adminUsernameRef
      : loginUsernameRef
    if (inputRef.value) inputRef.value.focus()
  })
})

onUnmounted(() => {
  // 清理邮箱验证码倒计时
  if (countdownTimer) {
    clearInterval(countdownTimer)
    countdownTimer = null
  }

  clearTimeout(captchaAlertTimer)
})
</script>

<style scoped>
.form-side {
  /* 扫码登录入口与二维码面板以此为定位上下文 */
  position: relative;
  /* 与 Web 登录页保持同一套设计变量：组件被单独复用时也不会掉色 */
  --accent: #2f6bff;
  --accent-strong: #2559e0;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --text-3: #adb3c0;
  --line: #edeff3;
  --hover: #f4f5f8;

  flex: 1;
  min-width: 0;
  box-sizing: border-box;
  padding: 38px 44px;
  display: flex;
  flex-direction: column;
  align-items: center;
  overflow-y: auto;
  scrollbar-width: none;
}

/* 桌面登录卡片内使用：卡片自己控制留白，表单不再撑满整窗 */
.form-side.compact {
  padding: 16px 24px 12px;
}

.form-side::-webkit-scrollbar {
  width: 0;
  height: 0;
}

/* ===== 扫码登录 ===== */
.qr-entry {
  position: absolute;
  top: 16px;
  right: 16px;
  z-index: 20;
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border: 1px solid var(--line, #edeff3);
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.92);
  color: var(--text-2, #8a91a0);
  font-size: 15px;
  cursor: pointer;
  transition: color 0.18s ease, border-color 0.18s ease, background 0.18s ease, transform 0.18s ease;
}

.qr-entry:hover,
.qr-entry.on {
  color: var(--accent, #2f6bff);
  border-color: rgba(47, 107, 255, 0.35);
  background: var(--accent-soft, #f0f5ff);
}

.qr-entry:active {
  transform: scale(0.94);
}

/* 面板从入口位置展开，关闭时收回，避免生硬闪现 */
.qr-swap-enter-active {
  transition: opacity 0.3s ease, transform 0.34s cubic-bezier(0.22, 1, 0.36, 1);
}

.qr-swap-leave-active {
  transition: opacity 0.2s ease, transform 0.22s ease;
}

.qr-swap-enter-from,
.qr-swap-leave-to {
  opacity: 0;
  transform: scale(0.94);
  transform-origin: top right;
}

/* 表单内容块：在右侧栏内水平 + 垂直居中
   （用 auto 外边距而非 justify-content:center —— 空间不足时自动归零，滚动时不会裁掉顶部内容） */
.form-inner {
  width: 100%;
  max-width: 360px;
  margin: auto 0;
}

/* 窄屏时替代左侧品牌区的紧凑标识 */
.brand-mini {
  display: none;
  align-items: center;
  gap: 10px;
  margin-bottom: 22px;
}

.form-head {
  margin-bottom: 20px;
}

.form-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: var(--text);
  letter-spacing: 0.3px;
}

.form-subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--text-2);
}

/* ============ 模式切换动效 ============
   三条线同时跑，读起来像"同一个区块在变形"，而不是"换了一屏"：
   1) 容器高度形变（JS 锁高 → 测新高度 → 还原 auto）
   2) 旧内容在上层淡出 + 新内容在原位淡入（同时发生，无空白帧）
   3) 位移方向：login ↔ email 横向（与分段滑块同向），其余纵向
   位移量用 CSS 变量下发，方向类挂在 .form-inner 上，
   这样离场的旧元素和新元素能读到同一组值（旧元素已脱离 vnode，class 不会更新）。 */
.form-inner {
  --swap-in-x: 0px;
  --swap-in-y: 10px;
  --swap-out-x: 0px;
  --swap-out-y: -8px;
}

.form-inner.swap-right {
  --swap-in-x: 18px;
  --swap-in-y: 0px;
  --swap-out-x: -18px;
  --swap-out-y: 0px;
}

.form-inner.swap-left {
  --swap-in-x: -18px;
  --swap-in-y: 0px;
  --swap-out-x: 18px;
  --swap-out-y: 0px;
}

/* 高度形变容器 */
.mode-swap {
  position: relative;
  transition: height 0.34s cubic-bezier(0.4, 0, 0.2, 1);
}

/* 只在切换过程中裁剪，避免平时切掉输入框的聚焦光圈 */
.mode-swap.is-animating {
  overflow: hidden;
}

@keyframes mode-in {
  from { opacity: 0; transform: translate(var(--swap-in-x), var(--swap-in-y)); }
  to   { opacity: 1; transform: translate(0, 0); }
}

@keyframes mode-out {
  from { opacity: 1; transform: translate(0, 0); }
  to   { opacity: 0; transform: translate(var(--swap-out-x), var(--swap-out-y)); }
}

.mode-enter-active {
  animation: mode-in 0.32s cubic-bezier(0.22, 1, 0.36, 1) both;
}

/* 离场元素脱离文档流叠在上层，新元素立刻占位淡入 —— 真正的交叉过渡 */
.mode-leave-active {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  z-index: 1;
  pointer-events: none;
  animation: mode-out 0.22s cubic-bezier(0.4, 0, 1, 1) both;
}

/* ---- 标题：同样交叉过渡，幅度更小 ---- */
.head-swap {
  position: relative;
}

@keyframes mode-head-in {
  from { opacity: 0; transform: translateY(5px); }
  to   { opacity: 1; transform: translateY(0); }
}

@keyframes mode-head-out {
  from { opacity: 1; transform: translateY(0); }
  to   { opacity: 0; transform: translateY(-5px); }
}

.mode-head-enter-active {
  animation: mode-head-in 0.3s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.mode-head-leave-active {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  z-index: 1;
  pointer-events: none;
  animation: mode-head-out 0.2s ease-in both;
}

/* ---- 分段切换（密码登录 / 邮箱验证码 / 控制台） ---- */
.seg {
  position: relative;
  display: flex;
  margin-bottom: 20px;
  padding: 3px;
  background: #f1f3f7;
  border-radius: 11px;
}

.seg-thumb {
  position: absolute;
  top: 3px;
  left: 3px;
  width: calc((100% - 6px) / 3);
  height: calc(100% - 6px);
  border-radius: 9px;
  background: #fff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
  transition: transform 0.34s cubic-bezier(0.34, 1.1, 0.64, 1);
}

.seg-thumb.pos-1 {
  transform: translateX(100%);
}

.seg-thumb.pos-2 {
  transform: translateX(200%);
}

.seg-item {
  position: relative;
  z-index: 1;
  flex: 1;
  height: 34px;
  border: none;
  background: transparent;
  border-radius: 9px;
  font-size: 13px;
  color: var(--text-2);
  cursor: pointer;
  transition: color 0.22s ease;
}

.seg-item.on {
  color: var(--accent);
  font-weight: 600;
}

/* ---- 表单控件 ---- */
.auth-form {
  width: 100%;
}

.field {
  margin-bottom: 14px;
}

.field-label {
  display: block;
  margin-bottom: 6px;
  font-size: 12.5px;
  font-weight: 500;
  color: #5b6270;
}

.control {
  position: relative;
}

.input {
  width: 100%;
  height: 44px;
  box-sizing: border-box;
  padding: 0 14px 0 40px;
  border: 1px solid #e6e9f0;
  border-radius: 10px;
  background: #fafbfc;
  font-size: 13.5px;
  color: var(--text);
  outline: none;
  transition: border-color 0.2s ease, background 0.2s ease, box-shadow 0.2s ease;
}

.input::placeholder {
  color: #b9bfcb;
}

.input:focus {
  border-color: var(--accent);
  background: #fff;
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}

.input.code {
  padding-right: 104px;
}

.control .lead {
  position: absolute;
  left: 14px;
  top: 50%;
  transform: translateY(-50%);
  font-size: 13px;
  color: #b9bfcb;
  pointer-events: none;
  transition: color 0.2s ease;
}

.control:focus-within .lead {
  color: var(--accent);
}

.control .trail {
  position: absolute;
  right: 6px;
  top: 50%;
  transform: translateY(-50%);
  width: 32px;
  height: 32px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #b9bfcb;
  font-size: 13px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: color 0.2s ease, background 0.2s ease;
}

.control .trail:hover {
  color: var(--accent);
  background: #f1f3f7;
}

.code-btn {
  position: absolute;
  right: 6px;
  top: 50%;
  transform: translateY(-50%);
  min-width: 92px;
  height: 32px;
  padding: 0 12px;
  border: none;
  border-radius: 8px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.2s ease, color 0.2s ease;
}

.code-btn:hover:not(:disabled) {
  background: #e2ecff;
}

.code-btn:disabled {
  background: #f1f3f7;
  color: var(--text-3);
  cursor: not-allowed;
}

/* ---- 辅助行 ---- */
.row-between {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 2px 0 12px;
  font-size: 12.5px;
  color: #5b6270;
}

.check {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 12.5px;
  line-height: 1.6;
  color: #5b6270;
  cursor: pointer;
  user-select: none;
}

.check input[type="checkbox"] {
  width: 14px;
  height: 14px;
  margin: 3px 0 0;
  accent-color: var(--accent);
  cursor: pointer;
  flex: 0 0 14px;
}

.check.agree {
  margin-bottom: 16px;
}

.link {
  color: var(--accent);
  text-decoration: none;
  cursor: pointer;
  transition: color 0.2s ease;
}

.link:hover {
  color: var(--accent-strong);
  text-decoration: underline;
}

/* ---- 主按钮 ---- */
.submit {
  width: 100%;
  height: 44px;
  border: none;
  border-radius: 10px;
  background: var(--accent);
  color: #fff;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 1px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.24);
  transition: background 0.22s ease, transform 0.18s ease, box-shadow 0.22s ease;
}

.submit:hover:not(:disabled) {
  background: var(--accent-strong);
  transform: translateY(-1px);
  box-shadow: 0 8px 20px rgba(47, 107, 255, 0.3);
}

.submit:active:not(:disabled) {
  transform: translateY(0);
}

.submit:disabled {
  opacity: 0.6;
  cursor: not-allowed;
  box-shadow: none;
}

/* ---- 结果消息 ---- */
.msg {
  margin-top: 12px;
  padding: 0 12px;
  border-radius: 10px;
  font-size: 12.5px;
  text-align: center;
  line-height: 1.5;
  opacity: 0;
  transform: translateY(-4px);
  transition: opacity 0.25s ease, transform 0.25s ease;
}

.msg.show {
  opacity: 1;
  transform: translateY(0);
  padding: 9px 12px;
}

.msg.success {
  background: #edfaf1;
  color: #15a34a;
}

.msg.error {
  background: #fff2f2;
  color: #e5484d;
}

/* ---- 底部切换链接 ---- */
.switch-line {
  margin: 20px 0 0;
  font-size: 12.5px;
  color: var(--text-2);
  text-align: left;
}

.switch-line a {
  color: var(--accent);
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
  transition: color 0.2s ease;
}

.switch-line a:hover {
  color: var(--accent-strong);
  text-decoration: underline;
}

.switch-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 16px;
  margin-top: 20px;
}

.switch-row .switch-line {
  margin: 0;
}

.site-hint {
  margin-left: 6px;
  font-size: 11.5px;
  color: var(--text-3);
}

.switch-line i {
  font-size: 11px;
  margin-right: 3px;
}

/* ---- 注册：密码要求 ---- */
.requirements {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 7px 14px;
  margin-bottom: 16px;
  padding: 12px 14px;
  background: #fafbfc;
  border: 1px solid var(--line);
  border-radius: 12px;
  font-size: 11.5px;
}

.requirement {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--text-3);
  transition: color 0.2s ease;
}

.requirement i {
  font-size: 11px;
}

.requirement.met {
  color: #15a34a;
}

/* ============ 强制登录弹窗（与 MainLayout 弹窗同风格） ============ */
.dialog-mask {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.32);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.25s ease, visibility 0.25s;
}

.dialog-mask.show {
  opacity: 1;
  visibility: visible;
}

.dialog {
  width: 90%;
  max-width: 340px;
  background: #fff;
  border-radius: 16px;
  padding: 26px 24px 20px;
  text-align: center;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.18);
  transform: translateY(12px) scale(0.96);
  opacity: 0;
  transition: transform 0.3s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}

.dialog-mask.show .dialog {
  transform: translateY(0) scale(1);
  opacity: 1;
}

.dialog-icon {
  width: 44px;
  height: 44px;
  margin: 0 auto 14px;
  border-radius: 50%;
  background: var(--accent-soft);
  color: #2f6bff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
}

.dialog-icon.warn {
  background: #fff3f2;
  color: #e5484d;
}

.dialog-title {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
  color: #1f2430;
}

.dialog-text {
  margin: 0 0 20px;
  font-size: 13px;
  line-height: 1.65;
  color: #7b8291;
}

.dialog-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}

.btn {
  min-width: 96px;
  height: 36px;
  padding: 0 16px;
  border: none;
  border-radius: 10px;
  font-size: 13px;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.22s ease, background 0.22s ease;
}

.btn.primary {
  background: var(--accent);
  color: #fff;
  box-shadow: 0 4px 14px rgba(47, 107, 255, 0.28);
}

.btn.primary:hover {
  background: var(--accent-strong);
  box-shadow: 0 6px 18px rgba(47, 107, 255, 0.34);
}

.btn.ghost {
  background: #f1f3f7;
  color: #5b6270;
}

.btn.ghost:hover {
  background: #e7eaf0;
}

.btn:active {
  transform: scale(0.97);
}

@media (max-width: 900px) {
  .form-side { padding: 32px 24px; }
  .form-inner { margin: 0 auto; }
  .requirements { grid-template-columns: 1fr; }
  .brand-mini { display: flex; }
}

@media (max-height: 620px) {
  .form-side { padding: 24px 32px; }
}

@media (prefers-reduced-motion: reduce) {
  .mode-panel,
  .mode-swap,
  .mode-enter-active,
  .mode-leave-active,
  .mode-head-enter-active,
  .mode-head-leave-active,
  .seg-thumb,
  .dialog,
  .dialog-mask {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
