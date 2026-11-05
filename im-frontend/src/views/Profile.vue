<template>
  <div class="pf-page">
    <!-- 玻璃质感的底色光斑：卡片 blur 需要背后有内容才成立 -->
    <div class="pf-aura pf-aura-a"></div>
    <div class="pf-aura pf-aura-b"></div>
    <div class="pf-aura pf-aura-c"></div>

    <div class="pf-scroll">
      <div class="pf-shell">
        <!-- 他人资料：可从这里回到自己 -->
        <button v-if="isViewingOther" class="pf-back" @click="backToSelf">
          <i class="fas fa-arrow-left"></i>
          <span>返回我的资料</span>
        </button>

        <div class="pf-card">
          <div class="pf-cover">
            <div class="pf-cover-glow"></div>
            <div class="pf-cover-mesh"></div>
          </div>

          <div class="pf-main">
            <!-- 身份区 -->
            <div class="pf-identity">
              <div class="pf-avatar-box">
                <img :src="avatarUrl" class="pf-avatar" alt="头像">
                <span class="pf-level-badge">LV{{ displayUser.level || 0 }}</span>
              </div>

              <div class="pf-identity-info">
                <h1 class="pf-name">{{ displayUser.nickname || displayUser.username || '用户' }}</h1>
                <div class="pf-account">
                  <i class="fas fa-at"></i>{{ displayUser.username || '--' }}
                </div>
                <div class="pf-tags">
                  <span class="pf-tag" :class="genderClass">
                    <i :class="genderIcon"></i>{{ genderText }}
                  </span>
                  <span class="pf-tag" v-if="displayUser.age">
                    <i class="fas fa-birthday-cake"></i>{{ displayUser.age }}岁
                  </span>
                  <span class="pf-tag" v-if="displayUser.region">
                    <i class="fas fa-map-marker-alt"></i>{{ displayUser.region }}
                  </span>
                  <button
                    v-if="displayUser.titleName"
                    class="pf-tag pf-tag-title"
                    :style="titleStyle"
                    @click="showLevelTitlesModal = true"
                    title="查看全部等级头衔"
                  >
                    <i class="fas fa-medal"></i>{{ displayUser.titleName }}
                  </button>
                  <span class="pf-tag" v-if="displayUser.ipRegion">
                    <i class="fas fa-network-wired"></i>IP属地 · {{ displayUser.ipRegion }}
                  </span>
                  <span class="pf-tag pf-tag-ban" v-if="displayBanned">
                    <i class="fas fa-ban"></i>已封禁
                  </span>
                </div>
              </div>
            </div>

            <p class="pf-bio">{{ displayUser.bio || '这个人很懒，什么都没留下...' }}</p>

            <div class="pf-progress" v-if="displayUser.level">
              <div class="pf-progress-track">
                <div class="pf-progress-fill" :style="{ width: progressWidth }"></div>
              </div>
              <span class="pf-progress-text">LV{{ displayUser.level }}<em v-if="displayUser.titleName"> · {{ displayUser.titleName }}</em></span>
            </div>

            <!-- 概览 -->
            <div class="pf-stats">
              <div class="pf-stat">
                <b>{{ worksList.length }}</b>
                <span>作品</span>
              </div>
              <div class="pf-stat">
                <b>LV{{ displayUser.level || 0 }}</b>
                <span>等级</span>
              </div>
              <div class="pf-stat">
                <b>{{ joinText || '--' }}</b>
                <span>加入时间</span>
              </div>
            </div>

            <!-- 资料项 -->
            <div class="pf-info">
              <div class="pf-info-item" v-if="displayUser.region">
                <i class="fas fa-map-marker-alt"></i>
                <span>{{ displayUser.region }}</span>
              </div>
              <div class="pf-info-item" v-if="displayUser.phone">
                <i class="fas fa-phone"></i>
                <span>{{ displayUser.phone }}</span>
              </div>
              <div class="pf-info-item" v-if="displayUser.email">
                <i class="fas fa-envelope"></i>
                <span>{{ displayUser.email }}</span>
              </div>
              <div class="pf-info-item" v-if="joinFullText">
                <i class="fas fa-calendar-alt"></i>
                <span>{{ joinFullText }}</span>
              </div>
            </div>

            <!-- 作品 -->
            <section class="pf-works">
              <div class="pf-works-head">
                <span class="pf-works-title"><i class="fas fa-images"></i> 作品</span>
                <span class="pf-works-count">{{ worksList.length }}</span>
              </div>

              <div class="pf-works-grid" v-if="worksList.length">
                <div v-for="work in worksList" :key="work.id" class="pf-work">
                  <img :src="getWorkUrl(work.path)" alt="作品">
                  <button
                    v-if="!isViewingOther"
                    class="pf-work-del"
                    title="删除作品"
                    @click.stop="deleteWork(work.id)"
                  >
                    <i class="fas fa-trash"></i>
                  </button>
                </div>
              </div>

              <div class="pf-works-empty" v-else>
                <i class="fas fa-inbox"></i>
                <p>{{ isViewingOther ? 'TA 还没有发布作品' : '还没有作品，从下方上传第一个吧' }}</p>
              </div>

              <div
                v-if="!isViewingOther"
                class="pf-upload"
                :class="{ 'pf-uploading': uploading }"
                @click="triggerWorkUpload"
                @dragover.prevent="onDragOver"
                @dragleave="onDragLeave"
                @drop.prevent="onDrop"
              >
                <i :class="uploading ? 'fas fa-spinner fa-spin' : 'fas fa-plus'"></i>
                <span>{{ uploading ? `上传中 ${uploadFileCount} 个文件` : '上传作品' }}</span>
                <input
                  type="file"
                  ref="workInputRef"
                  accept="image/*,video/*"
                  multiple
                  style="display: none"
                  @change="handleWorkUpload"
                >
              </div>
            </section>
          </div>
        </div>
      </div>
    </div>

    <!-- 浮动底部栏：只在看自己的资料时出现 -->
    <div class="pf-dock" v-if="!isViewingOther">
      <button class="pf-dock-primary" @click="openEditProfile">
        <i class="fas fa-user-pen"></i><span>编辑资料</span>
      </button>
      <span class="pf-dock-sep"></span>
      <button @click="showPasswordModal = true">
        <i class="fas fa-lock"></i><span>修改密码</span>
      </button>
      <span class="pf-dock-sep"></span>
      <button @click="triggerAvatarUpload">
        <i class="fas fa-camera"></i><span>修改头像</span>
      </button>
    </div>

    <input type="file" ref="avatarInputRef" accept="image/*" style="display: none" @change="handleAvatarUpload">

    <!-- 编辑资料 -->
    <div class="pf-mask" :class="{ open: showEditProfile }" @click.self="showEditProfile = false">
      <div class="pf-dialog pf-dialog-form">
        <div class="pf-dialog-head">
          <h3><i class="fas fa-user-pen"></i> 编辑资料</h3>
          <button class="pf-dialog-close" @click="showEditProfile = false"><i class="fas fa-times"></i></button>
        </div>

        <div class="pf-dialog-body">
          <div class="pf-field">
            <label>昵称</label>
            <input v-model="formData.nickname" type="text" maxlength="36" placeholder="给自己取一个好听的名字吧~">
            <div class="pf-hint">最多 36 个字符（{{ nicknameLengthValue }}/36），不限语言；账户号注册后不可修改</div>
            <div class="pf-error" v-if="nicknameError">{{ nicknameError }}</div>
          </div>

          <div class="pf-row">
            <div class="pf-field">
              <label>性别</label>
              <select v-model="formData.gender">
                <option value="SECRET">保密</option>
                <option value="MALE">男</option>
                <option value="FEMALE">女</option>
              </select>
            </div>
            <div class="pf-field">
              <label>年龄</label>
              <input v-model="formData.age" type="number" min="1" max="120" placeholder="年龄">
            </div>
          </div>

          <div class="pf-field">
            <label>手机号</label>
            <input v-model="formData.phone" type="tel" placeholder="11 位手机号码">
            <div class="pf-error" v-if="phoneError">{{ phoneError }}</div>
          </div>

          <div class="pf-field">
            <label>地区</label>
            <select v-model="formData.region">
              <option value="">请选择省份</option>
              <option v-for="r in regions" :key="r" :value="r">{{ r }}</option>
            </select>
          </div>

          <div class="pf-field">
            <label>邮箱（登录凭证）</label>
            <input v-model="formData.email" type="email" placeholder="您的邮箱地址">
            <div class="pf-error" v-if="emailError">{{ emailError }}</div>
          </div>

          <div class="pf-field">
            <label>个人简介</label>
            <textarea v-model="formData.bio" placeholder="介绍一下自己吧..."></textarea>
          </div>
        </div>

        <div class="pf-dialog-foot">
          <button class="pf-btn ghost" @click="showEditProfile = false">取消</button>
          <button class="pf-btn primary" :disabled="saving" @click="handleSaveProfile">
            <i :class="saving ? 'fas fa-spinner fa-spin' : 'fas fa-check'"></i>
            {{ saving ? '保存中' : '保存更改' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 修改密码 -->
    <div class="pf-mask" :class="{ open: showPasswordModal }" @click.self="showPasswordModal = false">
      <div class="pf-dialog">
        <div class="pf-dialog-head">
          <h3><i class="fas fa-lock"></i> 修改密码</h3>
          <button class="pf-dialog-close" @click="showPasswordModal = false"><i class="fas fa-times"></i></button>
        </div>

        <div class="pf-dialog-body">
          <div class="pf-field">
            <label>原密码</label>
            <input v-model="passwordForm.oldPassword" type="password" placeholder="请输入当前密码">
          </div>

          <div class="pf-field">
            <label>新密码</label>
            <input v-model="passwordForm.newPassword" type="password" placeholder="包含大小写字母和数字，至少 8 位">
            <div class="pf-pwd-checks">
              <span :class="passwordChecks.length ? 'pass' : 'fail'"><i :class="passwordChecks.length ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>至少 8 个字符</span>
              <span :class="passwordChecks.uppercase ? 'pass' : 'fail'"><i :class="passwordChecks.uppercase ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>包含大写字母</span>
              <span :class="passwordChecks.lowercase ? 'pass' : 'fail'"><i :class="passwordChecks.lowercase ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>包含小写字母</span>
              <span :class="passwordChecks.number ? 'pass' : 'fail'"><i :class="passwordChecks.number ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>包含至少 1 位数字</span>
            </div>
            <div class="pf-strength" :class="passwordStrengthClass" v-if="passwordForm.newPassword">{{ passwordStrengthText }}</div>
          </div>

          <div class="pf-field">
            <label>确认新密码</label>
            <input v-model="passwordForm.confirmPassword" type="password" placeholder="再次输入新密码">
            <div class="pf-pwd-checks">
              <span :class="passwordChecks.match ? 'pass' : 'fail'"><i :class="passwordChecks.match ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>两次输入一致</span>
            </div>
          </div>

          <div class="pf-error" v-if="passwordError">{{ passwordError }}</div>
        </div>

        <div class="pf-dialog-foot">
          <button class="pf-btn ghost" @click="showPasswordModal = false">取消</button>
          <button class="pf-btn primary" :disabled="!passwordFormValid" @click="handleChangePassword">确认修改</button>
        </div>
      </div>
    </div>

    <!-- 删除作品确认 -->
    <div class="pf-mask" :class="{ open: showDeleteConfirm }" @click.self="showDeleteConfirm = false">
      <div class="pf-dialog pf-dialog-sm">
        <div class="pf-dialog-head">
          <h3><i class="fas fa-trash"></i> 删除作品</h3>
          <button class="pf-dialog-close" @click="showDeleteConfirm = false"><i class="fas fa-times"></i></button>
        </div>
        <div class="pf-dialog-body">
          <p class="pf-confirm-text">确定要删除这个作品吗？此操作不可撤销。</p>
        </div>
        <div class="pf-dialog-foot">
          <button class="pf-btn ghost" @click="showDeleteConfirm = false">取消</button>
          <button class="pf-btn danger" @click="confirmDeleteWork">确定删除</button>
        </div>
      </div>
    </div>

    <!-- 等级头衔 -->
    <div class="pf-mask" :class="{ open: showLevelTitlesModal }" @click.self="showLevelTitlesModal = false">
      <div class="pf-dialog pf-dialog-wide">
        <div class="pf-dialog-head">
          <h3><i class="fas fa-trophy"></i> 等级头衔一览</h3>
          <button class="pf-dialog-close" @click="showLevelTitlesModal = false"><i class="fas fa-times"></i></button>
        </div>
        <div class="pf-dialog-body">
          <div class="pf-titles-grid">
            <div
              v-for="title in LEVEL_TITLES"
              :key="title.level"
              class="pf-title-card"
              :class="{ current: displayUser.level === title.level, locked: (displayUser.level || 0) < title.level }"
              :style="{ '--title-color': title.color }"
            >
              <span class="pf-title-lv">LV{{ title.level }}</span>
              <span class="pf-title-name">{{ title.name }}</span>
              <span class="pf-title-state">
                {{ displayUser.level === title.level ? '当前' : ((displayUser.level || 0) > title.level ? '已解锁' : '未解锁') }}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 提示 -->
    <div class="pf-toast" :class="[toastType, { show: toastVisible }]">
      <i :class="toastIcon"></i>
      <span>{{ toastMessage }}</span>
    </div>

    <!-- 封禁提示 -->
    <div class="pf-ban" v-if="isBanned && !isViewingOther">
      <span><i class="fas fa-ban"></i> 该账号已封禁</span>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch, inject } from 'vue'
import { api } from '@/js/common/api-client.js'
import { useUserStore } from '@/stores/user.js'

const API_BASE_URL = computed(() => {
  if (typeof window !== 'undefined') {
    return `https://${window.location.hostname}:8443`
  }
  return ''
})

const userStore = useUserStore()

const MAX_XSS_ATTEMPTS = 3
const INSULTS = ['请不要XSS攻击，当前脚本已失效']

const regions = [
  '北京市', '天津市', '河北省', '山西省', '内蒙古自治区', '辽宁省', '吉林省', '黑龙江省',
  '上海市', '江苏省', '浙江省', '安徽省', '福建省', '江西省', '山东省', '河南省',
  '湖北省', '湖南省', '广东省', '广西壮族自治区', '海南省', '重庆市', '四川省',
  '贵州省', '云南省', '西藏自治区', '陕西省', '甘肃省', '青海省', '宁夏回族自治区',
  '新疆维吾尔自治区', '台湾省', '香港特别行政区', '澳门特别行政区', '海外'
]

const LEVEL_TITLES = [
  { level: 1, name: '初来乍到', color: '#43A047' },
  { level: 2, name: '小有名气', color: '#7CB342' },
  { level: 3, name: '渐入佳境', color: '#C0CA33' },
  { level: 4, name: '常驻居民', color: '#FDD835' },
  { level: 5, name: '资深住户', color: '#FFB300' },
  { level: 6, name: '老友记', color: '#FB8C00' },
  { level: 7, name: '时光见证者', color: '#F4511E' },
  { level: 8, name: '元老级', color: '#E53935' },
  { level: 9, name: '核心骨干', color: '#C62828' },
  { level: 10, name: '永恒灯塔', color: '#B71C1C' },
]

const avatarInputRef = ref(null)
const workInputRef = ref(null)

const profileTargetUser = inject('profileTargetUser', null)

/** 自己的资料 */
const profileData = reactive({
  username: '',
  nickname: '',
  avatar: '',
  gender: 'SECRET',
  age: null,
  region: '',
  ipRegion: '',
  phone: '',
  email: '',
  bio: '',
  level: null,
  titleName: '',
  titleColor: '#43A047',
  joinDate: null,
  worksCount: 0
})

/** 他人的资料 */
const viewingUser = reactive({
  username: '',
  nickname: '',
  avatar: '',
  gender: 'SECRET',
  age: null,
  region: '',
  ipRegion: '',
  phone: '',
  email: '',
  bio: '',
  level: null,
  titleName: '',
  titleColor: '#43A047',
  joinDate: null
})

const works = ref([])
const viewingUserWorks = ref([])
const viewingUserBanned = ref(false)
const isViewingOther = ref(false)

const avatarSrc = ref('default_avatar.png')
const isBanned = ref(false)
const uploading = ref(false)
const uploadFileCount = ref(0)

const formData = reactive({
  nickname: '',
  gender: 'SECRET',
  age: null,
  phone: '',
  region: '',
  email: '',
  bio: ''
})
const nicknameError = ref('')
const phoneError = ref('')
const emailError = ref('')
const nicknameLengthValue = computed(() => Array.from(String(formData.nickname || '')).length)
const saving = ref(false)

const showEditProfile = ref(false)
const showPasswordModal = ref(false)
const showDeleteConfirm = ref(false)
const showLevelTitlesModal = ref(false)
const deleteTargetId = ref(null)

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})
const passwordError = ref('')

