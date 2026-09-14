<template>
  <div class="app-login-page">
    <!-- 顶部品牌区 -->
    <div class="brand-area">
      <div class="brand-logo">
        <img src="@/img/头像.png" alt="EIM Logo" class="logo-img" />
      </div>
      <h1 class="brand-title">{{ greeting }}</h1>
      <p class="brand-subtitle">{{ subtitle }}</p>
    </div>

    <!-- 表单卡片 -->
    <div class="form-card">
      <!-- 模式切换 -->
      <div class="mode-tabs">
        <button
          class="mode-tab"
          :class="{ active: mode === 'login' }"
          @click="switchMode('login')"
        >
          登录
        </button>
        <button
          class="mode-tab"
          :class="{ active: mode === 'register' }"
          @click="switchMode('register')"
        >
          注册
        </button>
        <span class="tab-indicator" :class="mode"></span>
      </div>

      <!-- 登录表单 -->
      <div v-show="mode === 'login'" class="form-body">
        <div class="field">
          <input
            ref="loginUsernameRef"
            v-model="username"
            class="field-input"
            type="text"
            placeholder="用户名"
            autocomplete="username"
            @input="filterInput"
          />
        </div>

        <div class="field">
          <input
            v-model="password"
            class="field-input"
            :type="showPassword ? 'text' : 'password'"
            placeholder="密码"
            autocomplete="current-password"
            @input="filterPassword"
            @keyup.enter="handleLogin"
          />
          <button class="eye-btn" type="button" @click="showPassword = !showPassword">
            {{ showPassword ? '隐藏' : '显示' }}
          </button>
        </div>

        <label class="agree-row">
          <input v-model="agreeTerms" type="checkbox" />
          <span class="agree-text">
            我已阅读并同意
            <a href="javascript:;" @click.prevent.stop="openTerms('user')">《用户协议》</a>
            和
            <a href="javascript:;" @click.prevent.stop="openTerms('privacy')">《隐私政策》</a>
          </span>
        </label>

        <label class="remember-row">
          <input v-model="rememberMe" type="checkbox" />
          <span>记住用户名</span>
        </label>

        <button class="submit-btn" :disabled="isLoading" @click="handleLogin">
          <span v-if="isLoading" class="spinner"></span>
          <span>{{ isLoading ? '登录中...' : '登 录' }}</span>
        </button>

        <p class="switch-hint">
          还没有账号？<a href="javascript:;" @click.prevent="switchMode('register')">立即注册</a>
        </p>
      </div>

      <!-- 注册表单 -->
      <div v-show="mode === 'register'" class="form-body">
        <div class="field">
          <input
            ref="regUsernameRef"
            v-model="username"
            class="field-input"
            type="text"
            placeholder="用户名（字母、数字、下划线）"
            autocomplete="username"
            @input="onUsernameInput"
          />
        </div>

        <div class="field">
          <input
            v-model="password"
            class="field-input"
            :type="showPassword ? 'text' : 'password'"
            placeholder="密码（8 位以上，含大小写与数字）"
            autocomplete="new-password"
            @input="onPasswordInput"
          />
          <button class="eye-btn" type="button" @click="showPassword = !showPassword">
            {{ showPassword ? '隐藏' : '显示' }}
          </button>
        </div>

        <div class="field">
          <input
            v-model="confirmPassword"
            class="field-input"
            :type="showPassword ? 'text' : 'password'"
            placeholder="确认密码"
            autocomplete="new-password"
            @input="onConfirmPasswordInput"
            @keyup.enter="handleRegister"
          />
        </div>

        <!-- 密码强度指示 -->
        <div class="pwd-rules">
          <span class="rule" :class="{ ok: lengthValid }">8 位以上</span>
          <span class="rule" :class="{ ok: uppercaseValid }">含大写</span>
          <span class="rule" :class="{ ok: lowercaseValid }">含小写</span>
          <span class="rule" :class="{ ok: numberValid }">含数字</span>
          <span class="rule" :class="{ ok: matchValid }">两次一致</span>
        </div>

        <label class="agree-row">
          <input v-model="agreeTerms" type="checkbox" />
          <span class="agree-text">
            我已阅读并同意
            <a href="javascript:;" @click.prevent.stop="openTerms('user')">《用户协议》</a>
            和
            <a href="javascript:;" @click.prevent.stop="openTerms('privacy')">《隐私政策》</a>
          </span>
        </label>

        <button class="submit-btn" :disabled="isLoading" @click="handleRegister">
          <span v-if="isLoading" class="spinner"></span>
          <span>{{ isLoading ? '注册中...' : '注 册' }}</span>
        </button>

        <p class="switch-hint">
          已有账号？<a href="javascript:;" @click.prevent="switchMode('login')">返回登录</a>
        </p>
      </div>

      <!-- 消息提示 -->
      <Transition name="msg">
        <div v-if="resultMessage" class="result-msg" :class="resultType">
          {{ resultMessage }}
        </div>
      </Transition>
    </div>

    <!-- 强制登录确认 -->
    <div v-if="showForceLoginModal" class="modal-mask" @click.self="showForceLoginModal = false">
      <div class="modal-box">
        <h3 class="modal-title">账号已在其他设备登录</h3>
        <p class="modal-desc">继续登录将强制退出其他设备上的会话，是否继续？</p>
        <div class="modal-actions">
          <button class="modal-btn ghost" @click="showForceLoginModal = false">取消</button>
          <button class="modal-btn primary" @click="confirmForceLogin">继续登录</button>
        </div>
      </div>
    </div>

    <!-- 协议弹窗 -->
    <TermsModal :visible="showTerms" :initial-tab="termsType" fullscreen @close="showTerms = false" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { setAccessToken } from '@/js/common/token-manager.js'
