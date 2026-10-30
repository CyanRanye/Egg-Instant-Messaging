<template>
  <div class="auth-page">
    <div class="auth-card">
      <!-- 左侧半区：注册表单 -->
      <div class="form-side register-side">
        <div class="form-panel register-panel" :class="{ active: mode === 'register' }">
          <h1 class="form-title">创建账号</h1>
          <p class="form-subtitle">注册即可开始您的即时通讯之旅</p>
          <form @submit.prevent="handleRegister">
            <div class="form-group">
              <label class="form-label" for="regUsername">用户名</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-user"></i>
                <input
                  ref="regUsernameRef"
                  class="form-input"
                  type="text"
                  id="regUsername"
                  v-model="username"
                  placeholder="请输入用户名"
                  autocomplete="username"
                  required
                  @input="onUsernameInput"
                >
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="regPassword">密码</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-lock"></i>
                <input
                  class="form-input"
                  :type="regShowPassword ? 'text' : 'password'"
                  id="regPassword"
                  v-model="password"
                  placeholder="请输入密码"
                  autocomplete="new-password"
                  required
                  @input="onPasswordInput"
                >
                <i class="fas fa-eye toggle-password" @click="regShowPassword = !regShowPassword"></i>
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="regConfirmPassword">确认密码</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-lock"></i>
                <input
                  class="form-input"
                  :type="regShowPassword ? 'text' : 'password'"
                  id="regConfirmPassword"
                  v-model="confirmPassword"
                  placeholder="请再次输入密码"
                  autocomplete="new-password"
                  required
                  @input="onConfirmPasswordInput"
                >
              </div>
            </div>
            <div class="password-requirements">
              <div class="requirement" :class="{ met: lengthValid }">
                <i :class="lengthValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>
                <span>至少8个字符</span>
              </div>
              <div class="requirement" :class="{ met: uppercaseValid }">
                <i :class="uppercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>
                <span>包含大写字母</span>
              </div>
              <div class="requirement" :class="{ met: lowercaseValid }">
                <i :class="lowercaseValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>
                <span>包含小写字母</span>
              </div>
              <div class="requirement" :class="{ met: numberValid }">
                <i :class="numberValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>
                <span>包含至少1位数字</span>
              </div>
              <div class="requirement" :class="{ met: matchValid }">
                <i :class="matchValid ? 'fas fa-check-circle' : 'fas fa-circle'"></i>
                <span>两次密码一致</span>
              </div>
            </div>
            <button type="submit" class="auth-btn" :disabled="!allRequirementsMet || isLoading">
              {{ isLoading ? '注册中...' : '立即注册' }}
            </button>
            <div id="result" :class="resultClass">{{ resultMessage }}</div>
          </form>
          <div class="switch-link">
            已有账号？<a href="javascript:;" class="switch-btn" @click="switchTo('login')">直接登录</a>
          </div>
        </div>

        <!-- 邮箱登录表单（与注册表单在同一左侧半区动态切换） -->
        <div class="form-panel email-panel" :class="{ active: mode === 'email' }">
          <h1 class="form-title">邮箱登录</h1>
          <p class="form-subtitle">使用邮箱验证码登录，无需记忆密码</p>
          <form @submit.prevent="handleEmailLogin">
            <div class="form-group">
              <label class="form-label" for="emailUsername">用户名</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-user"></i>
                <input
                  ref="emailUsernameRef"
                  class="form-input"
                  type="text"
                  id="emailUsername"
                  v-model="username"
                  placeholder="请输入用户名"
                  autocomplete="username"
                  required
                  @input="filterInput"
                >
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="emailVerifyCode">验证码</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-shield-alt"></i>
                <input
                  class="form-input code-input"
                  type="text"
                  id="emailVerifyCode"
                  v-model="verifyCode"
                  placeholder="请输入6位验证码"
                  autocomplete="off"
                  maxlength="6"
                  required
                  @input="onCodeInput"
                >
                <button
                  type="button"
                  class="send-code-btn"
                  :disabled="sendCodeDisabled"
                  @click="sendVerifyCode"
                >{{ sendCodeText }}</button>
              </div>
            </div>
            <div class="agreement-row">
              <input type="checkbox" id="emailAgreeTerms" v-model="agreeTerms">
              <label for="emailAgreeTerms" class="agreement-label">
                我已阅读并同意
                <a href="javascript:;" class="agreement-link" @click.prevent="openTerms('user')">《用户协议》</a>
                和
                <a href="javascript:;" class="agreement-link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
              </label>
            </div>
            <button type="submit" class="auth-btn" :disabled="isLoading">
              {{ isLoading ? '登录中...' : '登 录' }}
            </button>
            <div id="result" :class="resultClass">{{ resultMessage }}</div>
          </form>
          <div class="switch-link">
            账号没有邮箱？<a href="javascript:;" class="switch-btn" @click="switchTo('login')">返回密码登录</a>
          </div>
        </div>

        <!-- 管理员登录表单（与注册/邮箱表单在同一左侧半区动态切换） -->
        <div class="form-panel admin-panel" :class="{ active: mode === 'admin' }">
          <h1 class="form-title">控制台验证</h1>
          <p class="form-subtitle">系统高级管理权限</p>
          <div class="admin-warning">
            <i class="fas fa-exclamation-triangle"></i>
            警告：控制台仅供授权内部使用，未经授权访问将追究法律责任
          </div>
          <form @submit.prevent="handleAdminLogin">
            <div class="form-group">
              <label class="form-label" for="adminUsername">管理员账号</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-user-shield"></i>
                <input
                  ref="adminUsernameRef"
                  class="form-input"
                  type="text"
                  id="adminUsername"
                  v-model="username"
                  placeholder="请输入授权用户名"
                  autocomplete="username"
                  required
                  @input="filterInput"
                >
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="adminPassword">密码</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-lock"></i>
                <input
                  class="form-input"
                  type="password"
                  id="adminPassword"
                  v-model="password"
                  placeholder="请输入密码"
                  autocomplete="current-password"
                  required
                  @input="filterPassword"
                >
              </div>
            </div>
            <button type="submit" class="auth-btn" :disabled="isLoading">
              {{ isLoading ? '登录中...' : '登 录' }}
            </button>
            <div id="result" :class="resultClass">{{ resultMessage }}</div>
          </form>
          <div class="switch-link">
            <a href="javascript:;" class="switch-btn" @click="switchTo('login')"><i class="fas fa-arrow-left"></i> 返回普通用户登录</a>
          </div>
        </div>
      </div>

      <!-- 右侧半区：登录表单 -->
      <div class="form-side login-side">
        <div class="form-panel login-panel" :class="{ active: mode === 'login' }">
          <div class="welcome-container">
            <h1 class="form-title">{{ greeting }}</h1>
            <p class="form-subtitle">{{ subtitle }}</p>
          </div>
          <form @submit.prevent="handleLogin">
            <div class="form-group">
              <label class="form-label" for="loginUsername">账号</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-user-tie"></i>
                <input
                  ref="loginUsernameRef"
                  class="form-input"
                  type="text"
                  id="loginUsername"
                  v-model="username"
                  placeholder="请输入用户名或邮箱"
                  autocomplete="username"
                  required
                  @input="filterInput"
                >
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="loginPassword">密码</label>
              <div class="input-wrap">
                <i class="form-icon fas fa-key"></i>
                <input
                  class="form-input"
                  :type="showPassword ? 'text' : 'password'"
                  id="loginPassword"
                  v-model="password"
                  placeholder="请输入密码"
                  autocomplete="current-password"
                  required
                  @input="filterPassword"
                >
                <i class="fas fa-eye toggle-password" @click="showPassword = !showPassword"></i>
              </div>
            </div>
            <div class="login-options">
              <div class="remember-me">
                <input type="checkbox" id="rememberMe" v-model="rememberMe">
                <label for="rememberMe">记住我</label>
              </div>
              <a href="javascript:;" class="forgot-password" @click="goToOfficialSite" v-if="!isElectron">平台官网</a>
            </div>
            <div class="agreement-row">
              <input type="checkbox" id="agreeTerms" v-model="agreeTerms">
              <label for="agreeTerms" class="agreement-label">
                我已阅读并同意
                <a href="javascript:;" class="agreement-link" @click.prevent="openTerms('user')">《用户协议》</a>
                和
                <a href="javascript:;" class="agreement-link" @click.prevent="openTerms('privacy')">《隐私政策》</a>
              </label>
            </div>
            <button type="submit" class="auth-btn" :disabled="isLoading">
              {{ isLoading ? '登录中...' : '登 录' }}
            </button>
            <div id="result" :class="resultClass">{{ resultMessage }}</div>
            <div class="login-divider">其他方式登录</div>
            <div class="social-login">
              <div class="social-btn" title="邮箱登录" @click="switchTo('email')">
                <i class="fas fa-envelope"></i>
              </div>
              <div class="social-btn" title="进入控制台" @click="switchTo('admin')">
                <i class="fas fa-tachometer-alt"></i>
              </div>
            </div>
          </form>
          <div class="switch-link">
            还没有账号？<a href="javascript:;" class="switch-btn" @click="switchTo('register')">立即注册</a>
          </div>
        </div>
      </div>

      <!-- 蓝色介绍面板：登录时在左，注册/邮箱模式时滑到右侧 -->
      <div class="brand-panel" :class="{ right: mode !== 'login' }">
        <div class="floating-bubbles" ref="bubblesRef"></div>
        <div class="brand-content">
          <div class="brand-view" :class="{ hidden: mode !== 'login' }">
            <div class="brand-logo"><i class="fas fa-comment-dots"></i></div>
            <h1 class="brand-title">EIM即时通讯平台</h1>
            <p class="brand-subtitle">连接世界，沟通无界<br>随时随地与他人保持联系</p>
            <div class="brand-features">
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-comment"></i></div>
                <h3>在线聊天</h3>
                <p>消息毫秒级收发</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-broadcast-tower"></i></div>
                <h3>实时直播</h3>
                <p>超低延迟互动</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-file-upload"></i></div>
                <h3>文件共享</h3>
                <p>快速传输下载</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-phone"></i></div>
                <h3>高清语音</h3>
                <p>稳定流畅通话</p>
              </div>
            </div>
          </div>
          <div class="brand-view" :class="{ hidden: mode !== 'register' }">
            <div class="brand-logo"><i class="fas fa-user-plus"></i></div>
            <h1 class="brand-title">加入我们</h1>
            <p class="brand-subtitle">立即注册，体验安全、高效的即时通讯服务</p>
            <div class="brand-features">
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-shield-alt"></i></div>
                <h3>安全保障</h3>
                <p>端到端加密保护隐私</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-rocket"></i></div>
                <h3>极速体验</h3>
                <p>消息毫秒级到达</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-sync-alt"></i></div>
                <h3>多端同步</h3>
                <p>跨设备实时同步</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-brain"></i></div>
                <h3>智能助手</h3>
                <p>AI提升沟通效率</p>
              </div>
            </div>
          </div>
          <div class="brand-view" :class="{ hidden: mode !== 'email' }">
            <div class="brand-logo"><i class="fas fa-envelope-open-text"></i></div>
            <h1 class="brand-title">安全便捷</h1>
            <p class="brand-subtitle">使用邮箱验证码登录<br>无需记忆密码</p>
            <div class="brand-features">
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-shield-alt"></i></div>
                <h3>安全保障</h3>
                <p>验证码一次性有效</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-bolt"></i></div>
                <h3>快速登录</h3>
                <p>验证码秒级登录</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-sync-alt"></i></div>
                <h3>多端同步</h3>
                <p>跨设备实时同步</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-check-circle"></i></div>
                <h3>便捷操作</h3>
                <p>无需记忆密码</p>
              </div>
            </div>
          </div>
          <div class="brand-view" :class="{ hidden: mode !== 'admin' }">
            <div class="brand-logo"><i class="fas fa-user-shield"></i></div>
            <h1 class="brand-title">EIM管理控制台面板</h1>
            <p class="brand-subtitle">超级管理员 - 高级权限访问</p>
            <div class="brand-features">
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-cogs"></i></div>
                <h3>系统配置</h3>
                <p>全面控制系统参数</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-users-cog"></i></div>
                <h3>用户管理</h3>
                <p>管理所有账户权限</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-database"></i></div>
                <h3>数据管理</h3>
                <p>访问核心系统数据</p>
              </div>
              <div class="feature-item">
                <div class="feature-icon"><i class="fas fa-shield-alt"></i></div>
                <h3>审计处理</h3>
                <p>查看和处理事件</p>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 强制登录弹窗 -->
    <div class="modal-overlay" :class="{ active: showForceLoginModal }">
      <div class="modal-content">
        <div class="modal-title">⚠️ 账号已在其他地方登录</div>
        <div class="modal-message">
          该账号当前已在其他设备登录。强制登录将使另一设备的会话下线。
          是否继续？
        </div>
        <div class="modal-buttons">
          <button class="modal-button cancel" @click="cancelForceLogin">取消</button>
          <button class="modal-button confirm" @click="confirmForceLogin">强制登录</button>
        </div>
      </div>
    </div>

    <TermsModal :visible="showTerms" :initial-tab="termsType" @close="showTerms = false" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { setAccessToken } from '@/js/common/token-manager.js'