const toastVisible = ref(false)
const toastMessage = ref('')
const toastType = ref('success')

// ==================== 展示数据（自己 / 他人共用一套） ====================

const displayUser = computed(() => (isViewingOther.value ? viewingUser : profileData))

const avatarUrl = computed(() => {
  if (isViewingOther.value) {
    return viewingUser.avatar ? `${API_BASE_URL.value}/uploads/${viewingUser.avatar}` : 'default_avatar.png'
  }
  return avatarSrc.value
})

const displayBanned = computed(() => (isViewingOther.value ? viewingUserBanned.value : isBanned.value))

const worksList = computed(() => (isViewingOther.value ? viewingUserWorks.value : works.value))

const genderText = computed(() => {
  switch (displayUser.value.gender) {
    case 'MALE': return '男'
    case 'FEMALE': return '女'
    default: return '保密'
  }
})

const genderIcon = computed(() => {
  switch (displayUser.value.gender) {
    case 'MALE': return 'fas fa-mars'
    case 'FEMALE': return 'fas fa-venus'
    default: return 'fas fa-user-secret'
  }
})

const genderClass = computed(() => {
  switch (displayUser.value.gender) {
    case 'MALE': return 'male'
    case 'FEMALE': return 'female'
    default: return 'secret'
  }
})