import TermsModal from '@/components/TermsModal.vue'
import { purgeStaleAppPrefs, markAppSession } from '@/js/common/app-prefs.js'
import { generateDeviceId, ensureDeviceId } from '@/js/common/device-id.js'

const router = useRouter()

/* ============================================================
 * 登录页入口守卫
 * ------------------------------------------------------------
 * 三种情况需要先清掉本地残留再重新登录：
 *   1. 曾经登录成功（localStorage.appSession），用户主动回到登录页
 *   2. 曾经进入过启动页（localStorage.appLoaded），流程未走完
 *   3. URL 上带 ?reset=1，由退出登录处跳转而来
 * 注意：不做「有 token 就自动跳主界面」的前向跳转——
 *   APP 端登录成功后是 push('/app/loading')，路由变化会销毁本组件，
 *   不存在登录成功后又被守卫弹回的问题；
 *   而冷启动时 token 由 WebView Cookie 决定是否存在，
 *   自动前跳会造成「刚打开 APP 就被甩进主界面」的错觉。
 * ============================================================ */
purgeStaleAppPrefs({ force: true })

/* ============================================================
 * APP 端专属登录页
 * ------------------------------------------------------------
 * 与 Web 端 login.vue 的差异：
 *   1. 仅保留「密码登录」与「注册」两个功能
 *      （不含邮箱验证码登录、管理员登录）
 *   2. 移动端竖向布局，触控目标更大，适配安全区
 *   3. 不含 Electron 相关逻辑（窗口控制、本地存储桥接）
 * 接口调用与校验规则与 Web 端保持一致，避免行为分叉。
 * ============================================================ */

// 当前模式：'login' | 'register'
const mode = ref('login')

// 表单状态
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const rememberMe = ref(false)
const agreeTerms = ref(false)
const showPassword = ref(false)
const isLoading = ref(false)
const resultMessage = ref('')
const resultType = ref('')
const showForceLoginModal = ref(false)
const showTerms = ref(false)
const termsType = ref('user')

const loginUsernameRef = ref(null)
const regUsernameRef = ref(null)

// 强制登录时使用的设备 ID
let currentDeviceId = null

const greeting = ref('欢迎回来')
const subtitle = ref('我们已为您准备好一切')

// 密码强度校验
const lengthValid = computed(() => password.value.length >= 8)
const uppercaseValid = computed(() => /[A-Z]/.test(password.value))
const lowercaseValid = computed(() => /[a-z]/.test(password.value))
const numberValid = computed(() => /\d/.test(password.value))
const matchValid = computed(
  () => password.value === confirmPassword.value && password.value !== ''
)

/* ===== 模式切换 ===== */
function switchMode(target) {
  if (mode.value === target) return
  mode.value = target
  password.value = ''
  confirmPassword.value = ''
  clearMessage()
  nextTick(() => {
    const ref = target === 'register' ? regUsernameRef : loginUsernameRef
    if (ref.value) ref.value.focus()
  })
}

