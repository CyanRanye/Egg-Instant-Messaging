<template>
  <div class="pr-container">
    <div class="pr-content">
      <div class="pr-stats-row">
        <div class="pr-stat-card">
          <div class="pr-stat-icon" style="background: linear-gradient(135deg, #6366f1, #8b5cf6);">
            <i class="fas fa-images"></i>
          </div>
          <div class="pr-stat-info">
            <div class="pr-stat-value">{{ works.length }}</div>
            <div class="pr-stat-desc">作品</div>
          </div>
        </div>
        <div class="pr-stat-card">
          <div class="pr-stat-icon" style="background: linear-gradient(135deg, #f59e0b, #ef4444);">
            <i class="fas fa-star"></i>
          </div>
          <div class="pr-stat-info">
            <div class="pr-stat-value">LV{{ profileData.level || 0 }}</div>
            <div class="pr-stat-desc">等级</div>
          </div>
        </div>
        <div class="pr-stat-card">
          <div class="pr-stat-icon" style="background: linear-gradient(135deg, #10b981, #06b6d4);">
            <i class="fas fa-calendar-alt"></i>
          </div>
          <div class="pr-stat-info">
            <div class="pr-stat-value">{{ joinDateShort || '--' }}</div>
            <div class="pr-stat-desc">加入时间</div>
          </div>
        </div>
      </div>

      <div class="pr-main-content">
        <div class="pr-left-column">
          <div class="pr-card pr-profile-card">
            <div class="pr-card-header">
              <div class="pr-avatar-section">
                <div class="pr-avatar-wrapper">
                  <img :src="avatarSrc" alt="头像" class="pr-avatar-img">
                  <div class="pr-avatar-overlay" @click="triggerAvatarUpload" title="更换头像">
                    <i class="fas fa-camera"></i>
                    <input type="file" ref="avatarInputRef" accept="image/*" style="display:none" @change="handleAvatarUpload">
                  </div>
                </div>
                <div class="pr-user-title">
                  <h2 class="pr-user-name">{{ profileData.nickname || profileData.username || '用户' }}</h2>
                  <div class="pr-user-account">账户号：{{ profileData.username }}</div>
                  <div class="pr-user-tags">
                    <span class="pr-tag pr-tag-gender" :class="genderTagClass">
                      <i :class="genderIconClass"></i> {{ genderDisplayText }}
                    </span>
                    <span class="pr-tag pr-tag-region" v-if="ageRegionText">
                      <i class="fas fa-map-marker-alt"></i> {{ ageRegionText }}
                    </span>
                    <span class="pr-tag pr-tag-ip-region pr-tag-clickable" v-if="profileData.titleName" :style="{ color: profileData.titleColor, borderColor: profileData.titleColor, background: profileData.titleColor + '1a' }" @click="showLevelTitlesModal = true" title="点击查看所有等级头衔">
                      <i class="fas fa-medal"></i> {{ profileData.titleName }}
                    </span>
                    <span class="pr-tag pr-tag-ip-region" v-if="profileData.ipRegion">
                      <i class="fas fa-map-marker-alt"></i> IP属地：{{ profileData.ipRegion }}
                    </span>
                  </div>
                </div>
              </div>
              <p class="pr-user-bio">{{ profileData.bio || '这个人很懒，什么都没留下...' }}</p>
              <div class="pr-level-bar" v-if="profileData.level">
                <div class="pr-level-track">
                  <div class="pr-level-fill" :style="{ width: profileData.level * 10 + '%' }"></div>
                </div>
                <span class="pr-level-label">LV{{ profileData.level }}</span>
              </div>
            </div>
          </div>

          <div class="pr-card pr-form-card">
            <h3 class="pr-section-title">
              <i class="fas fa-user-edit"></i> 编辑资料
            </h3>
            <form @submit.prevent="handleSaveProfile">
              <div class="pr-form-group">
                <label>昵称</label>
                <input
                  type="text"
                  v-model="formData.nickname"
                  maxlength="36"
                  placeholder="给自己取一个好听的名字吧~"
                >
                <div class="pr-field-hint">
                  最多 36 个字符（{{ nicknameLengthValue }}/36），不限语言；账户号注册后不可修改
                </div>
                <div class="pr-field-error" v-if="nicknameError">{{ nicknameError }}</div>
              </div>
              <div class="pr-form-row">
                <div class="pr-form-group">
                  <label>性别</label>
                  <select v-model="formData.gender">
                    <option value="SECRET">保密</option>
                    <option value="MALE">男</option>
                    <option value="FEMALE">女</option>
                  </select>
                </div>
                <div class="pr-form-group">
                  <label>年龄</label>
                  <input type="number" v-model="formData.age" min="1" max="120" placeholder="年龄">
                </div>
              </div>
              <div class="pr-form-group">
                <label>手机号</label>
                <input type="tel" v-model="formData.phone" placeholder="11位手机号码">
                <div class="pr-field-error" v-if="phoneError">{{ phoneError }}</div>
              </div>
              <div class="pr-form-group">
                <label>地区</label>
                <select v-model="formData.region">
                  <option value="">请选择省份</option>
                  <option v-for="r in regions" :key="r" :value="r">{{ r }}</option>
                </select>
              </div>
              <div class="pr-form-group">
                <label>邮箱（登录凭证）</label>
                <input type="email" v-model="formData.email" placeholder="您的邮箱地址">
                <div class="pr-field-error" v-if="emailError">{{ emailError }}</div>
              </div>
              <div class="pr-form-group">
                <label>个人简介</label>
                <textarea v-model="formData.bio" placeholder="介绍一下自己吧..."></textarea>
              </div>
              <div class="pr-form-actions">
                <button type="submit" class="pr-btn pr-btn-primary">
                  <i class="fas fa-save"></i> 保存更改
                </button>
                <button type="button" class="pr-btn pr-btn-outline" @click="showPasswordModal = true">
                  <i class="fas fa-lock"></i> 修改密码
                </button>
              </div>
              <div class="pr-form-feedback" v-if="profileMessage">
                <i class="fas fa-check-circle"></i> {{ profileMessage }}
              </div>
            </form>
          </div>
        </div>

        <div class="pr-right-column">
          <div class="pr-card pr-works-card">
            <h3 class="pr-section-title">
              <i class="fas fa-images"></i> 我的作品
            </h3>
            <div
              class="pr-upload-zone"
              :class="{ 'pr-uploading': uploading }"
              @click="triggerWorkUpload"
              @dragover.prevent="onDragOver"
              @dragleave="onDragLeave"
              @drop.prevent="onDrop"
            >
              <div class="pr-upload-icon-wrap">
                <i :class="uploading ? 'fas fa-spinner fa-spin' : 'fas fa-cloud-upload-alt'"></i>
              </div>
              <p class="pr-upload-text">
                {{ uploading ? `上传中... ${uploadFileCount}个文件` : '点击或拖拽文件到此处上传' }}
              </p>
              <input type="file" ref="workInputRef" accept="image/*,video/*" multiple style="display:none" @change="handleWorkUpload">
            </div>
            <div class="pr-works-grid" v-if="works.length > 0">
              <div v-for="work in works" :key="work.id" class="pr-work-card">
                <img :src="getWorkUrl(work.path)" alt="作品" class="pr-work-image">
                <div class="pr-work-overlay">
                  <button class="pr-work-delete" title="删除" @click.stop="deleteWork(work.id)">
                    <i class="fas fa-trash"></i>
                  </button>
                </div>
              </div>
            </div>
            <div class="pr-works-empty" v-else>
              <i class="fas fa-inbox pr-empty-icon"></i>
              <p>暂无作品，上传你的第一个作品吧</p>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div
      class="pr-toast"
      :class="{
        'pr-toast-visible': toastVisible,
        'pr-toast-success': toastType === 'success',
        'pr-toast-error': toastType === 'error',
        'pr-toast-info': toastType === 'info'
      }"
    >
      <i :class="toastIcon"></i>
      <span>{{ toastMessage }}</span>
    </div>

    <div class="pr-modal-mask" :class="{ 'pr-modal-open': showPasswordModal }" @click.self="showPasswordModal = false">
      <div class="pr-modal-dialog">
        <div class="pr-modal-header">
          <h3>修改密码</h3>
          <button class="pr-modal-close" @click="showPasswordModal = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="pr-modal-body">
          <div class="pr-form-group">
            <label>原密码</label>
            <input type="password" v-model="passwordForm.oldPassword" placeholder="请输入当前密码">
          </div>
          <div class="pr-form-group">
            <label>新密码</label>
            <input type="password" v-model="passwordForm.newPassword" placeholder="包含大小写字母和数字，至少8位">
            <div class="pr-pwd-checks">
              <div class="pr-pwd-check">
                <i :class="passwordChecks.length ? 'fas fa-check-circle pr-check-pass' : 'fas fa-times-circle pr-check-fail'"></i>
                <span>至少8个字符</span>
              </div>
              <div class="pr-pwd-check">
                <i :class="passwordChecks.uppercase ? 'fas fa-check-circle pr-check-pass' : 'fas fa-times-circle pr-check-fail'"></i>
                <span>包含大写字母</span>
              </div>
              <div class="pr-pwd-check">
                <i :class="passwordChecks.lowercase ? 'fas fa-check-circle pr-check-pass' : 'fas fa-times-circle pr-check-fail'"></i>
                <span>包含小写字母</span>
              </div>
              <div class="pr-pwd-check">
                <i :class="passwordChecks.number ? 'fas fa-check-circle pr-check-pass' : 'fas fa-times-circle pr-check-fail'"></i>
                <span>包含至少1位数字</span>
              </div>
            </div>
            <div class="pr-pwd-strength" :class="passwordStrengthClass" v-if="passwordForm.newPassword">
              {{ passwordStrengthText }}
            </div>
          </div>
          <div class="pr-form-group">
            <label>确认新密码</label>
            <input type="password" v-model="passwordForm.confirmPassword" placeholder="再次输入新密码">
            <div class="pr-pwd-check">
              <i :class="passwordChecks.match ? 'fas fa-check-circle pr-check-pass' : 'fas fa-times-circle pr-check-fail'"></i>
              <span>密码匹配</span>
            </div>
          </div>
          <div class="pr-field-error" v-if="passwordError">{{ passwordError }}</div>
        </div>
        <div class="pr-modal-footer">
          <button class="pr-btn pr-btn-outline" @click="showPasswordModal = false">取消</button>
          <button class="pr-btn pr-btn-primary" :disabled="!passwordFormValid" @click="handleChangePassword">确认修改</button>
        </div>
      </div>
    </div>

    <div class="pr-modal-mask" :class="{ 'pr-modal-open': showDeleteConfirm }" @click.self="showDeleteConfirm = false">
      <div class="pr-modal-dialog pr-modal-sm">
        <div class="pr-modal-header">
          <h3>确认删除</h3>
          <button class="pr-modal-close" @click="showDeleteConfirm = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="pr-modal-body">
          <p class="pr-confirm-text">确定要删除这个作品吗？此操作不可撤销。</p>
        </div>
        <div class="pr-modal-footer">
          <button class="pr-btn pr-btn-outline" @click="showDeleteConfirm = false">取消</button>
          <button class="pr-btn pr-btn-danger" @click="confirmDeleteWork">确定删除</button>
        </div>
      </div>
    </div>

    <div class="pr-modal-mask" :class="{ 'pr-modal-open': showUserProfile }" @click.self="closeUserProfile">
      <div class="pr-modal-dialog pr-modal-lg">
        <div class="pr-modal-header">
          <h3>
            <i class="fas fa-user"></i> {{ viewingUser.nickname || viewingUser.username || '用户资料' }}
          </h3>
          <button class="pr-modal-close" @click="closeUserProfile">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="pr-modal-body pr-user-profile-body">
          <div class="pr-up-avatar-section">
            <img :src="viewingUserAvatar" alt="头像" class="pr-up-avatar">
            <div class="pr-up-tags">
              <span class="pr-tag pr-tag-gender" :class="viewingUserGenderTag">
                <i :class="viewingUserGenderIcon"></i> {{ viewingUserGenderText }}
              </span>
              <span class="pr-tag pr-tag-region" v-if="viewingUserAgeRegion">
                <i class="fas fa-map-marker-alt"></i> {{ viewingUserAgeRegion }}
              </span>
              <span class="pr-title-badge pr-title-badge-up pr-tag-clickable" v-if="viewingUser.titleName" :style="{ color: viewingUser.titleColor, borderColor: viewingUser.titleColor, background: viewingUser.titleColor + '1a' }" @click="showLevelTitlesModal = true" title="点击查看所有等级头衔">
                <i class="fas fa-medal"></i> {{ viewingUser.titleName }}
              </span>
              <span class="pr-tag pr-tag-level" v-if="viewingUser.level">
                <i class="fas fa-star"></i> LV{{ viewingUser.level }}
              </span>
              <span class="pr-tag pr-tag-ip-region" v-if="viewingUser.ipRegion">
                <i class="fas fa-network-wired"></i> IP属地：{{ viewingUser.ipRegion }}
              </span>
            </div>
          </div>
          <p class="pr-up-bio">{{ viewingUser.bio || '这个人很懒，什么都没留下...' }}</p>
          <div class="pr-up-level" v-if="viewingUser.level">
            <div class="pr-level-track">
              <div class="pr-level-fill" :style="{ width: viewingUser.level * 10 + '%' }"></div>
            </div>
            <span class="pr-level-label">LV{{ viewingUser.level }}</span>
          </div>
          <div class="pr-up-details">
            <div class="pr-up-detail-item" v-if="viewingUser.phone">
              <i class="fas fa-phone"></i>
              <span>{{ viewingUser.phone }}</span>
            </div>
            <div class="pr-up-detail-item" v-if="viewingUser.email">
              <i class="fas fa-envelope"></i>
              <span>{{ viewingUser.email }}</span>
            </div>
            <div class="pr-up-detail-item" v-if="viewingUserJoinDate">
              <i class="fas fa-calendar-alt"></i>
              <span>{{ viewingUserJoinDate }}</span>
            </div>
          </div>
          <div class="pr-up-works" v-if="viewingUserWorks.length > 0">
            <h4 class="pr-up-works-title">
              <i class="fas fa-images"></i> 作品 ({{ viewingUserWorks.length }})
            </h4>
            <div class="pr-up-works-grid">
              <div v-for="work in viewingUserWorks" :key="work.id" class="pr-up-work-item">
                <img :src="getWorkUrl(work.path)" alt="作品" class="pr-up-work-img">
              </div>
            </div>
          </div>
          <div class="pr-up-works-empty" v-else>
            <i class="fas fa-inbox"></i>
            <p>暂无作品</p>
          </div>
          <div class="pr-up-ban" v-if="viewingUserBanned">
            <i class="fas fa-ban"></i> 该账号已封禁
          </div>
        </div>
      </div>
    </div>

    <div class="pr-modal-mask" :class="{ 'pr-modal-open': showLevelTitlesModal }" @click.self="showLevelTitlesModal = false">
      <div class="pr-modal-dialog pr-modal-lg">
        <div class="pr-modal-header">
          <h3>
            <i class="fas fa-trophy"></i> 等级头衔一览
          </h3>
          <button class="pr-modal-close" @click="showLevelTitlesModal = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="pr-modal-body pr-level-titles-body">
          <div class="pr-level-titles-grid">
            <div
              v-for="title in LEVEL_TITLES"
              :key="title.level"
              class="pr-level-title-card"
              :class="{ 'pr-level-title-current': profileData.level === title.level }"
              :style="{ borderColor: title.color }"
            >
              <div class="pr-level-title-badge" :style="{ background: title.color }">
                <span class="pr-level-title-lv">LV{{ title.level }}</span>
              </div>
              <div class="pr-level-title-info">
                <span class="pr-level-title-name" :style="{ color: title.color }">{{ title.name }}</span>
                <span class="pr-level-title-status" v-if="profileData.level === title.level">当前等级</span>
                <span class="pr-level-title-status pr-level-title-locked" v-else-if="profileData.level < title.level">未解锁</span>
                <span class="pr-level-title-status pr-level-title-unlocked" v-else>已解锁</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="pr-ban-bar" v-if="isBanned">
      <div class="pr-ban-stripe">
        <span class="pr-ban-label">该账号已封禁</span>
        <span class="pr-ban-seal">封</span>
      </div>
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