const titleStyle = computed(() => {
  const color = displayUser.value.titleColor || '#2563eb'
  return {
    color,
    borderColor: `${color}33`,
    background: `${color}14`,
  }
})

const progressWidth = computed(() => {
  const level = Number(displayUser.value.level) || 0
  return `${Math.max(0, Math.min(100, level * 10))}%`
})

const joinText = computed(() => {
  const value = displayUser.value.joinDate
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
})

const joinFullText = computed(() => {
  const value = displayUser.value.joinDate
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return `加入于 ${date.getFullYear()}年${date.getMonth() + 1}月`
})

const toastIcon = computed(() => {
  switch (toastType.value) {
    case 'success': return 'fas fa-check-circle'
    case 'error': return 'fas fa-times-circle'
    case 'info': return 'fas fa-info-circle'
    default: return 'fas fa-check-circle'
  }
})

const passwordChecks = computed(() => {
  const pwd = passwordForm.newPassword
  const confirm = passwordForm.confirmPassword
  return {
    length: pwd.length >= 8,
    uppercase: /[A-Z]/.test(pwd),
    lowercase: /[a-z]/.test(pwd),
    number: /\d/.test(pwd),
    match: pwd !== '' && pwd === confirm
  }
})

const passwordStrengthText = computed(() => {
  const pwd = passwordForm.newPassword
  if (!pwd) return ''
  let strength = 0
  if (pwd.length >= 8) strength++
  if (pwd.length >= 12) strength++
  if (/[A-Z]/.test(pwd)) strength++
  if (/[a-z]/.test(pwd)) strength++
  if (/\d/.test(pwd)) strength++
  if (/[^a-zA-Z0-9]/.test(pwd)) strength++
  if (strength <= 2) return '密码强度：弱'
  if (strength <= 4) return '密码强度：中等'
  return '密码强度：强'
})