import TermsModal from '@/components/TermsModal.vue'

const router = useRouter()
const route = useRoute()

// 模式：'login' | 'register' | 'email' | 'admin'（默认登录）
const mode = ref('login')

// 响应式状态
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const verifyCode = ref('')
const rememberMe = ref(false)
const agreeTerms = ref(false)
const showPassword = ref(false)
const regShowPassword = ref(false)
const isLoading = ref(false)
const resultMessage = ref('')
const resultType = ref('')
const showForceLoginModal = ref(false)
const showTerms = ref(false)
const termsType = ref('user')
const bubblesRef = ref(null)

const regUsernameRef = ref(null)
const loginUsernameRef = ref(null)
const emailUsernameRef = ref(null)
const adminUsernameRef = ref(null)

// 邮箱验证码倒计时
const sendCodeDisabled = ref(false)
const sendCodeText = ref('发送验证码')
let countdownTimer = null
let countdownValue = 0

const isElectron = !!(window.electronAPI)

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

// 从 URL query 同步模式（支持 /login?mode=register、/login?mode=email、/login?mode=admin）
watch(
  () => route.query.mode,
  (m) => {
    mode.value = (m === 'register' || m === 'email' || m === 'admin') ? m : 'login'
    clearMessage()
  },
  { immediate: true }
)

