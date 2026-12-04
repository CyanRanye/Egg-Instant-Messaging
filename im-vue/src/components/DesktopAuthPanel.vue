<template>
  <form class="da" novalidate @submit.prevent="onSubmit">
    <!-- 扫码登录入口：窗口右上角悬浮，注册/控制台模式下不出现 -->
    <button
      v-if="mode === 'login' || mode === 'email'"
      type="button"
      class="da-qr-entry"
      :class="{ on: qrOpen }"
      title="扫码登录"
      @click="qrOpen = true"
    >
      <i class="fas fa-qrcode"></i>
    </button>

    <Teleport to="body">
      <Transition name="da-qr">
        <div v-if="qrOpen" class="da-qr-backdrop" @click.self="qrOpen = false">
          <QrLoginPanel modal @close="qrOpen = false" @success="handleQrSuccess" />
        </div>
      </Transition>
    </Teleport>

    <!-- 可滚动区：放字段，底部按钮与入口永远钉在卡片底部，不会被裁掉 -->
    <div class="da-body">
      <div ref="scrollRef" class="da-scroll" :class="{ locked: switching }" @scroll="updateScrollState">
      <!-- 内容不足一屏时整块垂直居中；内容超出时自动归零，从上往下滚 -->
      <div class="da-main">
      <header class="da-head">
        <h1 class="da-title">{{ modeTitle }}</h1>
        <p class="da-sub">{{ modeSubtitle }}</p>
      </header>

      <div v-if="showSeg" class="da-seg" :class="'pos-' + segIndex">
        <span class="da-seg-thumb" :class="'pos-' + segIndex"></span>
        <button type="button" class="da-seg-btn" :class="{ on: mode === 'login' }" @click="switchTo('login')">
          密码登录
        </button>
        <button type="button" class="da-seg-btn" :class="{ on: mode === 'email' }" @click="switchTo('email')">
          邮箱验证码
        </button>
      </div>

      <div class="da-panel">
        <Transition name="da-panel" mode="out-in" @after-enter="onPanelSettled" @enter-cancelled="onPanelSettled">
          <div :key="mode" class="da-panel-inner">
            <!-- ===== 密码登录 ===== -->
            <template v-if="mode === 'login'">
              <div class="da-field">
                <label for="daLoginUser">账户号</label>
                <div class="da-control">
                  <i class="fas fa-user da-lead"></i>
                  <input
                    id="daLoginUser"
                    v-model="username"
                    class="da-input"
                    type="text"
                    placeholder="请输入账户号或邮箱"
                    autocomplete="username"
                    @input="filterInput"
                  >
                </div>
              </div>

              <div class="da-field">
                <label for="daLoginPwd">密码</label>
                <div class="da-control">
                  <i class="fas fa-lock da-lead"></i>
                  <input
                    id="daLoginPwd"
                    v-model="password"
                    class="da-input"
                    :type="showPassword ? 'text' : 'password'"
                    placeholder="请输入密码"
                    autocomplete="current-password"
                    @input="filterPassword"
                  >
                  <button
                    type="button"
                    class="da-trail"
                    :title="showPassword ? '隐藏密码' : '显示密码'"
                    @click="showPassword = !showPassword"
                  >
                    <i :class="showPassword ? 'fas fa-eye-slash' : 'fas fa-eye'"></i>
                  </button>
                </div>
              </div>

              <div class="da-row">
                <label class="da-check" title="勾选后本机下次启动直接用该账号登录">
                  <input v-model="rememberMe" type="checkbox">
                  <span>下次自动登录</span>
                </label>
              </div>

              <label class="da-check da-agree">
                <input v-model="agreeTerms" type="checkbox">
                <span>
                  我已阅读并同意
                  <a class="da-link" @click.prevent="openTerms('user')">《用户协议》</a>
                  和
                  <a class="da-link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
                </span>
              </label>

              <SlideCaptcha
                v-model="captchaPassed"
                :alert="captchaAlert"
                :verified-label="captchaVerifiedLabel"
                @verified="onCaptchaVerified"
              />
            </template>

            <!-- ===== 邮箱验证码登录 ===== -->
            <template v-else-if="mode === 'email'">
              <div class="da-field">
                <label for="daEmailUser">账户号</label>
                <div class="da-control">
                  <i class="fas fa-user da-lead"></i>
                  <input
                    id="daEmailUser"
                    v-model="username"
                    class="da-input"
                    type="text"
                    placeholder="请输入账户号"
                    autocomplete="username"
                    @input="filterInput"
                  >
                </div>
              </div>

              <div class="da-field">
                <label for="daEmailCode">验证码</label>
                <div class="da-control">
                  <i class="fas fa-shield-alt da-lead"></i>
                  <input
                    id="daEmailCode"
                    v-model="verifyCode"
                    class="da-input da-input--code"
                    type="text"
                    placeholder="6 位数字验证码"
                    autocomplete="off"
                    inputmode="numeric"
                    maxlength="6"
                    @input="onCodeInput"
                  >
                  <button type="button" class="da-code-btn" :disabled="sendCodeDisabled" @click="sendVerifyCode">
                    {{ sendCodeText }}
                  </button>
                </div>
              </div>

              <label class="da-check da-save-line" title="勾选后本机下次启动直接用该账号登录">
                <input v-model="rememberMe" type="checkbox">
                <span>下次自动登录</span>
              </label>

              <label class="da-check da-agree">
                <input v-model="agreeTerms" type="checkbox">
                <span>
                  我已阅读并同意
                  <a class="da-link" @click.prevent="openTerms('user')">《用户协议》</a>
                  和
                  <a class="da-link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
                </span>
              </label>

              <SlideCaptcha
                v-model="captchaPassed"
                :alert="captchaAlert"
                :verified-label="captchaVerifiedLabel"
                @verified="onCaptchaVerified"
              />
            </template>

            <!-- ===== 注册 ===== -->
            <template v-else-if="mode === 'register'">
              <div class="da-field">
                <label for="daRegUser">账户号</label>
                <div class="da-control">
                  <i class="fas fa-user da-lead"></i>
                  <input
                    id="daRegUser"
                    v-model="username"
                    class="da-input"
                    type="text"
                    placeholder="字母、数字、下划线"
                    autocomplete="username"
                    @input="onUsernameInput"
                  >
                </div>
              </div>

              <div class="da-field">
                <label for="daRegNick">昵称</label>
                <div class="da-control">
                  <i class="fas fa-id-badge da-lead"></i>
                  <input
                    id="daRegNick"
                    v-model="regNickname"
                    class="da-input"
                    type="text"
                    maxlength="36"
                    :placeholder="`最多 36 个字符${nicknameCount ? '（' + nicknameCount + '/36）' : ''}`"
                    autocomplete="nickname"
                  >
                </div>
              </div>

              <div class="da-field">
                <label for="daRegPwd">密码</label>
                <div class="da-control">
                  <i class="fas fa-lock da-lead"></i>
                  <input
                    id="daRegPwd"
                    v-model="password"
                    class="da-input"
                    :type="regShowPassword ? 'text' : 'password'"
                    placeholder="请输入密码"
                    autocomplete="new-password"
                    @input="onPasswordInput"
                  >
                  <button
                    type="button"
                    class="da-trail"
                    :title="regShowPassword ? '隐藏密码' : '显示密码'"
                    @click="regShowPassword = !regShowPassword"
                  >
                    <i :class="regShowPassword ? 'fas fa-eye-slash' : 'fas fa-eye'"></i>
                  </button>
                </div>
              </div>

              <div class="da-field">
                <label for="daRegPwd2">确认密码</label>
                <div class="da-control">
                  <i class="fas fa-lock da-lead"></i>
                  <input
                    id="daRegPwd2"
                    v-model="confirmPassword"
                    class="da-input"
                    :type="regShowPassword ? 'text' : 'password'"
                    placeholder="请再次输入密码"
                    autocomplete="new-password"
                    @input="onConfirmPasswordInput"
                  >
                </div>
              </div>

              <div class="da-reqs">
                <span class="da-req" :class="{ met: lengthValid }">
                  <i :class="lengthValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>至少 8 个字符
                </span>
                <span class="da-req" :class="{ met: uppercaseValid }">
                  <i :class="uppercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>包含大写字母
                </span>
                <span class="da-req" :class="{ met: lowercaseValid }">
                  <i :class="lowercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>包含小写字母
                </span>
                <span class="da-req" :class="{ met: numberValid }">
                  <i :class="numberValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>包含数字
                </span>
                <span class="da-req" :class="{ met: matchValid }">
                  <i :class="matchValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>两次密码一致
                </span>
              </div>
            </template>

          </div>
        </Transition>
      </div>
      </div>
      </div>
      <div class="da-fade" :class="{ show: canScroll && !atBottom }"></div>
    </div>

    <!-- 固定底栏：主按钮 + 结果消息 + 次要入口（永远可见） -->
    <div class="da-foot">
      <div class="da-actions">
        <button type="submit" class="da-submit" :disabled="submitDisabled">
          <i v-if="isLoading && loginTarget === 'user'" class="fas fa-spinner fa-spin"></i>
          {{ submitText }}
        </button>
        <!-- 直接进后台：不必先普通登录再退出登录（退出后又会掉回登录页） -->
        <button
          v-if="canConsole"
          type="button"
          class="da-console"
          :disabled="isLoading"
          title="用该账号登录并直接进入管理控制台"
          @click="onConsoleSubmit"
        >
          <i :class="isLoading && loginTarget === 'console' ? 'fas fa-circle-notch fa-spin' : 'fas fa-desktop'"></i>
          {{ consoleText }}
        </button>
      </div>

      <p class="da-msg" :class="[resultType, { show: !!resultMessage }]" :title="resultMessage">
        {{ resultMessage }}
      </p>

      <div class="da-alt" :class="{ single: mode !== 'register' }">
        <template v-if="mode === 'login'">
          <span class="da-alt-text">
            还没有账号？<a class="da-link strong" @click.prevent="switchTo('register')">立即注册</a>
          </span>
        </template>
        <template v-else-if="mode === 'email'">
          <span class="da-alt-text">
            账号没有邮箱？<a class="da-link strong" @click.prevent="switchTo('login')">用密码登录</a>
          </span>
        </template>
        <template v-else-if="mode === 'register'">
          <span class="da-alt-text">
            已有账号？<a class="da-link strong" @click.prevent="switchTo('login')">直接登录</a>
          </span>
        </template>
      </div>
    </div>

    <!-- 强制登录确认 -->
    <Teleport to="body">
      <Transition name="da-fade">
        <div v-if="showForceLoginModal" class="da-mask" @click.self="cancelForceLogin">
          <div class="da-dialog">
            <div class="da-dialog-icon"><i class="fas fa-exclamation"></i></div>
            <h3>账号已在其他地方登录</h3>
            <p>该账号当前已在其他设备登录，强制登录会使另一设备的会话下线。</p>
            <div class="da-dialog-actions">
              <button type="button" class="da-btn ghost" @click="cancelForceLogin">取消</button>
              <button type="button" class="da-btn primary" @click="confirmForceLogin">强制登录</button>
            </div>
          </div>
        </div>
      </Transition>
    </Teleport>

    <TermsModal :visible="showTerms" :initial-tab="termsType" @close="showTerms = false" />
  </form>