const passwordStrengthClass = computed(() => {
  const pwd = passwordForm.newPassword
  if (!pwd) return ''
  let strength = 0
  if (pwd.length >= 8) strength++
  if (pwd.length >= 12) strength++
  if (/[A-Z]/.test(pwd)) strength++
  if (/[a-z]/.test(pwd)) strength++
  if (/\d/.test(pwd)) strength++
  if (/[^a-zA-Z0-9]/.test(pwd)) strength++
  if (strength <= 2) return 'weak'
  if (strength <= 4) return 'medium'
  return 'strong'
})

const passwordFormValid = computed(() => {
  const c = passwordChecks.value
  return c.length && c.uppercase && c.lowercase && c.number && c.match
    && passwordForm.oldPassword.trim() !== ''
})

// ==================== 通用 ====================

function isPotentialXSS(input) {
  if (!input || input.trim() === '') return false
  const suspiciousPatterns = [
    /<script/i, /javascript:/i, /onerror=/i, /onload=/i, /eval\(/i,
    /document\./i, /window\./i, /alert\(/i, /prompt\(/i, /confirm\(/i,
    /<iframe/i, /<object/i, /<embed/i, /data:/i, /vbscript:/i
  ]
  return suspiciousPatterns.some((pattern) => pattern.test(input))
}

function handleXSSAttack() {
  const warning = INSULTS[Math.floor(Math.random() * INSULTS.length)]
  showToast(warning, 'error')
}

function showToast(message, type = 'success') {
  toastMessage.value = message
  toastType.value = type
  toastVisible.value = true
  setTimeout(() => {
    toastVisible.value = false
  }, 3000)
}

function getWorkUrl(path) {
  if (!path) return ''
  return `${API_BASE_URL.value}/uploads/${path}`
}

// ==================== 资料加载 ====================

function syncFormFromProfile() {
  formData.nickname = profileData.nickname || profileData.username || ''
  formData.gender = profileData.gender || 'SECRET'
  formData.age = profileData.age || null
  formData.phone = profileData.phone || ''
  formData.region = profileData.region || ''
  formData.email = profileData.email || ''
  formData.bio = profileData.bio || ''
}

function updateProfileUIData(data) {
  profileData.username = data.username || ''
  profileData.nickname = data.nickname || data.username || ''
  profileData.avatar = data.avatar || ''
  profileData.gender = data.gender || 'SECRET'
  profileData.age = data.age || null
  profileData.region = data.region || ''
  profileData.ipRegion = data.ipRegion || ''
  profileData.phone = data.phone || ''
  profileData.email = data.email || ''
  profileData.bio = data.bio || ''
  profileData.level = data.level || null
  profileData.titleName = data.titleName || ''
  profileData.titleColor = data.titleColor || '#43A047'
  profileData.joinDate = data.joinDate || null
  profileData.worksCount = data.worksCount || 0

  avatarSrc.value = data.avatar
    ? `${API_BASE_URL.value}/uploads/${data.avatar}`
    : 'default_avatar.png'

  syncFormFromProfile()
}

async function loadMyProfile() {
  try {
    const response = await api.get('/profile')
    if (!response.ok) throw new Error('获取资料失败')
    const data = await response.json()
    updateProfileUIData(data)
    works.value = data.works || []
    await checkAccountBanStatus(data.username)
  } catch (error) {
    showToast('加载个人资料失败，请刷新重试', 'error')
  }
}

async function loadUserProfile(username) {
  const keyword = String(username || '').trim()
  if (!keyword) return
  if (isPotentialXSS(keyword)) {
    handleXSSAttack()
    return
  }

  // 查的是自己：直接回到自己的资料，避免出现一个没有底栏的「他人」视图。
  // profileData 可能还没加载完，用 store 里的账户号兜底
  const self = profileData.username || userStore.username
  if (self && keyword === self) {
    backToSelf()
    return
  }

  try {
    const response = await api.get(`/users/search/${encodeURIComponent(keyword)}`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '加载失败')
    }
    const data = await response.json()
    if (data.message === '用户不存在') {
      showToast('用户不存在', 'error')
      return
    }

    const user = data.user || {}
    viewingUser.username = user.username || ''
    viewingUser.nickname = user.nickname || user.username || '用户'
    viewingUser.avatar = user.avatar || ''
    viewingUser.gender = user.gender || 'SECRET'
    viewingUser.age = user.age || null
    viewingUser.region = user.region || ''
    viewingUser.ipRegion = user.ipRegion || ''
    viewingUser.phone = user.phone || ''
    viewingUser.email = user.email || ''
    viewingUser.bio = user.bio || ''
    viewingUser.level = user.level || null
    viewingUser.titleName = user.titleName || ''
    viewingUser.titleColor = user.titleColor || '#43A047'
    viewingUser.joinDate = user.joinDate || null
    viewingUserWorks.value = user.works || []

    isViewingOther.value = true
    await checkViewingUserBanStatus(user.username)
  } catch (error) {
    showToast('加载用户资料失败：' + error.message, 'error')
  }
}

async function checkAccountBanStatus(username) {
  if (!username) {
    isBanned.value = false
    return
  }
  try {
    const response = await api.post('/users/check-ban', { credential: username })
    if (!response.ok) throw new Error('检查封禁状态失败')
    const result = await response.json()
    isBanned.value = result.isBanned
  } catch (error) {
    isBanned.value = false
  }
}

async function checkViewingUserBanStatus(username) {
  if (!username) {
    viewingUserBanned.value = false
    return
  }
  try {
    const response = await api.post('/users/check-ban', { credential: username })
    if (!response.ok) throw new Error('检查封禁状态失败')
    const result = await response.json()
    viewingUserBanned.value = result.isBanned
  } catch (error) {
    viewingUserBanned.value = false
  }
}

/** 从他人资料回到自己的资料 */
function backToSelf() {
  isViewingOther.value = false
  viewingUserWorks.value = []
  viewingUserBanned.value = false
  Object.keys(viewingUser).forEach((key) => {
    viewingUser[key] = key === 'titleColor' ? '#43A047' : (key === 'gender' ? 'SECRET' : '')
  })
  viewingUser.level = null
  viewingUser.age = null
  viewingUser.joinDate = null
}

// ==================== 编辑资料 ====================

function openEditProfile() {
  syncFormFromProfile()
  nicknameError.value = ''
  phoneError.value = ''
  emailError.value = ''
  showEditProfile.value = true
}

async function handleSaveProfile() {
  phoneError.value = ''
  emailError.value = ''
  nicknameError.value = ''

  const nickname = String(formData.nickname || '').trim()
  if (!nickname) {
    nicknameError.value = '昵称不能为空'
    return
  }
  if (Array.from(nickname).length > 36) {
    nicknameError.value = '昵称最多 36 个字符'
    return
  }

  const phone = String(formData.phone || '').trim()
  if (phone && !/^1[3-9]\d{9}$/.test(phone)) {
    phoneError.value = '请输入有效的手机号码'
    return
  }
  const email = String(formData.email || '').trim()
  if (email && !/^[\w-.]+@([\w-]+\.)+[\w-]{2,4}$/.test(email)) {
    emailError.value = '请输入有效的邮箱地址'
    return
  }
  if (isPotentialXSS(formData.bio) || isPotentialXSS(formData.region) || isPotentialXSS(phone) || isPotentialXSS(email)) {
    handleXSSAttack()
    return
  }

  const updates = {
    nickname,
    age: formData.age ? parseInt(formData.age, 10) : null,
    region: formData.region,
    bio: formData.bio,
    gender: formData.gender,
    phone: phone || null,
    email: email || null
  }

  saving.value = true
  try {
    const response = await api.post('/profile/update', updates)
    if (!response.ok) {
      const err = await response.json()
      if (err.message && err.message.includes('邮箱')) {
        emailError.value = err.message
        return
      }
      throw new Error(err.message || '更新失败')
    }
    const data = await response.json()
    showToast(data.message || '资料更新成功', 'success')
    // 昵称改了要立刻反映到全局展示名（侧边栏、聊天页读的是 store）
    userStore.setNickname(nickname)
    showEditProfile.value = false
    await loadMyProfile()
  } catch (error) {
    showToast(error.message, 'error')
  } finally {
    saving.value = false
  }
}

// ==================== 头像 ====================

function triggerAvatarUpload() {
  avatarInputRef.value?.click()
}

async function handleAvatarUpload() {
  const file = avatarInputRef.value?.files?.[0]
  if (!file) return
  const payload = new FormData()
  payload.append('file', file)
  try {
    const response = await api.post('/profile/avatar', payload)
    if (!response.ok) throw new Error('上传失败')
    const data = await response.json()
    if (data.avatar) {
      avatarSrc.value = `${API_BASE_URL.value}/uploads/${data.avatar}`
      profileData.avatar = data.avatar
      showToast('头像上传成功', 'success')
    }
  } catch (error) {
    showToast('上传头像失败: ' + error.message, 'error')
  } finally {
    // 允许重复选择同一张图
    if (avatarInputRef.value) avatarInputRef.value.value = ''
  }
}

// ==================== 作品 ====================

function triggerWorkUpload() {
  if (!uploading.value) {
    workInputRef.value?.click()
  }
}

async function handleWorkUpload() {
  const files = workInputRef.value?.files
  if (!files || files.length === 0) return
  for (let i = 0; i < files.length; i++) {
    if (isPotentialXSS(files[i].name)) {
      showToast('文件名包含不安全字符', 'error')
      return
    }
  }
  uploading.value = true
  uploadFileCount.value = files.length
  try {
    const uploads = Array.from(files).map((file) => {
      const payload = new FormData()
      payload.append('file', file)
      return api.post('/profile/works', payload)
    })
    await Promise.all(uploads)
    showToast(`成功上传 ${files.length} 个作品`, 'success')
    await loadMyProfile()
  } catch (error) {
    showToast('部分作品上传失败', 'error')
  } finally {
    uploading.value = false
    uploadFileCount.value = 0
    if (workInputRef.value) workInputRef.value.value = ''
  }
}

function onDragOver(e) {
  e.currentTarget.classList.add('drag')
}

function onDragLeave(e) {
  e.currentTarget.classList.remove('drag')
}

function onDrop(e) {
  e.currentTarget.classList.remove('drag')
  if (e.dataTransfer.files.length > 0) {
    const dt = new DataTransfer()
    for (const file of e.dataTransfer.files) {
      dt.items.add(file)
    }
    if (workInputRef.value) {
      workInputRef.value.files = dt.files
      handleWorkUpload()
    }
  }
}

function deleteWork(workId) {
  deleteTargetId.value = workId
  showDeleteConfirm.value = true
}

async function confirmDeleteWork() {
  const workId = deleteTargetId.value
  showDeleteConfirm.value = false
  deleteTargetId.value = null
  if (!workId) return
  try {
    const response = await api.post(`/profile/works/${workId}`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '删除失败')
    }
    showToast('作品删除成功', 'success')
    await loadMyProfile()
  } catch (error) {
    showToast('删除作品失败: ' + error.message, 'error')
  }
}

// ==================== 密码 ====================

async function handleChangePassword() {
  passwordError.value = ''
  if (!passwordFormValid.value) {
    passwordError.value = '请正确填写所有密码字段'
    return
  }
  try {
    const response = await api.post('/users/changePassword', {
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword
    })
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '修改失败')
    }
    showToast('密码修改成功', 'success')
    showPasswordModal.value = false
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirmPassword = ''
  } catch (error) {
    passwordError.value = error.message || '修改密码失败'
  }
}