let xssAttempts = 0
const MAX_XSS_ATTEMPTS = 3
const INSULTS = ['请不要XSS攻击，当前脚本已失效']

const regions = [
  '北京市', '天津市', '河北省', '山西省', '内蒙古自治区', '辽宁省', '吉林省', '黑龙江省',
  '上海市', '江苏省', '浙江省', '安徽省', '福建省', '江西省', '山东省', '河南省',
  '湖北省', '湖南省', '广东省', '广西壮族自治区', '海南省', '重庆市', '四川省',
  '贵州省', '云南省', '西藏自治区', '陕西省', '甘肃省', '青海省', '宁夏回族自治区',
  '新疆维吾尔自治区', '台湾省', '香港特别行政区', '澳门特别行政区', '海外'
]

const avatarInputRef = ref(null)
const workInputRef = ref(null)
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
const works = ref([])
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
/** 昵称已用字符数（按 Unicode 码点，emoji 算 1 个，与服务端一致） */
const nicknameLengthValue = computed(() => Array.from(String(formData.nickname || '')).length)
const searchKeyword = ref('')
const profileTargetUser = inject('profileTargetUser', null)
const avatarSrc = ref('default_avatar.png')
const isBanned = ref(false)
const uploading = ref(false)
const uploadFileCount = ref(0)
const toastVisible = ref(false)
const toastMessage = ref('')
const toastType = ref('success')
const phoneError = ref('')
const emailError = ref('')
const profileMessage = ref('')
const showPasswordModal = ref(false)
const passwordError = ref('')
const showDeleteConfirm = ref(false)
const deleteTargetId = ref(null)