</template>

<script setup>
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import {
  getAdminProfile,
  getCaptchaStatus,
  checkAccountBan,
  verifyCredentials,
  checkAccountLogin,
  login,
  forceLogin,
  sendEmailCode,
  loginByEmail,
  registerUser
} from '@/api/components/DesktopAuthPanel.js'
import { setAccessToken } from '@/js/common/token-manager.js'
import TermsModal from '@/components/TermsModal.vue'
import SlideCaptcha from '@/components/SlideCaptcha.vue'
import QrLoginPanel from '@/components/QrLoginPanel.vue'
import { getCaptchaPass, setCaptchaPass, clearCaptchaPass, describeCaptchaRemain } from '@/js/common/captcha-store.js'
import { ensureDeviceId } from '@/js/common/device-id.js'

/**
 * Electron 专用登录表单
 * ------------------------------------------------------------
 * 与 Web 的 AuthPanel 完全独立：桌面端不需要「平台官网」入口，
 * 也不需要问候语，字段密度、底栏固定方式都按 460×720 的窗口重新设计。
 * 与 Web 端唯一共享的是底层工具（api / token / 验证码凭证 / 设备号）。
 */
const props = defineProps({
  // 进入表单时的初始模式
  initialMode: { type: String, default: 'login' },
  // 登录成功后的落盘动作，签名 (username, { remember })，remember=下次自动登录
  onAfterLogin: { type: Function, default: null }
})