// ==================== 生命周期 ====================

watch(() => profileData.gender, (val) => {
  formData.gender = val
})

watch(profileTargetUser, (newUser) => {
  if (newUser) {
    loadUserProfile(newUser)
    profileTargetUser.value = null
  }
}, { immediate: true })

onMounted(() => {
  loadMyProfile()
})
</script>

<style scoped>
.pf-page {
  position: relative;
  flex: 1;
  min-height: 0;
  height: 100%;
  overflow: hidden;
  background: linear-gradient(160deg, #f4f8ff 0%, #eef4ff 45%, #f8fbff 100%);
}

/* 背景光斑：玻璃卡片的 blur 需要有东西可透 */
.pf-aura {
  position: absolute;
  border-radius: 50%;
  filter: blur(70px);
  pointer-events: none;
}

.pf-aura-a {
  width: 460px;
  height: 460px;
  top: -140px;
  left: 8%;
  background: rgba(96, 165, 250, 0.35);
}

.pf-aura-b {
  width: 380px;
  height: 380px;
  bottom: -120px;
  right: 6%;
  background: rgba(147, 197, 253, 0.32);
}

.pf-aura-c {
  width: 300px;
  height: 300px;
  top: 40%;
  right: 22%;
  background: rgba(224, 231, 255, 0.55);
}

.pf-scroll {
  position: relative;
  height: 100%;
  overflow-y: auto;
  /* 给浮动底栏留出空间，避免最后一张作品被挡住 */
  padding: 34px 28px 118px;
  box-sizing: border-box;
}

.pf-shell {
  width: 100%;
  max-width: 880px;
  margin: 0 auto;
}

.pf-back {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  padding: 8px 16px;
  font-size: 13px;
  font-weight: 600;
  color: #1e40af;
  background: rgba(255, 255, 255, 0.7);
  border: 1px solid rgba(255, 255, 255, 0.9);
  border-radius: 999px;
  backdrop-filter: blur(14px);
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.1);
  cursor: pointer;
  transition: background 0.18s, transform 0.18s;
}