// 切换登录/注册/邮箱/管理员模式
function switchTo(target) {
  if (mode.value === target) return
  mode.value = target
  verifyCode.value = ''
  clearMessage()
  router.replace({ query: { ...route.query, mode: target } })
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

// 输入过滤（登录用户名/邮箱）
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

  if (hasChinese) return { valid: false, message: "用户名或密码不能包含中文" }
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

// 生成设备ID
function generateDeviceId() {
  return 'device-' + Math.random().toString(36).substr(2, 9) + '-' + Date.now().toString(36)
}

// 存储登录数据
async function storeLoginData(uname, remember) {
  try {
    if (remember) {
      localStorage.setItem('rememberedUsername', uname)
    } else {
      localStorage.removeItem('rememberedUsername')
    }
    if (window.electronAPI && window.electronAPI.storeLoginData) {
      await window.electronAPI.storeLoginData({ username: uname, rememberMe: remember })
    }
  } catch (error) {
    console.error('存储登录数据失败:', error)
  }
}

// 执行登录
async function performLogin(uname, pwd, deviceId, remember) {
  try {
    await storeLoginData(uname, remember)

    // 执行登录（封禁状态已在 handleLogin 中优先检查过）
    const response = await api.post('/users/login', { username: uname, password: pwd, deviceId, remember })
    const data = await response.json()

    if (response.ok && data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

      showSuccess('登录成功，正在连接服务器...')

      setTimeout(() => {
        router.push('/logging')
      }, 800)
    } else {
      const errorMsg = (data && data.message) || await response.text() || '登录失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch(error) {
    showError(error.message || '网络错误，请稍后重试')
    isLoading.value = false
    console.error('登录错误:', error)
  }
}

// 打开用户协议/隐私政策弹窗
function openTerms(type) {
  termsType.value = type
  showTerms.value = true
}

// 记住协议同意状态（勾选一次，下次登录自动勾选）
watch(agreeTerms, async (val) => {
  if (val) {
    localStorage.setItem('agreedToTerms', '1')
  } else {
    localStorage.removeItem('agreedToTerms')
  }
  if (window.electronAPI && window.electronAPI.storeAgreedTerms) {
    try {
      await window.electronAPI.storeAgreedTerms(val)
    } catch (e) {
      console.error('存储协议同意状态失败:', e)
    }
  }
})

// 处理登录表单提交
async function handleLogin() {
  clearMessage()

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
  currentDeviceId = generateDeviceId()

  try {
    // 最优先：检查账号封禁状态
    const banCheckResponse = await api.post('/users/check-ban', { credential: username.value })
    if (!banCheckResponse.ok) throw new Error('账号状态检查失败')
    const banCheckData = await banCheckResponse.json()
    if (banCheckData && banCheckData.isBanned) {
      showError('该账号已封禁，禁止登录')
      isLoading.value = false
      return
    }

    // 验证凭证
    const verifyResponse = await api.post('/users/verifyCredentials', { username: username.value, password: password.value })
    if (!verifyResponse.ok) {
      const errorMsg = await verifyResponse.text()
      throw new Error(errorMsg || '用户名或密码错误')
    }

    // 检查登录状态
    const checkResponse = await api.post('/users/checkLogin', { username: username.value })

    if (checkResponse.ok) {
      const checkData = await checkResponse.json()
      if (checkData && checkData.isOnline) {
        showForceLoginModal.value = true
        isLoading.value = false
        return
      }
    }

    // 执行登录（封禁状态已在前面检查过，无需重复查）
    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value)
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
  isLoading.value = true

  try {
    // 强制登录
    const forceResponse = await api.post('/users/forceLogin', {
      username: username.value,
      deviceId: currentDeviceId
    })

    if (!forceResponse.ok) throw new Error('强制登录失败')

    await performLogin(username.value, password.value, currentDeviceId, rememberMe.value)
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
    showError('请先输入用户名')
    return
  }

  sendCodeDisabled.value = true
  sendCodeText.value = '校验中...'
  clearMessage()

  try {
    const banCheckResponse = await api.post('/users/check-ban', { credential: uname })
    if (!banCheckResponse.ok) throw new Error('账号状态检查失败')
    const banCheckData = await banCheckResponse.json()
    if (banCheckData && banCheckData.isBanned) {
      showError('该账号已封禁，禁止登录')
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
      return
    }

    sendCodeText.value = '发送中...'
    const response = await api.post('/auth/email/send-code', { username: uname })
    const data = await response.json()
    if (response.ok && data) {
      showSuccess(data.message || '验证码已发送到您的邮箱')
      startCountdown(60)
    } else {
      showError((data && data.message) || '发送失败')
      sendCodeDisabled.value = false
      sendCodeText.value = '重新发送'
    }
  } catch (error) {
    showError('网络错误，请稍后重试')
    sendCodeDisabled.value = false
    sendCodeText.value = '重新发送'
  }
}

// 邮箱验证码登录
async function handleEmailLogin() {
  // 必须同意用户协议与隐私政策
  if (!agreeTerms.value) {
    showError('请先阅读并同意《用户协议》和《隐私政策》')
    return
  }

  const uname = username.value.trim()
  const code = verifyCode.value.trim()

  if (!uname) {
    showError('请输入用户名')
    return
  }
  if (!code || code.length < 6) {
    showError('请输入完整的6位验证码')
    return
  }

  isLoading.value = true

  try {
    const response = await api.post('/auth/email/login', { username: uname, code })
    const data = await response.json()

    if (response.ok && data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

      showSuccess('登录成功，正在连接服务器...')

      setTimeout(() => {
        router.push('/logging')
      }, 800)
    } else {
      const errorMsg = (data && data.message) || await response.text() || '登录失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch (error) {
    showError('网络错误，请稍后重试')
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
    const response = await api.post('/pw/users/adminLogin', { username: username.value, password: password.value })
    const data = await response.json()

    if (response.ok && data && data.accessToken) {
      setAccessToken(data.accessToken)

      showSuccess('控制台登录成功，正在跳转...')

      setTimeout(() => {
        router.push('/admin')
      }, 1000)
    } else {
      const errorMsg = (data && data.message) || await response.text() || '控制台登录失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch (error) {
    showError('网络错误，请稍后重试')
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
      return { valid: false, message: '用户名不能包含中文，只能使用字母、数字和下划线' }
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

    const response = await api.post('/users/register', {
      username: sanitizedUsername,
      password: sanitizedPassword
    })
    const data = await response.json()

    if (response.ok && data) {
      showSuccess('注册成功！正在切换到登录...')
      // 预填用户名，丝滑切回登录模式
      username.value = sanitizedUsername
      password.value = ''
      confirmPassword.value = ''
      setTimeout(() => {
        isLoading.value = false
        switchTo('login')
        showSuccess('注册成功，请登录')
      }, 1000)
    } else {
      const errorMsg = (data && data.message) || await response.text() || '注册失败'
      showError(errorMsg)
      isLoading.value = false
    }
  } catch (error) {
    showError('注册失败: 发生错误')
    isLoading.value = false
    console.error('注册错误:', error)
  }
}

// ===== 气泡动画 =====
function createBubbles() {
  const container = bubblesRef.value
  if (!container) return

  const count = 12
  for (let i = 0; i < count; i++) {
    const bubble = document.createElement('div')
    bubble.className = 'bubble'

    const size = Math.random() * 50 + 15
    bubble.style.width = `${size}px`
    bubble.style.height = `${size}px`
    bubble.style.left = `${Math.random() * 100}%`

    container.appendChild(bubble)

    animateBubble(bubble)
  }
}

function animateBubble(bubble) {
  const duration = Math.random() * 20 + 10
  const delay = Math.random() * 5

  bubble.style.transition = `transform ${duration}s linear, opacity ${duration}s linear`
  bubble.style.transform = 'translateY(-1000px) rotate(' + (Math.random() * 720) + 'deg)'
  bubble.style.opacity = '0'

  setTimeout(() => {
    bubble.style.transform = 'translateY(0) rotate(0deg)'
    bubble.style.opacity = '1'
    bubble.style.left = `${Math.random() * 100}%`

    setTimeout(() => animateBubble(bubble), 500)
  }, duration * 1000 + delay * 1000)
}

// 页面加载时初始化
onMounted(() => {
  getGreeting()
  createBubbles()

  document.body.style.overflow = 'hidden'
  document.body.style.background = 'linear-gradient(135deg, #f0f4fa 0%, #e3ecf7 100%)'

  // 恢复记住的用户名
  async function loadRememberedUsername() {
    let rememberedUsername = localStorage.getItem('rememberedUsername')
    if (!rememberedUsername && window.electronAPI && window.electronAPI.getLoginData) {
      try {
        const data = await window.electronAPI.getLoginData()
        if (data && data.rememberedUsername) {
          rememberedUsername = data.rememberedUsername
        }
      } catch (e) {
        console.error('从Electron存储加载登录数据失败:', e)
      }
    }
    if (rememberedUsername) {
      username.value = rememberedUsername
      rememberMe.value = true
    }
  }
  loadRememberedUsername()

  // 恢复协议同意状态
  async function loadAgreedTerms() {
    let agreed = localStorage.getItem('agreedToTerms')
    if (!agreed && window.electronAPI && window.electronAPI.getAgreedTerms) {
      try {
        agreed = await window.electronAPI.getAgreedTerms()
      } catch (e) {
        console.error('从Electron存储加载协议同意状态失败:', e)
      }
    }
    if (agreed === '1') {
      agreeTerms.value = true
    }
  }
  loadAgreedTerms()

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
  document.body.style.overflow = ''
  document.body.style.background = ''

  // 清理邮箱验证码倒计时
  if (countdownTimer) {
    clearInterval(countdownTimer)
    countdownTimer = null
  }
})
</script>

<style>
.auth-page {
  height: 100%;
  display: flex;
  align-items: stretch;
  justify-content: center;
  background: linear-gradient(135deg, #f0f4fa 0%, #e3ecf7 100%);
  box-sizing: border-box;
  animation: fadeIn 0.6s ease-out forwards;
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.auth-card {
  position: relative;
  width: 100%;
  height: 100%;
  background: #fff;
  overflow: hidden;
  display: flex;
  z-index: 1;
}

/* ===== 表单半区 ===== */
.form-side {
  flex: 1;
  display: grid;
  place-items: center;
  padding: 40px 56px;
  overflow-y: auto;
  background: #fff;
}

.form-panel {
  grid-area: 1 / 1;
  width: 100%;
  max-width: 400px;
  opacity: 0;
  transform: translateY(24px);
  transition: opacity 0.45s ease, transform 0.45s ease;
  pointer-events: none;
}

.form-panel.active {
  opacity: 1;
  transform: translateY(0);
  pointer-events: auto;
  transition-delay: 0.12s;
}

.form-title {
  font-size: 1.9rem;
  color: #1e293b;
  font-weight: 700;
  margin-bottom: 0.4rem;
  text-align: center;
}

.form-subtitle {
  color: #94a3b8;
  font-size: 0.95rem;
  margin-bottom: 1.6rem;
  text-align: center;
}

/* ===== 表单控件 ===== */
.form-group {
  margin-bottom: 1.15rem;
}

.form-label {
  display: block;
  margin-bottom: 0.4rem;
  color: #475569;
  font-weight: 500;
  font-size: 0.88rem;
}

.input-wrap {
  position: relative;
}

.form-icon {
  position: absolute;
  left: 1rem;
  top: 50%;
  transform: translateY(-50%);
  color: #94a3b8;
  font-size: 0.9rem;
  pointer-events: none;
}

.form-input {
  width: 100%;
  padding: 0.85rem 2.8rem 0.85rem 2.8rem;
  border: 1.5px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
  font-size: 0.95rem;
  color: #1e293b;
  transition: all 0.25s ease;
  outline: none;
}

.form-input:focus {
  border-color: #3b82f6;
  background: #fff;
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12);
}

.toggle-password {
  position: absolute;
  right: 15px;
  top: 50%;
  transform: translateY(-50%);
  cursor: pointer;
  color: #94a3b8;
  transition: color 0.25s ease;
  z-index: 3;
}

.toggle-password:hover {
  color: #3b82f6;
}

/* 邮箱验证码发送按钮 */
.code-input {
  padding-right: 7.5rem !important;
}

.send-code-btn {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  padding: 0.45rem 0.9rem;
  border: none;
  border-radius: 8px;
  background: linear-gradient(135deg, #3b82f6 0%, #2563eb 100%);
  color: #fff;
  font-size: 0.82rem;
  cursor: pointer;
  transition: all 0.25s ease;
  white-space: nowrap;
  z-index: 3;
}

.send-code-btn:hover:not(:disabled) {
  box-shadow: 0 4px 12px rgba(59, 130, 246, 0.35);
  transform: translateY(-50%) translateY(-1px);
}

.send-code-btn:disabled {
  background: #93c5fd;
  cursor: not-allowed;
}

/* ===== 登录选项 ===== */
.login-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 0.8rem 0;
  font-size: 0.88rem;
}

.remember-me {
  display: flex;
  align-items: center;
  color: #64748b;
  cursor: pointer;
}

.remember-me input {
  margin-right: 0.45rem;
  accent-color: #3b82f6;
  cursor: pointer;
}

.remember-me label {
  cursor: pointer;
}

.forgot-password {
  color: #3b82f6;
  text-decoration: none;
  font-size: 0.88rem;
  transition: color 0.25s ease;
}

.forgot-password:hover {
  color: #1d4ed8;
}

.agreement-row {
  display: flex;
  align-items: flex-start;
  gap: 0.5rem;
  margin: 0.8rem 0 1rem;
}

.agreement-row input[type="checkbox"] {
  margin-top: 3px;
  flex-shrink: 0;
  accent-color: #3b82f6;
  cursor: pointer;
}

.agreement-label {
  font-size: 0.83rem;
  color: #64748b;
  line-height: 1.6;
  cursor: pointer;
}

.agreement-link {
  color: #3b82f6;
  text-decoration: none;
  cursor: pointer;
  transition: color 0.25s ease;
}

.agreement-link:hover {
  color: #1d4ed8;
  text-decoration: underline;
}

/* ===== 主按钮 ===== */
.auth-btn {
  width: 100%;
  padding: 0.9rem;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, #3b82f6 0%, #2563eb 100%);
  color: #fff;
  font-size: 1rem;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 6px 18px rgba(59, 130, 246, 0.3);
  transition: all 0.3s ease;
  letter-spacing: 2px;
}

.auth-btn:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 8px 24px rgba(59, 130, 246, 0.4);
}

.auth-btn:active:not(:disabled) {
  transform: translateY(0);
}

.auth-btn:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

/* ===== 结果消息 ===== */
#result {
  padding: 0.75rem;
  border-radius: 8px;
  margin-top: 0.9rem;
  text-align: center;
  font-size: 0.88rem;
  opacity: 0;
  transform: translateY(8px);
  transition: all 0.4s;
}

#result.show {
  opacity: 1;
  transform: translateY(0);
}

#result.success {
  background: rgba(34, 197, 94, 0.1);
  color: #16a34a;
}

#result.error {
  background: rgba(244, 67, 54, 0.1);
  color: #f44336;
}