const router = useRouter()

const mode = ref(normalizeMode(props.initialMode))
// 注册页用「已有账号？直接登录」而不是顶部切换条，避免和三个登录入口混在一起
const showSeg = computed(() => mode.value !== 'register')
const segIndex = computed(() => (['login', 'email'].indexOf(mode.value) + 2) % 2)
// 切换模式期间锁住滚动区，避免旧面板退场时闪一下滚动条
const switching = ref(false)

const username = ref('')
const regNickname = ref('')
const nicknameCount = computed(() => Array.from(String(regNickname.value || '')).length)
const password = ref('')
const confirmPassword = ref('')
const verifyCode = ref('')
const rememberMe = ref(false)
const agreeTerms = ref(false)
const showPassword = ref(false)
const regShowPassword = ref(false)
const isLoading = ref(false)
// 本次提交是「用户登录」还是「控制台登录」：两者登录流程完全一样，只有登录成功后的落点不同
const loginTarget = ref('user')
const resultMessage = ref('')
const resultType = ref('')
const showForceLoginModal = ref(false)
const showTerms = ref(false)
const termsType = ref('user')
const scrollRef = ref(null)
// 内容超出可滚动区时，底部给一条渐隐提示，避免用户以为「被裁掉了」
const canScroll = ref(false)
const atBottom = ref(false)

const captchaPassed = ref(false)
const captchaPassInfo = ref(null)
const captchaAlert = ref(false)
let captchaAlertTimer = null
let countdownTimer = null
let switchTimer = null

let currentDeviceId = null

function normalizeMode(m) {
  return ['login', 'register', 'email'].includes(m) ? m : 'login'
}

const modeTitle = computed(() => ({
  login: '登录 EIM',
  email: '邮箱验证码登录',
  register: '创建账号'
}[mode.value]))

const modeSubtitle = computed(() => ({
  login: '使用账户号与密码继续',
  email: '验证码将发送到账号绑定的邮箱',
  register: '填写以下信息完成注册'
}[mode.value]))

const submitText = computed(() => {
  if (isLoading.value && loginTarget.value === 'user') {
    if (mode.value === 'register') return '注册中...'
    return '登录中...'
  }
  if (mode.value === 'register') return '立即注册'
  // 只有密码登录区分「用户登录 / 控制台登录」，邮箱验证码仍是单一登录动作
  return mode.value === 'login' ? '用户登录' : '登录'
})

// 只有密码登录需要拆分：邮箱验证码与注册都不提供控制台入口
const canConsole = computed(() => mode.value === 'login')

const consoleText = computed(() =>
  isLoading.value && loginTarget.value === 'console' ? '校验中...' : '控制台登录'
)

const submitDisabled = computed(() => {
  if (isLoading.value) return true
  if (mode.value === 'register') return !allRequirementsMet.value
  return false
})

/* ---------------- 验证码凭证（设备级） ---------------- */

const captchaVerifiedLabel = computed(() => {
  const remain = captchaPassInfo.value
    ? describeCaptchaRemain(captchaPassInfo.value.remainSeconds)
    : ''
  return remain ? `本设备已验证 · ${remain}` : '安全验证已通过'
})

function refreshCaptchaPass() {
  captchaPassInfo.value = getCaptchaPass()
  captchaPassed.value = !!captchaPassInfo.value
}

async function verifyCaptchaPassRemote() {
  const pass = captchaPassInfo.value
  if (!pass) return
  try {
    const data = await getCaptchaStatus({ token: pass.token, deviceId: ensureDeviceId() })
    if (!data || !data.valid) {
      dropCaptchaPass()
      return
    }
    if (Number.isFinite(data.expiresAt)) {
      setCaptchaPass({ token: pass.token, expiresAt: data.expiresAt })
      refreshCaptchaPass()
    }
  } catch (e) {
    // 网络异常时按本地剩余时间走，最终由服务端裁决
  }
}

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