.pf-back:hover {
  background: rgba(255, 255, 255, 0.92);
  transform: translateX(-2px);
}

/* 主卡片 */
.pf-card {
  position: relative;
  overflow: hidden;
  border-radius: 26px;
  background: rgba(255, 255, 255, 0.66);
  border: 1px solid rgba(255, 255, 255, 0.85);
  backdrop-filter: blur(22px) saturate(170%);
  -webkit-backdrop-filter: blur(22px) saturate(170%);
  box-shadow:
    0 24px 70px rgba(37, 99, 235, 0.12),
    0 2px 10px rgba(15, 23, 42, 0.04),
    inset 0 1px 0 rgba(255, 255, 255, 0.8);
}

.pf-cover {
  position: relative;
  height: 150px;
  background: linear-gradient(120deg, #dbeafe 0%, #eff6ff 35%, #ffffff 65%, #e0ecff 100%);
  overflow: hidden;
}

.pf-cover-glow {
  position: absolute;
  width: 340px;
  height: 340px;
  top: -190px;
  left: 12%;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(59, 130, 246, 0.38), transparent 68%);
}

.pf-cover-mesh {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(37, 99, 235, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(37, 99, 235, 0.05) 1px, transparent 1px);
  background-size: 26px 26px;
  mask-image: linear-gradient(to bottom, rgba(0, 0, 0, 0.55), transparent 85%);
}

.pf-main {
  position: relative;
  z-index: 1;
  padding: 0 34px 34px;
}

/* 身份区 */
.pf-identity {
  /* 封面是定位元素，这里必须一起提层，否则负 margin 上移的头像与昵称会被封面盖住 */
  position: relative;
  z-index: 2;
  display: flex;
  align-items: flex-end;
  gap: 22px;
  margin-top: -46px;
}

.pf-avatar-box {
  position: relative;
  flex-shrink: 0;
}

.pf-avatar {
  width: 108px;
  height: 108px;
  border-radius: 26px;
  object-fit: cover;
  border: 4px solid rgba(255, 255, 255, 0.95);
  background: #e2e8f0;
  box-shadow: 0 12px 30px rgba(37, 99, 235, 0.18);
}

.pf-level-badge {
  position: absolute;
  right: -6px;
  bottom: -6px;
  padding: 3px 9px;
  font-size: 11px;
  font-weight: 700;
  color: #ffffff;
  background: linear-gradient(135deg, #60a5fa, #2563eb);
  border-radius: 999px;
  border: 2px solid #ffffff;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.pf-identity-info {
  flex: 1;
  min-width: 0;
  padding-bottom: 6px;
}

.pf-name {
  margin: 0 0 4px;
  font-size: 25px;
  font-weight: 700;
  color: #0f172a;
  letter-spacing: 0.2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pf-account {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #7c8db5;
}

.pf-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 10px;
}

.pf-tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 10px;
  font-size: 12px;
  line-height: 1.6;
  color: #475569;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(203, 213, 225, 0.7);
  border-radius: 999px;
}

.pf-tag i {
  font-size: 11px;
}

.pf-tag.male {
  color: #1d4ed8;
  background: rgba(219, 234, 254, 0.75);
  border-color: rgba(147, 197, 253, 0.7);
}