/* ===== 其他登录方式 ===== */
.login-divider {
  display: flex;
  align-items: center;
  margin: 1.2rem 0;
  color: #94a3b8;
  font-size: 0.82rem;
}

.login-divider::before,
.login-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, transparent, #e2e8f0, transparent);
}

.login-divider::before { margin-right: 1rem; }
.login-divider::after { margin-left: 1rem; }

.social-login {
  display: flex;
  justify-content: center;
  gap: 1rem;
}

.social-btn {
  width: 2.8rem;
  height: 2.8rem;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f8fafc;
  border: 1.5px solid #e2e8f0;
  transition: all 0.3s ease;
  color: #64748b;
  cursor: pointer;
}

.social-btn:hover {
  transform: translateY(-3px);
  border-color: #3b82f6;
  color: #3b82f6;
  box-shadow: 0 6px 16px rgba(59, 130, 246, 0.18);
}

.social-btn i {
  font-size: 1.05rem;
}

/* ===== 切换模式链接 ===== */
.switch-link {
  text-align: center;
  margin-top: 1.2rem;
  color: #64748b;
  font-size: 0.9rem;
}

.switch-btn {
  color: #3b82f6;
  text-decoration: none;
  font-weight: 600;
  margin-left: 0.2rem;
  transition: color 0.25s ease;
}