/* ===== 问候语 ===== */
function getGreeting() {
  const hour = new Date().getHours()
  let g, s

  if (hour >= 6 && hour < 8) {
    g = '晨光熹微'
    s = '今天也是元气满满的一天呢~'
  } else if (hour >= 8 && hour < 11.5) {
    g = '上午好'
    s = '消息已整装待发，随时准备为您传递'
  } else if (hour >= 11.5 && hour < 13.67) {
    g = '中午好'
    s = '午休时间，别忘了回复重要消息'
  } else if (hour >= 13.67 && hour < 17) {
    g = '下午好'
    s = '高效沟通可以事半功倍，已为您准备好一切'
  } else if (hour >= 17 && hour < 19) {
    g = '傍晚好'
    s = '忙碌了一天，和朋友分享今日趣事吧'
  } else if (hour >= 19 && hour < 22) {
    g = '晚上好'
    s = '夜晚的时光，最适合和重要的人聊聊天了~'
  } else {
    g = '夜深了'
    s = '早点休息对身体更好哦'
  }

  greeting.value = g
  subtitle.value = s
}

/* ===== 输入过滤与校验（与 Web 端规则一致）===== */
const SQL_INJECTION_KEYWORDS = [
  'SELECT', 'INSERT', 'UPDATE', 'DELETE', 'DROP', 'UNION', 'OR', 'AND',
  'EXEC', 'EXECUTE', 'TRUNCATE', 'CREATE', 'ALTER', 'SHUTDOWN', 'XP_',
  '--', '/*', '*/', 'WAITFOR', 'DELAY', 'CHAR', 'CONVERT', 'CAST'
]