.pf-tag.female {
  color: #be185d;
  background: rgba(252, 231, 243, 0.8);
  border-color: rgba(249, 168, 212, 0.7);
}

.pf-tag-title {
  font-family: inherit;
  font-weight: 600;
  cursor: pointer;
  transition: transform 0.16s;
}

.pf-tag-title:hover {
  transform: translateY(-1px);
}

.pf-tag-ban {
  color: #b91c1c;
  background: rgba(254, 226, 226, 0.85);
  border-color: rgba(252, 165, 165, 0.8);
}

/* 简介与进度 */
.pf-bio {
  margin: 22px 0 0;
  font-size: 13px;
  line-height: 1.8;
  color: #51617e;
  word-break: break-word;
}

.pf-progress {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 18px;
}

.pf-progress-track {
  flex: 1;
  height: 7px;
  background: rgba(37, 99, 235, 0.1);
  border-radius: 999px;
  overflow: hidden;
}

.pf-progress-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #93c5fd, #2563eb);
  transition: width 0.4s ease;
}

.pf-progress-text {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  color: #2563eb;
}

.pf-progress-text em {
  font-style: normal;
  font-weight: 500;
  color: #64748b;
}

/* 概览 */
.pf-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  margin-top: 24px;
}

.pf-stat {
  padding: 14px 16px;
  text-align: center;
  background: rgba(255, 255, 255, 0.62);
  border: 1px solid rgba(255, 255, 255, 0.88);
  border-radius: 16px;
  backdrop-filter: blur(10px);
}

.pf-stat b {
  display: block;
  font-size: 19px;
  font-weight: 700;
  color: #1e3a8a;
}

.pf-stat span {
  font-size: 12px;
  color: #7c8db5;
}

/* 资料项 */
.pf-info {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 18px;
  margin-top: 14px;
  padding: 18px 20px;
  background: rgba(255, 255, 255, 0.5);
  border: 1px solid rgba(255, 255, 255, 0.8);
  border-radius: 18px;
}

.pf-info-item {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  font-size: 13px;
  color: #46536d;
}

.pf-info-item i {
  width: 15px;
  color: #93a5c4;
  text-align: center;
  flex-shrink: 0;
}

.pf-info-item span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 作品 */
.pf-works {
  margin-top: 26px;
}

.pf-works-head {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 14px;
}

.pf-works-title {
  font-size: 14px;
  font-weight: 700;
  color: #1e293b;
}

.pf-works-title i {
  color: #60a5fa;
  margin-right: 5px;
}

.pf-works-count {
  padding: 1px 8px;
  font-size: 11px;
  font-weight: 600;
  color: #2563eb;
  background: rgba(37, 99, 235, 0.1);
  border-radius: 999px;
}

.pf-works-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(132px, 1fr));
  gap: 12px;
}

.pf-work {
  position: relative;
  aspect-ratio: 1;
  border-radius: 16px;
  overflow: hidden;
  background: rgba(255, 255, 255, 0.6);
  border: 1px solid rgba(255, 255, 255, 0.9);
  box-shadow: 0 6px 18px rgba(37, 99, 235, 0.08);
}

.pf-work img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.pf-work-del {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  font-size: 12px;
  color: #ffffff;
  background: rgba(15, 23, 42, 0.55);
  border: none;
  border-radius: 9px;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.18s, background 0.18s;
}

.pf-work:hover .pf-work-del {
  opacity: 1;
}

.pf-work-del:hover {
  background: #dc2626;
}

.pf-works-empty {
  padding: 34px 0;
  text-align: center;
  color: #9aa9c4;
  background: rgba(255, 255, 255, 0.45);
  border: 1px dashed rgba(147, 197, 253, 0.6);
  border-radius: 18px;
}

.pf-works-empty i {
  font-size: 26px;
  margin-bottom: 8px;
  color: #bfdbfe;
}

.pf-works-empty p {
  margin: 0;
  font-size: 12.5px;
}

.pf-upload {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 12px;
  padding: 13px;
  font-size: 13px;
  font-weight: 600;
  color: #2563eb;
  background: rgba(255, 255, 255, 0.55);
  border: 1px dashed rgba(96, 165, 250, 0.65);
  border-radius: 16px;
  cursor: pointer;
  transition: background 0.18s, border-color 0.18s;
}

.pf-upload:hover,
.pf-upload.drag {
  background: rgba(219, 234, 254, 0.6);
  border-color: #3b82f6;
}

.pf-upload.pf-uploading {
  cursor: progress;
  color: #64748b;
}

/* 浮动底栏：相对页面定位，居中于内容区；页面内部滚动时不随内容移动 */
.pf-dock {
  position: absolute;
  left: 50%;
  bottom: 26px;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 7px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.95);
  backdrop-filter: blur(22px) saturate(180%);
  -webkit-backdrop-filter: blur(22px) saturate(180%);
  box-shadow:
    0 16px 44px rgba(37, 99, 235, 0.18),
    0 2px 8px rgba(15, 23, 42, 0.06);
  z-index: 40;
}

.pf-dock button {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 9px 16px;
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  color: #334b73;
  background: transparent;
  border: none;
  border-radius: 999px;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.16s, color 0.16s;
}

.pf-dock button:hover {
  color: #1d4ed8;
  background: rgba(37, 99, 235, 0.09);
}

.pf-dock .pf-dock-primary {
  color: #ffffff;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  box-shadow: 0 8px 20px rgba(37, 99, 235, 0.32);
}

.pf-dock .pf-dock-primary:hover {
  color: #ffffff;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
}

.pf-dock-sep {
  width: 1px;
  height: 18px;
  background: rgba(148, 163, 184, 0.35);
}

/* 弹窗 */
.pf-mask {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgba(15, 23, 42, 0);
  pointer-events: none;
  transition: background 0.22s;
}

.pf-mask.open {
  background: rgba(15, 23, 42, 0.34);
  pointer-events: auto;
}

.pf-dialog {
  width: 440px;
  max-width: 100%;
  max-height: calc(100vh - 80px);
  display: flex;
  flex-direction: column;
  background: rgba(255, 255, 255, 0.9);
  border: 1px solid rgba(255, 255, 255, 0.95);
  border-radius: 22px;
  backdrop-filter: blur(26px) saturate(180%);
  box-shadow: 0 30px 70px rgba(15, 23, 42, 0.22);
  opacity: 0;
  transform: translateY(12px) scale(0.98);
  transition: opacity 0.2s, transform 0.2s;
}