function onCaptchaVerified(payload) {
  if (payload && payload.token && Number.isFinite(payload.expiresAt)) {
    setCaptchaPass({ token: payload.token, expiresAt: payload.expiresAt })
  }
  refreshCaptchaPass()
}

function dropCaptchaPass() {
  clearCaptchaPass()
  refreshCaptchaPass()
}

/* ---------------- 消息 ---------------- */

function showError(message) {
  resultMessage.value = message
  resultType.value = 'error'
}

function showSuccess(message) {
  resultMessage.value = message
  resultType.value = 'success'
}

function clearMessage() {
  resultMessage.value = ''
  resultType.value = ''
}

/* ---------------- 输入清洗 ---------------- */

function filterInput() {
  username.value = username.value
    .replace(/[\u4e00-\u9fa5]/g, '')
    .replace(/[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\`\^\{\}$$$$\?\+\=\%\s]/g, '')
}

function filterPassword() {
  password.value = password.value
    .replace(/[\u4e00-\u9fa5]/g, '')
    .replace(/[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\@\`\^\{\}$$$$\?\+\=\%\s]/g, '')
}

function validateInput(input) {
  const forbiddenChars = /[\'\"\\;<>=\-\-$$\#\*\/\|\&\$\`\^\{\}$$$$\?\+\=\%\s]/g
  const hasChinese = /[\u4e00-\u9fa5]/.test(input)
  const sqlKeywords = /\b(select|insert|update|delete|drop|alter|create|exec|union|where|and|or|not|null|having|group by|order by|from|into|values|set|table|database|schema|procedure|function|trigger|view|index|constraint|foreign key|primary key)\b/gi

  if (hasChinese) return { valid: false, message: '账户号或密码不能包含中文' }
  if (forbiddenChars.test(input)) return { valid: false, message: '包含非法字符（如：\' " ; < > 等）' }
  if (sqlKeywords.test(input)) return { valid: false, message: '检测到可疑关键词' }
  return { valid: true }
}

const SQL_INJECTION_KEYWORDS = [
  'SELECT', 'INSERT', 'UPDATE', 'DELETE', 'DROP', 'UNION', 'OR', 'AND',
  'EXEC', 'EXECUTE', 'TRUNCATE', 'CREATE', 'ALTER', 'SHUTDOWN', 'XP_',
  '--', '/*', '*/', 'WAITFOR', 'DELAY', 'CHAR', 'CONVERT', 'CAST'
]

function sanitizeInput(input, maxLength = 50) {
  if (typeof input !== 'string') return ''
  let out = input.length > maxLength ? input.substring(0, maxLength) : input
  out = out.trim().replace(/[\\'"<>;]/g, '')
  const upper = out.toUpperCase()
  for (const keyword of SQL_INJECTION_KEYWORDS) {
    if (upper.includes(keyword)) throw new Error('检测到潜在的不安全输入')
  }
  return out
}

function validateUsername(name) {
  try {
    const value = sanitizeInput(name, 20)
    const allowedChars = /^[a-zA-Z0-9_]+$/
    if (/[\u4e00-\u9fa5]/.test(value) || !allowedChars.test(value)) {
      return { valid: false, message: '账户号不能包含中文，只能使用字母、数字和下划线' }
    }
    return { valid: true }
  } catch (e) {
    return { valid: false, message: '输入包含不安全字符' }
  }
}

function onUsernameInput() {
  try {
    username.value = sanitizeInput(username.value, 20)
    const validation = validateUsername(username.value)
    if (!validation.valid) showError(validation.message)
    else clearMessage()
  } catch (e) {
    showError('输入包含不安全字符')
  }
}

function onPasswordInput() {
  try {
    password.value = sanitizeInput(password.value, 50)
  } catch (e) {
    showError('输入包含不安全字符')
  }
}

function onConfirmPasswordInput() {
  try {
    confirmPassword.value = sanitizeInput(confirmPassword.value, 50)
  } catch (e) {
    showError('输入包含不安全字符')
  }
}

function onCodeInput() {
  verifyCode.value = verifyCode.value.replace(/\D/g, '').substring(0, 6)
}

/* ---------------- 密码强度 ---------------- */

const lengthValid = computed(() => password.value.length >= 8)
const uppercaseValid = computed(() => /[A-Z]/.test(password.value))
const lowercaseValid = computed(() => /[a-z]/.test(password.value))
const numberValid = computed(() => /\d/.test(password.value))
const matchValid = computed(() => password.value === confirmPassword.value && password.value !== '')
const allRequirementsMet = computed(() =>
  lengthValid.value && uppercaseValid.value && lowercaseValid.value && numberValid.value && matchValid.value
)

/* ---------------- 模式切换 ---------------- */

function switchTo(target) {
  if (mode.value === target) return
  // 过渡期间隐藏滚动条：旧面板更高，退场瞬间会撑出滚动条闪一下
  switching.value = true
  clearTimeout(switchTimer)
  switchTimer = setTimeout(onPanelSettled, 600)

  mode.value = target
  verifyCode.value = ''
  loginTarget.value = 'user'
  clearMessage()
  nextTick(() => {
    const input = scrollRef.value && scrollRef.value.querySelector('input')
    if (input) input.focus()
  })
}

function onPanelSettled() {
  clearTimeout(switchTimer)
  switching.value = false
  nextTick(updateScrollState)
}

/** 记录滚动状态：只有真的超出，才显示底部渐隐 */
function updateScrollState() {
  const el = scrollRef.value
  if (!el) return
  canScroll.value = el.scrollHeight - el.clientHeight > 2
  atBottom.value = el.scrollTop + el.clientHeight >= el.scrollHeight - 2
}

/* ---------------- 记住我 / 协议 ---------------- */

function storeLoginData(uname, remember) {
  try {
    if (remember) localStorage.setItem('rememberedUsername', uname)
    else localStorage.removeItem('rememberedUsername')
  } catch (e) {
    console.error('[桌面登录] 存储记住状态失败:', e)
  }
}

function openTerms(type) {
  termsType.value = type
  showTerms.value = true
}

/* ---------------- 登录 ---------------- */

async function performLogin(uname, pwd, deviceId, remember, captchaToken) {
  try {
    storeLoginData(uname, remember)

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

      if (data.captchaToken && Number.isFinite(data.captchaExpiresAt)) {
        setCaptchaPass({
          token: data.captchaToken,
          expiresAt: data.captchaExpiresAt,
          deviceId: data.deviceId
        })
        refreshCaptchaPass()
      }

      await finishLogin(uname)
    } else {
      showError((data && data.message) || '登录失败')
      isLoading.value = false
    }
  } catch (error) {
    if (error.status === 428) {
      // 428：服务端要求先完成人机验证（凭证过期/被吊销/设备不匹配）
      dropCaptchaPass()
      showError(error.message || '请先完成滑动验证')
    } else {
      showError(error.message || '网络错误，请稍后重试')
    }
    isLoading.value = false
    console.error('[桌面登录] 登录错误:', error)
  }
}

/**
 * 登录成功后的落点
 * 用户登录 → 主界面；控制台登录 → 验管理员权限后直接进后台。
 * 这样「想进控制台但登录态失效」不必先普通登录再退出登录（退出后又掉回登录页）。
 */
async function finishLogin(uname) {
  if (props.onAfterLogin) {
    try {
      await props.onAfterLogin(uname, { remember: rememberMe.value, target: loginTarget.value })
    } catch (e) {
      console.error('[桌面登录] 保存账号失败:', e)
    }
  }
  if (loginTarget.value === 'console') {
    await enterConsoleAfterLogin()
    return
  }
  showSuccess('登录成功，正在连接服务器...')
  setTimeout(() => router.push('/logging'), 800)
}

// ── 扫码登录 ──
const qrOpen = ref(false)

/**
 * 扫码登录成功。
 *
 * 凭证由服务端在「旧设备已下线」之后签发，这里复用密码登录的收尾路径，
 * 不额外触发任何在线状态写入（服务端已在签发时完成）。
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
    qrOpen.value = false
    await finishLogin(data.username || '')
  } catch (e) {
    console.error('[桌面扫码登录] 登录后处理失败:', e)
    qrOpen.value = false
    showError(e?.message || '登录后处理失败，请重试')
  }
}

/** 控制台登录：管理员直接进后台，非管理员退回普通用户身份继续用 */
async function enterConsoleAfterLogin() {
  showSuccess('登录成功，正在校验管理员权限...')
  try {
    await getAdminProfile()

    // 本窗口原地变成控制台窗口：铺满工作区并打上 console 标记，
    // 之后从账号列表点同一账号会另开聊天窗口，不会复用这个停在 /admin 的窗口
    const eapi = window.electronAPI
    if (eapi && eapi.enterConsoleWindow) {
      try {
        await eapi.enterConsoleWindow()
      } catch (e) {
        console.warn('[桌面登录] 标记控制台窗口失败:', e)
      }
    }
    await router.replace('/admin')
  } catch (e) {
    console.error('[桌面登录] 进入控制台失败:', e)
    // fetch 网络中断抛 TypeError
    if (e instanceof TypeError) {
      showError('网络异常，无法进入控制台')
      isLoading.value = false
      return
    }
    if (e.status === 403) {
      // 账号能登录，只是没有后台权限。此时再让用户「重新登录」会撞上「已在其他地方登录」，
      // 直接按普通用户放行进主界面，流程不中断
      showError('该账号不是管理员，将以普通用户身份进入')
      setTimeout(() => router.push('/logging'), 1200)
      return
    }
    showError(e.status === 401 ? '登录状态已失效，请重新登录' : '进入控制台失败，请重试')
    isLoading.value = false
  }
}

async function handleLogin() {
  clearMessage()
  const captchaToken = ensureCaptcha()
  if (!captchaToken) return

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
  if (!username.value.trim() || !password.value) {
    showError('请输入账户号和密码')
    return
  }

  isLoading.value = true
  currentDeviceId = ensureDeviceId()

  try {
    const banCheckData = await checkAccountBan(username.value)
    if (banCheckData && banCheckData.isBanned) {
      showError('该账号已封禁，禁止登录')
      isLoading.value = false
      return
    }

    await verifyCredentials({
      username: username.value,
      password: password.value
    })

    // 查询失败不阻断后续登录（与原逻辑一致）
    let checkData = null
    try {
      checkData = await checkAccountLogin({ username: username.value })
    } catch (e) {
      // 在线状态查询失败时静默忽略
    }

    if (checkData && checkData.isOnline) {
      showForceLoginModal.value = true
      isLoading.value = false
      return
    }

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value, captchaToken)
  } catch (error) {
    showError(error.message || '网络错误')
    isLoading.value = false
    console.error('[桌面登录] 登录错误:', error)
  }
}

function cancelForceLogin() {
  showForceLoginModal.value = false
  showError('登录已取消')
}

async function confirmForceLogin() {
  showForceLoginModal.value = false
  const captchaToken = ensureCaptcha()
  if (!captchaToken) return
  isLoading.value = true

  try {
    await forceLogin({
      username: username.value,
      deviceId: currentDeviceId
    })

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value, captchaToken)
  } catch (error) {
    showError(error.message || '强制登录失败')
    isLoading.value = false
    console.error('[桌面登录] 强制登录错误:', error)
  }
}

/* ---------------- 邮箱验证码 ---------------- */

const sendCodeDisabled = ref(false)
const sendCodeText = ref('发送验证码')

function startCountdown(seconds) {
  sendCodeDisabled.value = true
  let left = seconds
  sendCodeText.value = `${left}s`
  countdownTimer = setInterval(() => {
    left--
    if (left <= 0) {
      clearInterval(countdownTimer)
      countdownTimer = null
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
    } else {
      sendCodeText.value = `${left}s`
    }
  }, 1000)
}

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

async function handleEmailLogin() {
  clearMessage()
  if (!ensureCaptcha()) return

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
    showError('请输入完整的 6 位验证码')
    return
  }

  isLoading.value = true
  try {
    const data = await loginByEmail({ username: uname, code })

    if (data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

      await finishLogin(uname)
    } else {
      showError((data && data.message) || '登录失败')
      isLoading.value = false
    }
  } catch (error) {
    showError(error.message || '网络错误，请稍后重试')
    isLoading.value = false
    console.error('[桌面登录] 邮箱登录错误:', error)
  }
}

/* ---------------- 注册 ---------------- */

async function handleRegister() {
  clearMessage()
  try {
    const sanitizedUsername = sanitizeInput(username.value, 20)
    const sanitizedPassword = sanitizeInput(password.value, 50)

    const usernameValidation = validateUsername(sanitizedUsername)
    if (!usernameValidation.valid) {
      showError(usernameValidation.message)
      return
    }
    if (!allRequirementsMet.value) {
      showError('请满足所有密码要求')
      return
    }

    const nicknameValue = String(regNickname.value || '').trim()
    if (Array.from(nicknameValue).length > 36) {
      showError('昵称最多 36 个字符')
      return
    }

    isLoading.value = true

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
      showSuccess('注册成功，正在切换到登录...')
      username.value = sanitizedUsername
      password.value = ''
      confirmPassword.value = ''
      setTimeout(() => {
        isLoading.value = false
        switchTo('login')
        showSuccess('注册成功，请登录')
      }, 900)
    } else {
      showError('注册失败')
      isLoading.value = false
    }
  } catch (error) {
    showError('注册失败：发生错误')
    isLoading.value = false
    console.error('[桌面登录] 注册错误:', error)
  }
}

/* ---------------- 提交 ---------------- */

/**
 * @param {'user'|'console'} target 本次提交的落点：普通登录 / 登录后进控制台
 * 两条路径的校验完全一致（验证码、协议、密码、在线检测），只有成功后的跳转不同
 */
function submitWith(target) {
  if (isLoading.value) return
  loginTarget.value = target
  clearMessage()
  if (mode.value === 'login') return handleLogin()
  if (mode.value === 'email') return handleEmailLogin()
  return handleRegister()
}

function onSubmit() {
  submitWith('user')
}

function onConsoleSubmit() {
  if (!canConsole.value) return
  submitWith('console')
}

/* ---------------- 生命周期 ---------------- */

onMounted(() => {
  refreshCaptchaPass()
  verifyCaptchaPassRemote()

  // 只回填账号，不替用户勾「下次自动登录」（勾选是有代价的：本机启动直接进账号）
  const remembered = localStorage.getItem('rememberedUsername')
  if (remembered) username.value = remembered
  if (localStorage.getItem('agreedToTerms') === '1') agreeTerms.value = true

  nextTick(() => {
    updateScrollState()
    const input = scrollRef.value && scrollRef.value.querySelector('input')
    if (input) input.focus()
  })
  window.addEventListener('resize', updateScrollState)
})

// 底栏高度随消息变化，重新测一次可滚动状态
watch(resultMessage, () => nextTick(updateScrollState))

watch(agreeTerms, (val) => {
  try {
    if (val) localStorage.setItem('agreedToTerms', '1')
    else localStorage.removeItem('agreedToTerms')
  } catch (e) {
    /* 隐私模式下忽略 */
  }
})

onUnmounted(() => {
  window.removeEventListener('resize', updateScrollState)
  if (countdownTimer) {
    clearInterval(countdownTimer)
    countdownTimer = null
  }
  clearTimeout(captchaAlertTimer)
})
</script>

<style scoped>
.da {
  /* 扫码入口以此为定位上下文 */
  position: relative;
  --accent: #2f6bff;
  --accent-strong: #2559e0;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --text-3: #adb3c0;
  --line: #edeff3;

  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--text);
}

/* 字段区可滚动，滚动条极细；底栏不参与滚动 */
.da-body {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.da-scroll {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 0 2px 8px;
  scrollbar-width: thin;
  scrollbar-color: #dbe1ea transparent;
}
/* 模式切换期间临时藏起滚动条，避免旧面板退场时闪一下 */
.da-scroll.locked { scrollbar-width: none; }
.da-scroll.locked::-webkit-scrollbar { width: 0; height: 0; }
/* 还有内容没露出来时，底部渐隐提示（不遮挡点击） */
.da-fade {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 34px;
  background: linear-gradient(to bottom, rgba(255, 255, 255, 0), #fff 82%);
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.18s ease;
}
.da-fade.show { opacity: 1; }
.da-main {
  width: 100%;
  margin: auto 0;
}
.da-scroll::-webkit-scrollbar { width: 4px; }
.da-scroll::-webkit-scrollbar-thumb {
  background: #dbe1ea;
  border-radius: 2px;
}

.da-head {
  padding: 2px 44px 14px 0;
}

/* ===== 扫码登录 ===== */
.da-qr-entry {
  position: absolute;
  top: 0;
  right: 0;
  z-index: 5;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.92);
  color: var(--text-2);
  font-size: 14px;
  cursor: pointer;
  transition: color 0.18s ease, border-color 0.18s ease, background 0.18s ease, transform 0.18s ease;
}

.da-qr-entry:hover,
.da-qr-entry.on {
  color: var(--accent);
  border-color: rgba(47, 107, 255, 0.35);
  background: var(--accent-soft);
}

.da-qr-entry:active {
  transform: scale(0.94);
}

.da-qr-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: rgba(15, 23, 42, 0.42);
  backdrop-filter: blur(3px);
}

.da-qr-enter-active {
  transition: opacity 0.24s ease;
}

.da-qr-leave-active {
  transition: opacity 0.18s ease;
}

.da-qr-enter-from,
.da-qr-leave-to {
  opacity: 0;
}

.da-qr-enter-active :deep(.qr-overlay) {
  animation: da-qr-pop 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}

@keyframes da-qr-pop {
  from {
    transform: scale(0.94) translateY(10px);
    opacity: 0;
  }
  to {
    transform: scale(1) translateY(0);
    opacity: 1;
  }
}
.da-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 0.2px;
}
.da-sub {
  margin: 5px 0 0;
  font-size: 12px;
  color: var(--text-2);
}

/* ---- 密码登录 / 邮箱验证码 分段控件 ---- */
.da-seg {
  position: relative;
  display: flex;
  margin-bottom: 16px;
  padding: 3px;
  background: #f1f3f7;
  border-radius: 10px;
}
.da-seg-thumb {
  position: absolute;
  top: 3px;
  left: 3px;
  width: calc((100% - 6px) / 2);
  height: calc(100% - 6px);
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
  transition: transform 0.34s cubic-bezier(0.34, 1.1, 0.64, 1);
}
.da-seg-thumb.pos-1 { transform: translateX(100%); }
.da-seg-btn {
  position: relative;
  z-index: 1;
  flex: 1;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 8px;
  font-size: 12.5px;
  color: var(--text-2);
  cursor: pointer;
  transition: color 0.24s ease;
}
.da-seg-btn.on {
  color: var(--accent);
  font-weight: 600;
}

/* ---- 字段 ---- */
.da-field { margin-bottom: 12px; }
.da-field > label {
  display: block;
  margin-bottom: 5px;
  font-size: 12px;
  font-weight: 500;
  color: #5b6270;
}
.da-control { position: relative; }
.da-input {
  width: 100%;
  height: 42px;
  box-sizing: border-box;
  padding: 0 12px 0 36px;
  border: 1px solid #e6e9f0;
  border-radius: 10px;
  background: #fafbfc;
  font-size: 13px;
  color: var(--text);
  outline: none;
  transition: border-color 0.2s ease, background 0.2s ease, box-shadow 0.2s ease;
}
.da-input::placeholder { color: #b9bfcb; }
.da-input:focus {
  border-color: var(--accent);
  background: #fff;
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}
.da-input--code { padding-right: 100px; letter-spacing: 1px; }
.da-lead {
  position: absolute;
  left: 13px;
  top: 50%;
  transform: translateY(-50%);
  font-size: 12.5px;
  color: #b9bfcb;
  pointer-events: none;
  transition: color 0.2s ease;
}
.da-control:focus-within .da-lead { color: var(--accent); }
.da-trail {
  position: absolute;
  right: 5px;
  top: 50%;
  transform: translateY(-50%);
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #b9bfcb;
  font-size: 12.5px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: color 0.2s ease, background 0.2s ease;
}
.da-trail:hover { color: var(--accent); background: #f1f3f7; }
.da-code-btn {
  position: absolute;
  right: 5px;
  top: 50%;
  transform: translateY(-50%);
  min-width: 88px;
  height: 30px;
  padding: 0 10px;
  border: none;
  border-radius: 8px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.2s ease, color 0.2s ease;
}
.da-code-btn:hover:not(:disabled) { background: #e2ecff; }
.da-code-btn:disabled { background: #f1f3f7; color: var(--text-3); cursor: not-allowed; }

/* ---- 勾选行 ---- */
.da-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 2px 0 10px;
}
.da-check {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  font-size: 12px;
  line-height: 1.55;
  color: #5b6270;
  cursor: pointer;
  user-select: none;
}
.da-check input[type='checkbox'] {
  width: 13px;
  height: 13px;
  margin: 2px 0 0;
  accent-color: var(--accent);
  cursor: pointer;
  flex: 0 0 13px;
}
.da-agree { margin-bottom: 12px; }
.da-save-line { margin-bottom: 12px; }
.da-link {
  color: var(--accent);
  text-decoration: none;
  cursor: pointer;
}
.da-link:hover { color: var(--accent-strong); text-decoration: underline; }
.da-link.strong { font-weight: 600; }

/* ---- 注册：密码要求 ---- */
.da-reqs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px 12px;
  padding: 10px 12px;
  background: #fafbfc;
  border: 1px solid var(--line);
  border-radius: 10px;
  font-size: 11.5px;
  color: var(--text-3);
}
.da-req {
  display: flex;
  align-items: center;
  gap: 5px;
}
.da-req i { font-size: 10px; }
.da-req.met { color: #15a34a; }

.da-note {
  margin: 4px 0 0;
  font-size: 11.5px;
  color: var(--text-3);
  line-height: 1.6;
}

/* ---- 固定底栏 ---- */
.da-foot {
  flex: 0 0 auto;
  padding-top: 12px;
  border-top: 1px solid #f3f5f8;
  margin-top: 4px;
}
.da-actions {
  display: flex;
  align-items: stretch;
  gap: 8px;
}
.da-submit {
  flex: 1 1 auto;
  min-width: 0;
  height: 42px;
  border: none;
  border-radius: 10px;
  background: var(--accent);
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 1px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.22);
  transition: background 0.22s ease, transform 0.18s ease, box-shadow 0.22s ease;
}
.da-submit:hover:not(:disabled) {
  background: var(--accent-strong);
  transform: translateY(-1px);
  box-shadow: 0 8px 20px rgba(47, 107, 255, 0.28);
}
.da-submit:active:not(:disabled) { transform: translateY(0); }
.da-submit:disabled { opacity: 0.55; cursor: not-allowed; box-shadow: none; }

/* 「控制台登录」：与主按钮并排但明显次一级，白色描边胶囊 */
.da-console {
  flex: 0 0 auto;
  min-width: 122px;
  height: 42px;
  padding: 0 12px;
  border: 1px solid #d7e3f5;
  border-radius: 10px;
  background: #f7faff;
  color: #3b74bd;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  transition: background 0.2s ease, border-color 0.2s ease, color 0.2s ease;
}
.da-console i { font-size: 11.5px; }
.da-console:hover:not(:disabled) {
  background: #eef5ff;
  border-color: #bcd8f7;
  color: var(--accent);
}
.da-console:active:not(:disabled) { background: #e6f0ff; }
.da-console:disabled { opacity: 0.5; cursor: not-allowed; }

/* 结果消息：与 Web 登录页一致的浅色提示框，出现/消失都做高度过渡，不硬跳 */
.da-msg {
  box-sizing: border-box;
  margin: 0;
  padding: 0 12px;
  max-height: 0;
  border-radius: 10px;
  font-size: 12px;
  line-height: 1.5;
  text-align: center;
  overflow: hidden;
  opacity: 0;
  transform: translateY(-4px);
  transition: max-height 0.22s ease, padding 0.22s ease, margin 0.22s ease,
              opacity 0.18s ease, transform 0.18s ease;
}
.da-msg.show {
  margin-top: 10px;
  padding: 9px 12px;
  max-height: 200px;
  opacity: 1;
  transform: translateY(0);
}
.da-msg.error { background: #fff2f2; color: #e5484d; }
.da-msg.success { background: #edfaf1; color: #15a34a; }
/* 有提示框时和下方入口拉开一点，避免挤在一起 */
.da-msg.show + .da-alt { margin-top: 10px; }

.da-alt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--text-2);
  min-height: 20px;
}
.da-alt.single { justify-content: center; }
.da-alt-text { white-space: nowrap; }
.da-alt-text i { font-size: 10px; margin-right: 2px; }

/* ---- 面板切换：旧面板快速退场，新面板稍慢一点落位，避免生硬 */ 
.da-panel-inner { width: 100%; }
.da-panel-enter-active {
  transition: opacity 0.26s cubic-bezier(0.22, 1, 0.36, 1),
              transform 0.26s cubic-bezier(0.22, 1, 0.36, 1);
}
.da-panel-leave-active { transition: opacity 0.13s ease, transform 0.13s ease; }
.da-panel-enter-from { opacity: 0; transform: translateY(10px) scale(0.99); }
.da-panel-leave-to { opacity: 0; transform: translateY(-4px); }

/* ---- 强制登录弹窗 ---- */
/* 弹窗 Teleport 到 body，脱离了 .da 的 CSS 变量作用域，
   这里必须重新声明配色，否则 var(--accent) 取不到值 → 主按钮背景透明、白字看不见 */
.da-mask {
  --accent: #2f6bff;
  --accent-strong: #2559e0;

  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(15, 23, 42, 0.34);
  backdrop-filter: blur(2px);
}
.da-dialog {
  width: 88%;
  max-width: 328px;
  padding: 24px 22px 18px;
  border-radius: 16px;
  background: #fff;
  text-align: center;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.2);
}
.da-dialog-icon {
  width: 42px;
  height: 42px;
  margin: 0 auto 12px;
  border-radius: 50%;
  background: #fff3f2;
  color: #e5484d;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
}
.da-dialog h3 {
  margin: 0 0 8px;
  font-size: 15px;
  font-weight: 600;
}
.da-dialog p {
  margin: 0 0 18px;
  font-size: 12.5px;
  line-height: 1.65;
  color: #7b8291;
}
.da-dialog-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}
.da-btn {
  min-width: 92px;
  height: 34px;
  border: none;
  border-radius: 9px;
  font-size: 12.5px;
  cursor: pointer;
}
.da-btn.primary { background: var(--accent); color: #fff; }
.da-btn.primary:hover { background: var(--accent-strong); }
.da-btn.ghost { background: #f1f3f7; color: #5b6270; }

.da-fade-enter-active,
.da-fade-leave-active { transition: opacity 0.2s ease; }
.da-fade-enter-from,
.da-fade-leave-to { opacity: 0; }

@media (prefers-reduced-motion: reduce) {
  .da-seg-thumb,
  .da-panel-enter-active,
  .da-panel-leave-active,
  .da-submit { transition-duration: 0.01ms !important; }
}
</style>