const showLevelTitlesModal = ref(false)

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

const showUserProfile = ref(false)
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
const viewingUserWorks = ref([])
const viewingUserBanned = ref(false)

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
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
  if (strength <= 2) return 'pr-strength-weak'
  if (strength <= 4) return 'pr-strength-medium'
  return 'pr-strength-strong'
})

const passwordFormValid = computed(() => {
  const c = passwordChecks.value
  return c.length && c.uppercase && c.lowercase && c.number && c.match
    && passwordForm.oldPassword.trim() !== ''
})

const genderDisplayText = computed(() => {
  switch (profileData.gender) {
    case 'MALE': return '男'
    case 'FEMALE': return '女'
    default: return '保密'
  }
})

const genderIconClass = computed(() => {
  switch (profileData.gender) {
    case 'MALE': return 'fas fa-mars'
    case 'FEMALE': return 'fas fa-venus'
    default: return 'fas fa-user-secret'
  }
})

const genderTagClass = computed(() => {
  switch (profileData.gender) {
    case 'MALE': return 'pr-tag-male'
    case 'FEMALE': return 'pr-tag-female'
    default: return 'pr-tag-secret'
  }
})

const ageRegionText = computed(() => {
  const parts = []
  if (profileData.age) parts.push(`${profileData.age}岁`)
  if (profileData.region) parts.push(profileData.region)
  return parts.join(' · ') || null
})