.pf-mask.open .pf-dialog {
  opacity: 1;
  transform: translateY(0) scale(1);
}

.pf-dialog-form {
  width: 520px;
}

.pf-dialog-wide {
  width: 620px;
}

.pf-dialog-sm {
  width: 380px;
}

.pf-dialog-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 22px 14px;
  border-bottom: 1px solid rgba(226, 232, 240, 0.8);
}

.pf-dialog-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
  color: #1e293b;
  display: flex;
  align-items: center;
  gap: 8px;
}

.pf-dialog-head h3 i {
  color: #3b82f6;
}

.pf-dialog-close {
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  color: #94a3b8;
  background: transparent;
  border: none;
  border-radius: 8px;
  cursor: pointer;
}

.pf-dialog-close:hover {
  color: #475569;
  background: rgba(148, 163, 184, 0.16);
}

.pf-dialog-body {
  padding: 18px 22px;
  overflow-y: auto;
}

.pf-dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 14px 22px 18px;
  border-top: 1px solid rgba(226, 232, 240, 0.8);
}

/* 表单 */
.pf-field {
  margin-bottom: 14px;
}

.pf-field label {
  display: block;
  margin-bottom: 6px;
  font-size: 12.5px;
  font-weight: 600;
  color: #4a5a78;
}

.pf-field input,
.pf-field select,
.pf-field textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 9px 12px;
  font-size: 13px;
  color: #1e293b;
  background: rgba(255, 255, 255, 0.9);
  border: 1px solid #dbe3ef;
  border-radius: 10px;
  outline: none;
  transition: border-color 0.16s, box-shadow 0.16s;
}

.pf-field input:focus,
.pf-field select:focus,
.pf-field textarea:focus {
  border-color: #60a5fa;
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12);
}

.pf-field textarea {
  min-height: 78px;
  resize: vertical;
  font-family: inherit;
}

.pf-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.pf-hint {
  margin-top: 5px;
  font-size: 11.5px;
  color: #9aa9c4;
}

.pf-error {
  margin-top: 5px;
  font-size: 12px;
  color: #dc2626;
}

.pf-pwd-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin-top: 8px;
}

.pf-pwd-checks span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
}

.pf-pwd-checks span.pass {
  color: #16a34a;
}

.pf-pwd-checks span.fail {
  color: #cbd5e1;
}

.pf-strength {
  margin-top: 8px;
  font-size: 12px;
  font-weight: 600;
}

.pf-strength.weak {
  color: #dc2626;
}

.pf-strength.medium {
  color: #d97706;
}

.pf-strength.strong {
  color: #16a34a;
}

.pf-confirm-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #52627e;
}

/* 按钮 */
.pf-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 9px 18px;
  font-size: 13px;
  font-weight: 600;
  border-radius: 10px;
  border: 1px solid transparent;
  cursor: pointer;
  transition: background 0.16s, opacity 0.16s;
}

.pf-btn.primary {
  color: #ffffff;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  box-shadow: 0 8px 18px rgba(37, 99, 235, 0.24);
}

.pf-btn.primary:hover:not(:disabled) {
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
}

.pf-btn.primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
  box-shadow: none;
}

.pf-btn.ghost {
  color: #4a5a78;
  background: rgba(255, 255, 255, 0.9);
  border-color: #dbe3ef;
}

.pf-btn.ghost:hover {
  background: #f1f5fb;
}

.pf-btn.danger {
  color: #ffffff;
  background: #dc2626;
}

.pf-btn.danger:hover {
  background: #b91c1c;
}

/* 头衔一览 */
.pf-titles-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 10px;
}

.pf-title-card {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 12px 14px;
  border-radius: 14px;
  border: 1px solid color-mix(in srgb, var(--title-color) 30%, transparent);
  background: color-mix(in srgb, var(--title-color) 8%, transparent);
}

.pf-title-card.locked {
  opacity: 0.45;
}

.pf-title-card.current {
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--title-color) 45%, transparent);
}

.pf-title-lv {
  font-size: 11px;
  font-weight: 700;
  color: var(--title-color);
}

.pf-title-name {
  font-size: 13px;
  font-weight: 600;
  color: #1e293b;
}

.pf-title-state {
  font-size: 11px;
  color: #94a3b8;
}

/* 提示 */
.pf-toast {
  position: absolute;
  left: 50%;
  bottom: 96px;
  transform: translate(-50%, 10px);
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  font-size: 13px;
  color: #ffffff;
  background: rgba(15, 23, 42, 0.86);
  border-radius: 999px;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.2s, transform 0.2s;
  z-index: 80;
}

.pf-toast.show {
  opacity: 1;
  transform: translate(-50%, 0);
}

.pf-toast.success i {
  color: #4ade80;
}

.pf-toast.error i {
  color: #f87171;
}

.pf-toast.info i {
  color: #60a5fa;
}

/* 封禁 */
.pf-ban {
  position: absolute;
  top: 16px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 50;
  pointer-events: none;
}

.pf-ban span {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 16px;
  font-size: 12px;
  font-weight: 700;
  color: #b91c1c;
  background: rgba(254, 226, 226, 0.95);
  border: 1px solid rgba(252, 165, 165, 0.9);
  border-radius: 999px;
  box-shadow: 0 8px 20px rgba(220, 38, 38, 0.14);
}

@media (hover: none) {
  .pf-work-del {
    opacity: 1;
  }
}

@media (max-width: 720px) {
  .pf-scroll {
    padding: 20px 14px 110px;
  }

  .pf-main {
    padding: 0 18px 24px;
  }

  .pf-identity {
    gap: 14px;
    margin-top: -38px;
  }

  .pf-avatar {
    width: 84px;
    height: 84px;
    border-radius: 20px;
  }

  .pf-name {
    font-size: 20px;
  }

  .pf-info {
    grid-template-columns: 1fr;
  }

  .pf-dock button span {
    display: none;
  }

  .pf-dock button {
    padding: 10px 13px;
  }
}
</style>
