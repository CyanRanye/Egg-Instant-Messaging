<template>
  <div class="auth-page">
    <!-- 背景装饰：网格 + 模糊蓝白光晕（与官网首页同一套） -->
    <div class="fx-grid" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--one" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--two" aria-hidden="true"></div>

    <div class="auth-shell">
      <!-- 左侧品牌区：简约白 + 蓝点缀 -->
      <aside class="brand-side">
        <div class="brand-deco" aria-hidden="true"></div>

        <div class="brand-top">
          <div class="brand-mark"><img class="brand-logo" :src="brandLogo" alt="EIM"></div>
          <div class="brand-name">EIM<span>即时通讯平台</span></div>
        </div>

        <div class="brand-body">
          <Transition name="brand-swap">
            <div class="brand-body-inner" :key="mode">
              <h2 class="brand-headline">{{ brandContent.title }}</h2>
              <p class="brand-desc">{{ brandContent.desc }}</p>
              <ul class="brand-list">
                <li v-for="f in brandContent.features" :key="f.title">
                  <span class="brand-fi"><i :class="f.icon"></i></span>
                  <div class="brand-fi-text">
                    <h4>{{ f.title }}</h4>
                    <p>{{ f.desc }}</p>
                  </div>
                </li>
              </ul>
            </div>
          </Transition>
        </div>

        <div class="brand-foot">端到端加密 · 多端实时同步</div>
      </aside>

      <!-- 右侧表单区 -->
      <section class="form-side">
        <div class="form-inner" :class="swapDirClass">
        <div class="brand-mini">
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

        <!-- 登录 / 邮箱验证码 切换（常驻，滑块自滑动） -->
        <div class="seg" v-if="mode === 'login' || mode === 'email'">
          <span class="seg-thumb" :class="{ right: mode === 'email' }"></span>
          <button type="button" class="seg-item" :class="{ on: mode === 'login' }" @click="switchTo('login')">密码登录</button>
          <button type="button" class="seg-item" :class="{ on: mode === 'email' }" @click="switchTo('email')">邮箱验证码</button>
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

            <div class="alt-divider"><span>其他方式登录</span></div>
            <div class="alt-actions">
              <button type="button" class="alt-btn" title="进入控制台" @click="switchTo('admin')">
                <i class="fas fa-tachometer-alt"></i><em>控制台</em>
              </button>
            </div>

            <div class="switch-row">
              <p class="switch-line">
                还没有账号？
                <a href="javascript:;" @click="switchTo('register')">立即注册</a>
              </p>
              <p class="switch-line" v-if="!isElectron">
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

            <p class="switch-line">
              <a href="javascript:;" @click="switchTo('login')"><i class="fas fa-arrow-left"></i> 返回普通用户登录</a>
            </p>
          </template>
        </div>
          </Transition>
        </div>
        </div>
      </section>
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
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { setAccessToken } from '@/js/common/token-manager.js'
import TermsModal from '@/components/TermsModal.vue'
import SlideCaptcha from '@/components/SlideCaptcha.vue'
import { getCaptchaPass, setCaptchaPass, clearCaptchaPass, describeCaptchaRemain } from '@/js/common/captcha-store.js'
import { ensureDeviceId } from '@/js/common/device-id.js'
import brandLogo from '@/img/头像.png'

const router = useRouter()
const route = useRoute()

// 模式：'login' | 'register' | 'email' | 'admin'（默认登录）
const mode = ref('login')