.switch-btn:hover {
  color: #1d4ed8;
  text-decoration: underline;
}

/* 管理员登录警告 */
.admin-warning {
  background: #fef2f2;
  border-left: 4px solid #ef4444;
  padding: 0.8rem 0.9rem;
  margin-bottom: 1.2rem;
  border-radius: 8px;
  color: #991b1b;
  font-size: 0.82rem;
  line-height: 1.5;
}

.admin-warning i {
  margin-right: 0.5rem;
  color: #ef4444;
}

/* ===== 注册密码要求 ===== */
.password-requirements {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.35rem 1rem;
  margin-bottom: 1.1rem;
  padding: 0.8rem 1rem;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  font-size: 0.8rem;
}

.requirement {
  display: flex;
  align-items: center;
  color: #94a3b8;
  transition: color 0.3s;
  white-space: nowrap;
}

.requirement i {
  margin-right: 0.45rem;
  font-size: 0.78rem;
}

.requirement.met {
  color: #16a34a;
}

.requirement i.fa-check-circle { color: #16a34a; }
.requirement i.fa-circle { color: #cbd5e1; }

/* ===== 蓝色介绍面板 ===== */
.brand-panel {
  position: absolute;
  top: 0;
  left: 0;
  width: 50%;
  height: 100%;
  background: linear-gradient(135deg, #3b82f6 0%, #1d4ed8 100%);
  transition: transform 0.7s cubic-bezier(0.22, 1, 0.36, 1);
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  box-shadow: 0 0 40px rgba(29, 78, 216, 0.25);
}

.brand-panel.right {
  transform: translateX(100%);
}

.brand-panel::before {
  content: '';
  position: absolute;
  top: -20%;
  right: -20%;
  width: 70%;
  height: 70%;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.06);
}

.brand-panel::after {
  content: '';
  position: absolute;
  bottom: -25%;
  left: -15%;
  width: 65%;
  height: 65%;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.05);
}

.brand-content {
  position: relative;
  z-index: 2;
  width: 100%;
  height: 100%;
}

.brand-view {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  color: #fff;
  padding: 32px 40px;
  opacity: 1;
  transition: opacity 0.4s ease;
}

.brand-view.hidden {
  opacity: 0;
  pointer-events: none;
}

.brand-logo {
  width: 64px;
  height: 64px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.15);
  border: 1px solid rgba(255, 255, 255, 0.25);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 1.4rem;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
}