const joinDateShort = computed(() => {
  if (!profileData.joinDate) return null
  const d = new Date(profileData.joinDate)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
})

const toastIcon = computed(() => {
  switch (toastType.value) {
    case 'success': return 'fas fa-check-circle'
    case 'error': return 'fas fa-times-circle'
    case 'info': return 'fas fa-info-circle'
    default: return 'fas fa-check-circle'
  }
})

const viewingUserAvatar = computed(() => {
  if (viewingUser.avatar) {
    return `${API_BASE_URL.value}/uploads/${viewingUser.avatar}`
  }
  return 'default_avatar.png'
})

const viewingUserGenderText = computed(() => {
  switch (viewingUser.gender) {
    case 'MALE': return '男'
    case 'FEMALE': return '女'
    default: return '保密'
  }
})

const viewingUserGenderIcon = computed(() => {
  switch (viewingUser.gender) {
    case 'MALE': return 'fas fa-mars'
    case 'FEMALE': return 'fas fa-venus'
    default: return 'fas fa-user-secret'
  }
})

const viewingUserGenderTag = computed(() => {
  switch (viewingUser.gender) {
    case 'MALE': return 'pr-tag-male'
    case 'FEMALE': return 'pr-tag-female'
    default: return 'pr-tag-secret'
  }
})