// 响应式状态
const username = ref('')
/** 注册时的昵称（可留空，后端会默认跟随账户号）；不限语言，最多 36 个字符 */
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
    const response = await api.post('/captcha/status', {
      token: pass.token,
      deviceId: ensureDeviceId()
    })
    if (!response.ok) return
    const data = await response.json()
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
watch(
  () => route.query.mode,
  (m) => {
    mode.value = (m === 'register' || m === 'email' || m === 'admin') ? m : 'login'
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
async function performLogin(uname, pwd, deviceId, remember, captchaToken) {
  try {
    await storeLoginData(uname, remember)

    // 执行登录（封禁状态已在 handleLogin 中优先检查过）
    const response = await api.post('/users/login', {
      username: uname,
      password: pwd,
      deviceId,
      remember,
      captchaToken
    })
    const data = await response.json()

    if (response.ok && data && data.accessToken) {
      setAccessToken(data.accessToken)
      localStorage.setItem('deviceId', data.deviceId)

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
    } else if (response.status === 428) {
      // 428：服务端要求先完成人机验证（凭证过期/被吊销/设备不匹配）
      dropCaptchaPass()
      showError((data && data.message) || '请先完成滑动验证')
      isLoading.value = false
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
      throw new Error(errorMsg || '账户号或密码错误')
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
    const forceResponse = await api.post('/users/forceLogin', {
      username: username.value,
      deviceId: currentDeviceId
    })

    if (!forceResponse.ok) throw new Error('强制登录失败')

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
    const response = await api.post('/admin/users/login', { username: username.value, password: password.value })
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

    const response = await api.post('/users/register', {
      username: sanitizedUsername,
      password: sanitizedPassword,
      nickname: nicknameValue || null
    })
    const data = await response.json()

    if (response.ok && data) {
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

// 页面加载时初始化
onMounted(() => {
  getGreeting()

  // 恢复本设备的免验证凭证：有效期内不需要再滑动，同时静默向服务端确认一次
  refreshCaptchaPass()
  verifyCaptchaPassRemote()

  document.body.style.overflow = 'hidden'
  document.body.style.background = '#eff8ff'

  // 恢复记住的账户号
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

  clearTimeout(captchaAlertTimer)
})
</script>

<style scoped>
/* ============ 设计变量：与 MainLayout 保持同一套简约白 + 蓝 ============ */
.auth-page {
  --accent: #2f6bff;
  --accent-strong: #2559e0;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --text-3: #adb3c0;
  --line: #edeff3;
  --hover: #f4f5f8;

  position: relative;
  width: 100%;
  height: 100%;
  box-sizing: border-box;
  padding: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background:
    radial-gradient(940px 620px at 84% -8%, rgba(56, 189, 248, 0.2), transparent 62%),
    radial-gradient(860px 580px at 0% 16%, rgba(14, 165, 233, 0.13), transparent 64%),
    radial-gradient(760px 520px at 100% 62%, rgba(147, 197, 253, 0.16), transparent 66%),
    linear-gradient(180deg, #ffffff 0%, #eff8ff 34%, #eaf6ff 62%, #ffffff 100%);
  animation: auth-page-in 0.5s ease both;
}

@keyframes auth-page-in {
  from { opacity: 0; }
  to   { opacity: 1; }
}

/* ---- 背景：网格 ---- */
.fx-grid {
  position: absolute;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(2, 119, 189, 0.055) 1px, transparent 1px),
    linear-gradient(90deg, rgba(2, 119, 189, 0.055) 1px, transparent 1px);
  background-size: 72px 72px;
  mask-image: radial-gradient(circle at 50% 30%, #000 8%, transparent 76%);
  -webkit-mask-image: radial-gradient(circle at 50% 30%, #000 8%, transparent 76%);
}

/* ---- 背景：模糊光晕 ---- */
.fx-aura {
  position: absolute;
  z-index: 0;
  width: 620px;
  height: 620px;
  border-radius: 50%;
  pointer-events: none;
  filter: blur(120px);
  opacity: 0.45;
}

.fx-aura--one {
  top: -200px;
  right: -140px;
  background: rgba(56, 189, 248, 0.28);
  animation: aura-drift 18s ease-in-out infinite;
}

.fx-aura--two {
  bottom: -240px;
  left: -180px;
  background: rgba(147, 197, 253, 0.32);
  animation: aura-drift 22s ease-in-out infinite reverse;
}

@keyframes aura-drift {
  0%, 100% { transform: translate3d(0, 0, 0) scale(1); }
  50%      { transform: translate3d(-40px, 30px, 0) scale(1.12); }
}

/* ============ 卡片骨架 ============ */
.auth-shell {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 980px;
  max-height: 100%;
  min-height: 580px;
  display: flex;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 20px;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.08);
  overflow: hidden;
}

/* ============ 左侧品牌区 ============ */
.brand-side {
  position: relative;
  flex: 0 0 372px;
  box-sizing: border-box;
  padding: 34px 32px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  overflow: hidden;
  border-right: 1px solid var(--line);
  background: linear-gradient(180deg, #eaf4ff 0%, #f5faff 58%, #ffffff 100%);
}

.brand-deco {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.brand-deco::before,
.brand-deco::after {
  content: '';
  position: absolute;
  border-radius: 50%;
}

.brand-deco::before {
  top: -110px;
  right: -110px;
  width: 280px;
  height: 280px;
  background: radial-gradient(circle at 35% 35%, rgba(47, 107, 255, 0.16), rgba(47, 107, 255, 0) 70%);
}

.brand-deco::after {
  bottom: -140px;
  left: -90px;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle at 50% 50%, rgba(47, 107, 255, 0.10), rgba(47, 107, 255, 0) 70%);
}

.brand-top,
.brand-body,
.brand-foot {
  position: relative;
  z-index: 1;
}

.brand-top {
  display: flex;
  align-items: center;
  gap: 11px;
}

.brand-mark {
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: #fff;
  border: 1px solid rgba(47, 107, 255, 0.16);
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.16);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.brand-logo {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  border-radius: inherit;
}

.brand-mark.sm {
  flex-basis: 32px;
  width: 32px;
  height: 32px;
  border-radius: 9px;
}

.brand-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text);
  letter-spacing: 0.2px;
  line-height: 1.3;
}

.brand-name span {
  display: block;
  font-size: 11px;
  font-weight: 500;
  color: var(--text-2);
  letter-spacing: 0.4px;
}

.brand-body {
  position: relative;
  padding: 26px 0;
}

/* 品牌文案随模式切换：与右侧表单同步交叉过渡（4 条功能点高度一致，无需高度形变） */
@keyframes brand-in {
  from { opacity: 0; transform: translateY(9px); }
  to   { opacity: 1; transform: translateY(0); }
}

@keyframes brand-out {
  from { opacity: 1; transform: translateY(0); }
  to   { opacity: 0; transform: translateY(-9px); }
}

.brand-swap-enter-active {
  animation: brand-in 0.36s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.brand-swap-leave-active {
  position: absolute;
  top: 26px;
  left: 0;
  width: 100%;
  z-index: 1;
  pointer-events: none;
  animation: brand-out 0.22s ease-in both;
}

.brand-headline {
  margin: 0 0 8px;
  font-size: 23px;
  font-weight: 700;
  color: var(--text);
  letter-spacing: 0.3px;
}

.brand-desc {
  margin: 0 0 22px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--text-2);
}

.brand-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.brand-list li {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.brand-fi {
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
}

.brand-fi-text h4 {
  margin: 0 0 2px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}

.brand-fi-text p {
  margin: 0;
  font-size: 11.5px;
  color: var(--text-2);
}

.brand-foot {
  font-size: 11px;
  color: var(--text-3);
  letter-spacing: 0.3px;
}

/* ============ 右侧表单区 ============ */
.form-side {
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

.form-side::-webkit-scrollbar {
  width: 0;
  height: 0;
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

/* ---- 分段切换（密码登录 / 邮箱验证码） ---- */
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
  width: calc(50% - 3px);
  height: calc(100% - 6px);
  border-radius: 9px;
  background: #fff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
  transition: transform 0.28s cubic-bezier(0.34, 1.2, 0.64, 1);
}

.seg-thumb.right {
  transform: translateX(100%);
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

/* ---- 其他登录方式 ---- */
.alt-divider {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 22px 0 14px;
  color: var(--text-3);
  font-size: 11.5px;
}

.alt-divider::before,
.alt-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--line);
}

.alt-actions {
  display: flex;
  gap: 10px;
}

.alt-btn {
  flex: 1;
  height: 38px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  color: #5b6270;
  font-size: 12.5px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  transition: border-color 0.2s ease, color 0.2s ease, background 0.2s ease;
}

.alt-btn em {
  font-style: normal;
}

.alt-btn i {
  font-size: 13px;
}

.alt-btn:hover {
  border-color: rgba(47, 107, 255, 0.4);
  background: #fafcff;
  color: var(--accent);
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

/* ============ 响应式 ============ */
@media (max-width: 900px) {
  .auth-page {
    padding: 0;
  }

  .auth-shell {
    max-width: 100%;
    min-height: 100%;
    border: none;
    border-radius: 0;
    box-shadow: none;
  }

  .brand-side {
    display: none;
  }

  .brand-mini {
    display: flex;
  }

  .form-side {
    padding: 32px 24px;
  }

  /* 窄屏整页滚动：表单块顶部对齐，避免上下留白把内容挤出视口 */
  .form-inner {
    margin: 0 auto;
  }

  .requirements {
    grid-template-columns: 1fr;
  }
}

@media (max-height: 620px) {
  .auth-page {
    padding: 12px;
  }

  .auth-shell {
    min-height: 0;
  }

  .form-side {
    padding: 24px 32px;
  }

  .brand-body {
    padding: 14px 0;
  }

  .brand-list {
    gap: 10px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .auth-page,
  .mode-panel,
  .mode-swap,
  .mode-enter-active,
  .mode-leave-active,
  .mode-head-enter-active,
  .mode-head-leave-active,
  .brand-swap-enter-active,
  .brand-swap-leave-active,
  .seg-thumb,
  .fx-aura,
  .dialog,
  .dialog-mask {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