.brand-logo i {
  font-size: 1.6rem;
}

.brand-title {
  font-size: 1.8rem;
  font-weight: 700;
  margin-bottom: 0.8rem;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.15);
}

.brand-subtitle {
  font-size: 0.98rem;
  line-height: 1.7;
  opacity: 0.9;
  margin-bottom: 1.8rem;
}

.brand-features {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 0.8rem;
  width: 100%;
  max-width: 340px;
}

.feature-item {
  background: rgba(255, 255, 255, 0.1);
  backdrop-filter: blur(5px);
  border: 1px solid rgba(255, 255, 255, 0.15);
  padding: 0.9rem 0.7rem;
  border-radius: 12px;
  transition: all 0.3s ease;
}

.feature-item:hover {
  transform: translateY(-4px);
  background: rgba(255, 255, 255, 0.18);
}

.feature-icon {
  font-size: 1.15rem;
  margin-bottom: 0.45rem;
}

.feature-item h3 {
  font-size: 0.9rem;
  font-weight: 600;
  margin-bottom: 0.2rem;
}

.feature-item p {
  font-size: 0.75rem;
  opacity: 0.75;
}

/* ===== 气泡 ===== */
.floating-bubbles {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  overflow: hidden;
  z-index: 1;
}

.bubble {
  position: absolute;
  bottom: -100px;
  background: rgba(255, 255, 255, 0.12);
  border-radius: 50%;
}