const viewingUserAgeRegion = computed(() => {
  const parts = []
  if (viewingUser.age) parts.push(`${viewingUser.age}岁`)
  if (viewingUser.region) parts.push(viewingUser.region)
  return parts.join(' · ') || null
})

const viewingUserJoinDate = computed(() => {
  if (!viewingUser.joinDate) return null
  const d = new Date(viewingUser.joinDate)
  return `加入于 ${d.getFullYear()}年${d.getMonth() + 1}月`
})

function isPotentialXSS(input) {
  if (!input || input.trim() === '') return false
  const suspiciousPatterns = [
    /<script/i, /javascript:/i, /onerror=/i, /onload=/i, /eval\(/i,
    /document\./i, /window\./i, /alert\(/i, /prompt\(/i, /confirm\(/i,
    /<iframe/i, /<object/i, /<embed/i, /data:/i, /vbscript:/i
  ]
  for (const pattern of suspiciousPatterns) {
    if (pattern.test(input)) {
      return true
    }
  }
  return false
}

function handleXSSAttack() {
  xssAttempts++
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

  if (data.avatar) {
    avatarSrc.value = `${API_BASE_URL.value}/uploads/${data.avatar}`
  } else {
    avatarSrc.value = 'default_avatar.png'
  }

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

async function searchUser() {
  const keyword = searchKeyword.value.trim()
  if (!keyword) {
    showToast('请输入要搜索的账户号', 'error')
    return
  }
  if (isPotentialXSS(keyword)) {
    handleXSSAttack()
    return
  }
  try {
    const response = await api.get(`/users/search/${encodeURIComponent(keyword)}`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '搜索失败')
    }
    const data = await response.json()
    if (data.message === '用户不存在') {
      showToast('用户不存在', 'error')
    } else {
      viewingUser.username = data.user.username || ''
      viewingUser.nickname = data.user.nickname || data.user.username || '用户'
      viewingUser.avatar = data.user.avatar || ''
      viewingUser.gender = data.user.gender || 'SECRET'
      viewingUser.age = data.user.age || null
      viewingUser.region = data.user.region || ''
      viewingUser.ipRegion = data.user.ipRegion || ''
      viewingUser.phone = data.user.phone || ''
      viewingUser.email = data.user.email || ''
      viewingUser.bio = data.user.bio || ''
      viewingUser.level = data.user.level || null
      viewingUser.titleName = data.user.titleName || ''
      viewingUser.titleColor = data.user.titleColor || '#43A047'
      viewingUser.joinDate = data.user.joinDate || null
      viewingUserWorks.value = data.user.works || []
      showUserProfile.value = true
      searchKeyword.value = ''
      await checkViewingUserBanStatus(data.user.username)
    }
  } catch (error) {
    showToast('搜索失败: ' + error.message, 'error')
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

function closeUserProfile() {
  showUserProfile.value = false
  viewingUserWorks.value = []
  viewingUserBanned.value = false
}

async function handleSaveProfile() {
  phoneError.value = ''
  emailError.value = ''
  nicknameError.value = ''
  profileMessage.value = ''

  const nickname = String(formData.nickname || '').trim()
  if (!nickname) {
    nicknameError.value = '昵称不能为空'
    return
  }
  if (Array.from(nickname).length > 36) {
    nicknameError.value = '昵称最多 36 个字符'
    return
  }

  const phone = formData.phone.trim()
  if (phone && !/^1[3-9]\d{9}$/.test(phone)) {
    phoneError.value = '请输入有效的手机号码'
    return
  }
  const email = formData.email.trim()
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
    age: formData.age ? parseInt(formData.age) : null,
    region: formData.region,
    bio: formData.bio,
    gender: formData.gender,
    phone: phone || null,
    email: email || null
  }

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
    profileMessage.value = data.message || '资料更新成功'
    setTimeout(() => { profileMessage.value = '' }, 3000)
    showToast(data.message || '资料更新成功', 'success')
    // 昵称改了要立刻反映到全局展示名（侧边栏、聊天页读的是 store）
    userStore.setNickname(nickname)
    await loadMyProfile()
  } catch (error) {
    showToast(error.message, 'error')
  }
}

function triggerAvatarUpload() {
  avatarInputRef.value?.click()
}

async function handleAvatarUpload() {
  const file = avatarInputRef.value?.files?.[0]
  if (!file) return
  const formDataUpload = new FormData()
  formDataUpload.append('file', file)
  try {
    const response = await api.post('/profile/avatar', formDataUpload)
    if (!response.ok) throw new Error('上传失败')
    const data = await response.json()
    if (data.avatar) {
      avatarSrc.value = `${API_BASE_URL.value}/uploads/${data.avatar}`
      showToast('头像上传成功', 'success')
    }
  } catch (error) {
    showToast('上传头像失败: ' + error.message, 'error')
  }
}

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
    const uploadPromises = Array.from(files).map(file => {
      const formDataUpload = new FormData()
      formDataUpload.append('file', file)
      return api.post('/profile/works', formDataUpload)
    })
    await Promise.all(uploadPromises)
    showToast(`成功上传 ${files.length} 个作品`, 'success')
    await loadMyProfile()
  } catch (error) {
    showToast('部分作品上传失败', 'error')
  } finally {
    uploading.value = false
    uploadFileCount.value = 0
  }
}

function onDragOver(e) {
  e.target.style.borderColor = '#818cf8'
  e.target.style.backgroundColor = 'rgba(99, 102, 241, 0.04)'
}

function onDragLeave(e) {
  e.target.style.borderColor = '#e2e8f0'
  e.target.style.backgroundColor = '#fafbfc'
}

function onDrop(e) {
  e.target.style.borderColor = '#e2e8f0'
  e.target.style.backgroundColor = '#fafbfc'
  if (e.dataTransfer.files.length > 0) {
    const dt = new DataTransfer()
    for (const file of e.dataTransfer.files) {
      dt.items.add(file)
    }
    workInputRef.value.files = dt.files
    handleWorkUpload()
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

watch(() => profileData.gender, (val) => {
  formData.gender = val
})

watch(profileTargetUser, (newUser) => {
  if (newUser) {
    searchKeyword.value = newUser
    searchUser()
    profileTargetUser.value = null
  }
}, { immediate: true })

onMounted(() => {
  loadMyProfile()
})
</script>

<style scoped>
@import '../css/Profile.css';
</style>