function sanitizeInput(input, maxLength = 50) {
  if (typeof input !== 'string') return ''
  if (input.length > maxLength) input = input.substring(0, maxLength)
  input = input.trim()
  input = input.replace(/[\\'"<>;]/g, '')
  const upper = input.toUpperCase()
  for (const keyword of SQL_INJECTION_KEYWORDS) {
    if (upper.includes(keyword)) throw new Error('检测到潜在的不安全输入')
  }
  return input
}

function filterInput() {
  username.value = username.value
    .replace(/[\u4e00-\u9fa5]/g, '')
    .replace(/['"\\;<>=\-#*/|&`^{}?+=%\s]/g, '')
}

function filterPassword() {
  password.value = password.value
    .replace(/[\u4e00-\u9fa5]/g, '')
    .replace(/['"\\;<>=\-#*/|&@`^{}?+=%\s]/g, '')
}

function validateInput(input) {
  const forbiddenChars = /['"\\;<>=\-#*/|&`^{}?+=%\s]/g
  const hasChinese = /[\u4e00-\u9fa5]/.test(input)
  const sqlKeywords =
    /\b(select|insert|update|delete|drop|alter|create|exec|union|where|and|or|not|null|having|group by|order by|from|into|values|set|table|database|schema|procedure|function|trigger|view|index|constraint|foreign key|primary key)\b/gi

  if (hasChinese) return { valid: false, message: '用户名或密码不能包含中文' }
  if (forbiddenChars.test(input)) return { valid: false, message: '包含非法字符（如：\' " ; < >等）' }
  if (sqlKeywords.test(input)) return { valid: false, message: '检测到可疑关键词' }
  return { valid: true }
}

function validateUsername(name) {
  try {
    name = sanitizeInput(name, 20)
    const chineseRegex = /[\u4e00-\u9fa5]/
    const allowedChars = /^[a-zA-Z0-9_]+$/
    if (chineseRegex.test(name) || !allowedChars.test(name)) {
      return { valid: false, message: '用户名只能使用字母、数字和下划线' }
    }
    return { valid: true, message: '' }
  } catch (e) {
    return { valid: false, message: '输入包含不安全字符' }
  }
}

function onUsernameInput() {
  try {
    const sanitized = sanitizeInput(username.value, 20)
    username.value = sanitized
    const v = validateUsername(sanitized)
    if (!v.valid && sanitized) showError(v.message)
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

/* ===== 消息提示 ===== */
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

/* ===== 设备 ID ===== */
// 统一走 device-id.js：生成逻辑、存储键名、降级行为集中管理，
// 避免此处与 MainLayout 的取用方式分叉。
function newDeviceId() {
  return generateDeviceId()
}

/* ===== 登录数据持久化 ===== */
async function storeLoginData(uname, remember) {
  try {
    if (remember) {
      localStorage.setItem('rememberedUsername', uname)
    } else {
      localStorage.removeItem('rememberedUsername')
    }
  } catch (error) {
    console.error('存储登录数据失败:', error)
  }
}

/* ===== 执行登录 ===== */
async function performLogin(uname, pwd, deviceId, remember) {
  try {
    await storeLoginData(uname, remember)

    const response = await api.post('/users/login', {
      username: uname,
      password: pwd,
      deviceId,
      remember
    })
    const data = await response.json()

    if (response.ok && data && data.accessToken) {
      setAccessToken(data.accessToken)

      // 关键：必须采用服务端下发的 deviceId。
      // 后端登录时自己生成 UUID 并写入 Redis：user:online:{用户名} = deviceId，
      // 之后 validateDevice 拿这个值做比对。如果这里存的是前端自己生成的 ID，
      // 两边永远对不上，心跳恢复后立刻就会误判为「被顶号」。
      ensureDeviceId({ serverIssued: true, authoritative: data.deviceId })

      // 写入本地登录标记，供启动页判断是否具备进入主界面的条件
      markAppSession()

      showSuccess('登录成功，正在进入...')

      // APP 端登录成功后先经过启动过渡页，由它拉取用户信息后再进主界面
      setTimeout(() => {
        router.push('/app/loading')
      }, 800)
    } else {
      const errorMsg = (data && data.message) || (await response.text()) || '登录失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch (error) {
    showError(error.message || '网络错误，请稍后重试')
    isLoading.value = false
    console.error('登录错误:', error)
  }
}

/* ===== 登录表单提交 ===== */
async function handleLogin() {
  clearMessage()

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
  currentDeviceId = newDeviceId()

  try {
    // 优先检查账号封禁状态
    const banCheckResponse = await api.post('/users/check-ban', {
      credential: username.value
    })
    if (banCheckResponse.ok) {
      const banCheckData = await banCheckResponse.json()
      if (banCheckData && banCheckData.isBanned) {
        showError('该账号已封禁，禁止登录')
        isLoading.value = false
        return
      }
    }

    // 验证凭证
    const verifyResponse = await api.post('/users/verifyCredentials', {
      username: username.value,
      password: password.value
    })
    if (!verifyResponse.ok) {
      const errorMsg = await verifyResponse.text()
      throw new Error(errorMsg || '用户名或密码错误')
    }

    // 检查是否已在其他设备登录
    const checkResponse = await api.post('/users/checkLogin', {
      username: username.value
    })
    if (checkResponse.ok) {
      const checkData = await checkResponse.json()
      if (checkData && checkData.isOnline) {
        showForceLoginModal.value = true
        isLoading.value = false
        return
      }
    }

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value)
  } catch (error) {
    showError(error.message || '网络错误')
    isLoading.value = false
    console.error('登录错误:', error)
  }
}

/* ===== 强制登录确认 ===== */
async function confirmForceLogin() {
  showForceLoginModal.value = false
  isLoading.value = true

  try {
    const forceResponse = await api.post('/users/forceLogin', {
      username: username.value,
      deviceId: currentDeviceId
    })
    if (!forceResponse.ok) throw new Error('强制登录失败')

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value)
  } catch (error) {
    showError(error.message || '强制登录失败')
    isLoading.value = false
    console.error('强制登录错误:', error)
  }
}

/* ===== 注册 ===== */
async function handleRegister() {
  try {
    if (!agreeTerms.value) {
      showError('请先阅读并同意《用户协议》和《隐私政策》')
      return
    }

    const sanitizedUsername = sanitizeInput(username.value, 20)
    const sanitizedPassword = sanitizeInput(password.value, 50)

    const usernameValidation = validateUsername(sanitizedUsername)
    if (!usernameValidation.valid) {
      showError(usernameValidation.message)
      return
    }

    const ok =
      sanitizedPassword.length >= 8 &&
      /[A-Z]/.test(sanitizedPassword) &&
      /[a-z]/.test(sanitizedPassword) &&
      /\d/.test(sanitizedPassword) &&
      password.value === confirmPassword.value

    if (!ok) {
      showError('请满足所有密码要求')
      return
    }

    isLoading.value = true

    const response = await api.post('/users/register', {
      username: sanitizedUsername,
      password: sanitizedPassword
    })
    const data = await response.json()

    if (response.ok && data) {
      showSuccess('注册成功！正在切换到登录...')
      username.value = sanitizedUsername
      password.value = ''
      confirmPassword.value = ''
      setTimeout(() => {
        isLoading.value = false
        switchMode('login')
        showSuccess('注册成功，请登录')
      }, 1000)
    } else {
      const errorMsg = (data && data.message) || (await response.text()) || '注册失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch (error) {
    showError('注册失败: 发生错误')
    isLoading.value = false
    console.error('注册错误:', error)
  }
}

/* ===== 协议弹窗 ===== */
function openTerms(type) {
  termsType.value = type
  showTerms.value = true
}

/* ===== 记住用户名与协议勾选状态 ===== */
function loadRememberedUsername() {
  try {
    const remembered = localStorage.getItem('rememberedUsername')
    if (remembered) {
      username.value = remembered
      rememberMe.value = true
    }
    if (localStorage.getItem('agreedToTerms') === '1') {
      agreeTerms.value = true
    }
  } catch (e) {
    console.error('读取本地记录失败:', e)
  }
}

onMounted(() => {
  getGreeting()
  loadRememberedUsername()
})

onUnmounted(() => {
  clearMessage()
})

/* ===== 记住用户名 / 协议状态持久化 ===== */
watch(rememberMe, (val) => {
  try {
    if (val && username.value) {
      localStorage.setItem('rememberedUsername', username.value)
    } else if (!val) {
      localStorage.removeItem('rememberedUsername')
    }
  } catch (e) {
    console.error('保存记住用户名失败:', e)
  }
})

watch(agreeTerms, (val) => {
  try {
    if (val) localStorage.setItem('agreedToTerms', '1')
    else localStorage.removeItem('agreedToTerms')
  } catch (e) {
    console.error('保存协议同意状态失败:', e)
  }
})
</script>

<style scoped>
/* ============================================================
 * APP 端登录页样式
 * 移动优先：竖向布局、大触控区、安全区适配
 * 配色延续 Web 端登录页（蓝色主色 #1890ff / 深蓝渐变）
 * ============================================================ */

.app-login-page {
  min-height: 100vh;
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  background: linear-gradient(160deg, #eaf2fd 0%, #f7fafd 42%, #ffffff 100%);
  padding: calc(env(safe-area-inset-top, 0px) + 32px) 20px
    calc(env(safe-area-inset-bottom, 0px) + 20px);
  box-sizing: border-box;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
}

/* ===== 品牌区 ===== */
.brand-area {
  text-align: center;
  padding: 12px 0 26px;
  flex-shrink: 0;
}

/* Logo 容器：原图是白底方图，故容器也用白色，
   配合圆角裁切 + 柔和阴影，避免出现"白方块"的割裂感 */
.brand-logo {
  width: 72px;
  height: 72px;
  margin: 0 auto 16px;
  border-radius: 20px;
  background: #fff;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 8px 24px rgba(24, 144, 255, 0.22);
}

.logo-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.brand-title {
  font-size: 1.5rem;
  font-weight: 700;
  color: #1e293b;
  margin: 0 0 6px;
}

.brand-subtitle {
  font-size: 0.88rem;
  color: #94a3b8;
  margin: 0;
}

/* ===== 表单卡片 ===== */
.form-card {
  width: 100%;
  max-width: 420px;
  margin: 0 auto;
  background: #fff;
  border-radius: 20px;
  padding: 20px 20px 24px;
  box-shadow: 0 6px 28px rgba(30, 41, 59, 0.08);
  box-sizing: border-box;
  flex-shrink: 0;
}

/* ===== 模式切换 ===== */
.mode-tabs {
  position: relative;
  display: flex;
  background: #f1f5f9;
  border-radius: 12px;
  padding: 4px;
  margin-bottom: 22px;
}

.mode-tab {
  position: relative;
  flex: 1;
  z-index: 1;
  border: none;
  background: transparent;
  padding: 11px 0;
  font-size: 0.95rem;
  font-weight: 500;
  color: #64748b;
  cursor: pointer;
  border-radius: 9px;
  transition: color 0.25s;
  font-family: inherit;
}

.mode-tab.active {
  color: #1890ff;
}

.tab-indicator {
  position: absolute;
  top: 4px;
  left: 4px;
  width: calc(50% - 4px);
  height: calc(100% - 8px);
  background: #fff;
  border-radius: 9px;
  box-shadow: 0 2px 8px rgba(30, 41, 59, 0.1);
  transition: transform 0.28s cubic-bezier(0.4, 0, 0.2, 1);
}

.tab-indicator.register {
  transform: translateX(100%);
}

/* ===== 表单字段 ===== */
.field {
  position: relative;
  margin-bottom: 14px;
}

.field-input {
  width: 100%;
  height: 52px;
  padding: 0 16px;
  font-size: 1rem; /* 16px 以上可避免 iOS 输入时自动缩放 */
  color: #1e293b;
  background: #f8fafc;
  border: 1.5px solid #e2e8f0;
  border-radius: 12px;
  outline: none;
  box-sizing: border-box;
  transition: border-color 0.2s, background 0.2s;
  font-family: inherit;
}

.field-input::placeholder {
  color: #a3aebd;
}

.field-input:focus {
  border-color: #1890ff;
  background: #fff;
}

.eye-btn {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  border: none;
  background: transparent;
  color: #94a3b8;
  font-size: 0.82rem;
  padding: 10px 12px;
  cursor: pointer;
  font-family: inherit;
}

/* ===== 密码强度规则 ===== */
.pwd-rules {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin: 2px 0 16px;
}

.rule {
  font-size: 0.72rem;
  color: #94a3b8;
  background: #f1f5f9;
  padding: 4px 9px;
  border-radius: 6px;
  transition: all 0.2s;
}

.rule.ok {
  color: #16a34a;
  background: #dcfce7;
}

/* ===== 协议与记住用户名 ===== */
.agree-row,
.remember-row {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  margin-bottom: 14px;
  cursor: pointer;
  user-select: none;
}

.remember-row {
  align-items: center;
  margin-bottom: 20px;
}

.agree-row input,
.remember-row input {
  width: 17px;
  height: 17px;
  margin: 1px 0 0;
  flex-shrink: 0;
  accent-color: #1890ff;
  cursor: pointer;
}

.agree-text,
.remember-row span {
  font-size: 0.82rem;
  color: #64748b;
  line-height: 1.5;
}

.agree-text a {
  color: #1890ff;
  text-decoration: none;
}

/* ===== 提交按钮 ===== */
.submit-btn {
  width: 100%;
  height: 52px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #1890ff 0%, #40a9ff 100%);
  color: #fff;
  font-size: 1.02rem;
  font-weight: 600;
  letter-spacing: 2px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  box-shadow: 0 4px 14px rgba(24, 144, 255, 0.3);
  transition: opacity 0.2s, transform 0.12s;
  font-family: inherit;
  -webkit-tap-highlight-color: transparent;
}

.submit-btn:active:not(:disabled) {
  transform: scale(0.985);
}

.submit-btn:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

.spinner {
  width: 16px;
  height: 16px;
  border: 2px solid rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ===== 切换提示 ===== */
.switch-hint {
  text-align: center;
  font-size: 0.84rem;
  color: #94a3b8;
  margin: 18px 0 0;
}

.switch-hint a {
  color: #1890ff;
  text-decoration: none;
  font-weight: 500;
}

/* ===== 消息提示 ===== */
.result-msg {
  margin-top: 16px;
  padding: 11px 14px;
  border-radius: 10px;
  font-size: 0.84rem;
  line-height: 1.5;
}

.result-msg.error {
  background: #fef2f2;
  color: #dc2626;
  border: 1px solid #fecaca;
}

.result-msg.success {
  background: #f0fdf4;
  color: #16a34a;
  border: 1px solid #bbf7d0;
}

.msg-enter-active,
.msg-leave-active {
  transition: opacity 0.25s, transform 0.25s;
}

.msg-enter-from,
.msg-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

/* ===== 底部版权 ===== */
.footer-note {
  text-align: center;
  font-size: 0.75rem;
  color: #b0bac7;
  margin: auto 0 4px;
  padding-top: 28px;
}

/* ===== 弹窗 ===== */
.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  z-index: 100;
}

.modal-box {
  width: 100%;
  max-width: 340px;
  background: #fff;
  border-radius: 16px;
  padding: 22px 20px 18px;
  box-sizing: border-box;
}

.modal-title {
  font-size: 1.05rem;
  font-weight: 600;
  color: #1e293b;
  margin: 0 0 10px;
}

.modal-desc {
  font-size: 0.86rem;
  color: #64748b;
  line-height: 1.6;
  margin: 0 0 20px;
}

.modal-actions {
  display: flex;
  gap: 10px;
}

.modal-btn {
  flex: 1;
  height: 46px;
  border-radius: 11px;
  font-size: 0.92rem;
  font-weight: 500;
  cursor: pointer;
  border: none;
  font-family: inherit;
}

.modal-btn.ghost {
  background: #f1f5f9;
  color: #475569;
}

.modal-btn.primary {
  background: #1890ff;
  color: #fff;
}

/* ===== 大屏微调（平板 / 折叠屏展开）===== */
@media (min-width: 600px) {
  .app-login-page {
    justify-content: center;
  }

  .form-card {
    padding: 26px 28px 30px;
  }
}
</style>