/* ===== 强制登录弹窗 ===== */
.modal-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(15, 23, 42, 0.5);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  opacity: 0;
  visibility: hidden;
  transition: all 0.3s;
}

.modal-overlay.active {
  opacity: 1;
  visibility: visible;
}

.modal-content {
  background: #fff;
  padding: 2rem;
  border-radius: 14px;
  width: 90%;
  max-width: 400px;
  box-shadow: 0 12px 40px rgba(15, 23, 42, 0.25);
  transform: translateY(-20px);
  transition: all 0.3s;
}

.modal-overlay.active .modal-content {
  transform: translateY(0);
}

.modal-title {
  font-size: 1.15rem;
  font-weight: 700;
  margin-bottom: 1rem;
  color: #1e293b;
}

.modal-message {
  margin-bottom: 1.5rem;
  color: #475569;
  line-height: 1.7;
}

.modal-buttons {
  display: flex;
  justify-content: flex-end;
  gap: 0.8rem;
}

.modal-button {
  padding: 0.55rem 1.2rem;
  border-radius: 8px;
  cursor: pointer;
  font-size: 0.9rem;
  transition: all 0.2s;
  border: none;
}

.modal-button.cancel {
  background: #f1f5f9;
  color: #475569;
}

.modal-button.cancel:hover {
  background: #e2e8f0;
}

.modal-button.confirm {
  background: #3b82f6;
  color: #fff;
}

.modal-button.confirm:hover {
  background: #2563eb;
}

@media (max-width: 768px) {
  .auth-card {
    flex-direction: column;
    overflow-y: auto;
  }

  /* 窄屏：登录表单在上、注册表单在下，品牌面板底部横条 */
  .form-side.login-side {
    order: 1;
    min-height: 55%;
    padding: 32px 28px;
  }

  .form-side.register-side {
    order: 2;
    min-height: 55%;
    padding: 32px 28px;
  }

  .brand-panel {
    order: 3;
    width: 100%;
    height: 45%;
    top: auto;
    bottom: 0;
  }

  .brand-panel.right {
    transform: translateY(-100%);
  }

  .password-requirements {
    grid-template-columns: 1fr;
  }
}
</style>