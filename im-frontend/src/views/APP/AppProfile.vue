<template>
  <div class="ap-profile">
    <!-- 顶部栏 -->
    <header class="ap-profile-head">
      <button class="ap-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <span class="ap-profile-title">个人中心</span>
    </header>

    <div class="ap-profile-body">
      <!-- 个人卡片 -->
      <div class="ap-card ap-card-profile">
        <div class="ap-user">
          <div class="ap-avatar" @click="triggerAvatarUpload">
            <img v-if="avatarSrc" :src="avatarSrc" alt="头像" />
            <span v-else>{{ (profileData.username || '我').charAt(0).toUpperCase() }}</span>
            <span class="ap-avatar-cam"><i class="fas fa-camera"></i></span>
            <input
              ref="avatarInputRef"
              type="file"
              accept="image/*"
              style="display: none"
              @change="handleAvatarUpload"
            />
          </div>
          <div class="ap-user-info">
            <div class="ap-user-name">{{ profileData.username || '用户' }}</div>
            <div class="ap-user-tags">
              <span class="ap-tag" :class="genderTagClass">
                <i :class="genderIconClass"></i> {{ genderDisplayText }}
              </span>
              <span v-if="ageRegionText" class="ap-tag ap-tag-region">
                <i class="fas fa-map-marker-alt"></i> {{ ageRegionText }}
              </span>
              <span
                v-if="profileData.titleName"
                class="ap-tag ap-tag-title"
                :style="{ color: profileData.titleColor, borderColor: profileData.titleColor, background: profileData.titleColor + '1a' }"
              >
                <i class="fas fa-medal"></i> {{ profileData.titleName }}
              </span>
              <span v-if="profileData.ipRegion" class="ap-tag ap-tag-region">
                <i class="fas fa-network-wired"></i> IP：{{ profileData.ipRegion }}
              </span>
            </div>
            <div v-if="profileData.level" class="ap-level">
              <div class="ap-level-track">
                <div class="ap-level-fill" :style="{ width: Math.min(profileData.level * 10, 100) + '%' }"></div>
              </div>
              <span class="ap-level-label">LV{{ profileData.level }}</span>
            </div>
          </div>
        </div>
        <p class="ap-bio">{{ profileData.bio || '这个人很懒，什么都没留下...' }}</p>
      </div>

      <!-- 编辑资料 -->
      <div class="ap-card">
        <h3 class="ap-section"><i class="fas fa-user-edit"></i> 编辑资料</h3>
        <form @submit.prevent="handleSaveProfile">
          <div class="ap-form-row">
            <div class="ap-form-group">
              <label>性别</label>
              <select v-model="formData.gender">
                <option value="SECRET">保密</option>
                <option value="MALE">男</option>
                <option value="FEMALE">女</option>
              </select>
            </div>
            <div class="ap-form-group">
              <label>年龄</label>
              <input type="number" v-model="formData.age" min="1" max="120" placeholder="年龄" />
            </div>
          </div>
          <div class="ap-form-group">
            <label>手机号</label>
            <input type="tel" v-model="formData.phone" placeholder="11位手机号码" />
            <div v-if="phoneError" class="ap-field-error">{{ phoneError }}</div>
          </div>
          <div class="ap-form-group">
            <label>地区</label>
            <select v-model="formData.region">
              <option value="">请选择省份</option>
              <option v-for="r in regions" :key="r" :value="r">{{ r }}</option>
            </select>
          </div>
          <div class="ap-form-group">
            <label>邮箱（登录凭证）</label>
            <input type="email" v-model="formData.email" placeholder="您的邮箱地址" />
            <div v-if="emailError" class="ap-field-error">{{ emailError }}</div>
          </div>
          <div class="ap-form-group">
            <label>个人简介</label>
            <textarea v-model="formData.bio" placeholder="介绍一下自己吧..." rows="3"></textarea>
          </div>
          <div class="ap-form-actions">
            <button type="submit" class="ap-btn ap-btn-primary">
              <i class="fas fa-save"></i> 保存更改
            </button>
            <button type="button" class="ap-btn ap-btn-outline" @click="$emit('change-pwd')">
              <i class="fas fa-lock"></i> 修改密码
            </button>
          </div>
          <div v-if="profileMessage" class="ap-form-feedback">
            <i class="fas fa-check-circle"></i> {{ profileMessage }}
          </div>
        </form>
      </div>

      <!-- 我的作品 -->
      <div class="ap-card">
        <h3 class="ap-section"><i class="fas fa-images"></i> 我的作品</h3>
        <div
          class="ap-upload-zone"
          :class="{ 'ap-uploading': uploading }"
          @click="triggerWorkUpload"
        >
          <i :class="uploading ? 'fas fa-spinner fa-spin' : 'fas fa-cloud-upload-alt'"></i>
          <p>{{ uploading ? `上传中... ${uploadFileCount}个文件` : '点击上传图片/视频' }}</p>
          <input
            ref="workInputRef"
            type="file"
            accept="image/*,video/*"
            multiple
            style="display: none"
            @change="handleWorkUpload"
          />
        </div>
        <div v-if="works.length" class="ap-works-grid">
          <div v-for="work in works" :key="work.id" class="ap-work-card">
            <img :src="getWorkUrl(work.path)" alt="作品" />
            <div class="ap-work-overlay">
              <button @click.stop="deleteWork(work.id)" title="删除">
                <i class="fas fa-trash"></i>
              </button>
            </div>
          </div>
        </div>
        <div v-else class="ap-works-empty">
          <i class="fas fa-inbox"></i>
          <p>暂无作品，上传你的第一个作品吧</p>
        </div>
      </div>
    </div>

    <!-- 提示条 -->
    <transition name="ap-toast">
      <div v-if="toastVisible" class="ap-toast" :class="'ap-toast-' + toastType">
        <i :class="toastIcon"></i>
        <span>{{ toastMessage }}</span>
      </div>
    </transition>

    <!-- 删除作品确认 -->
    <transition name="ap-mask">
      <div v-if="showDeleteConfirm" class="ap-mask" @click.self="showDeleteConfirm = false">
        <div class="ap-dialog">
          <div class="ap-dialog-head">
            <h3>确认删除</h3>
            <button class="ap-dialog-close" @click="showDeleteConfirm = false">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="ap-dialog-body">
            <p class="ap-confirm-text">确定要删除这个作品吗？此操作不可撤销。</p>
          </div>
          <div class="ap-dialog-foot">
            <button class="ap-btn ap-btn-outline" @click="showDeleteConfirm = false">取消</button>
            <button class="ap-btn ap-btn-danger" @click="confirmDeleteWork">确定删除</button>
          </div>
        </div>
      </div>
    </transition>

    <div v-if="isBanned" class="ap-ban-bar"><span>该账号已封禁</span></div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { api } from '@/js/common/api-client.js'
import { avatarUrl, assetUrl } from '@/js/common/app-asset.js'

const regions = [
  '北京市', '天津市', '河北省', '山西省', '内蒙古自治区', '辽宁省', '吉林省', '黑龙江省',
  '上海市', '江苏省', '浙江省', '安徽省', '福建省', '江西省', '山东省', '河南省',
  '湖北省', '湖南省', '广东省', '广西壮族自治区', '海南省', '重庆市', '四川省',
  '贵州省', '云南省', '西藏自治区', '陕西省', '甘肃省', '青海省', '宁夏回族自治区',
  '新疆维吾尔自治区', '台湾省', '香港特别行政区', '澳门特别行政区', '海外'
]

let xssAttempts = 0
const INSULTS = ['请不要XSS攻击，当前脚本已失效']

const avatarInputRef = ref(null)
const workInputRef = ref(null)

const profileData = reactive({
  username: '',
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
  gender: 'SECRET',
  age: null,
  phone: '',
  region: '',
  email: '',
  bio: ''
})
const avatarSrc = ref('')
const isBanned = ref(false)
const uploading = ref(false)
const uploadFileCount = ref(0)
const toastVisible = ref(false)
const toastMessage = ref('')
const toastType = ref('success')
const phoneError = ref('')
const emailError = ref('')
const profileMessage = ref('')
const showDeleteConfirm = ref(false)
const deleteTargetId = ref(null)

const genderDisplayText = computed(() =>
  ({ MALE: '男', FEMALE: '女' }[profileData.gender] || '保密')
)
const genderIconClass = computed(() =>
  ({ MALE: 'fas fa-mars', FEMALE: 'fas fa-venus' }[profileData.gender] || 'fas fa-user-secret')
)
const genderTagClass = computed(() =>
  ({ MALE: 'ap-tag-male', FEMALE: 'ap-tag-female' }[profileData.gender] || 'ap-tag-secret')
)
const ageRegionText = computed(() => {
  const parts = []
  if (profileData.age) parts.push(`${profileData.age}岁`)
  if (profileData.region) parts.push(profileData.region)
  return parts.join(' · ') || null
})
const toastIcon = computed(() =>
  ({ success: 'fas fa-check-circle', error: 'fas fa-times-circle', info: 'fas fa-info-circle' }[toastType.value] || 'fas fa-check-circle')
)

function showToast(message, type = 'success') {
  toastMessage.value = message
  toastType.value = type
  toastVisible.value = true
  setTimeout(() => { toastVisible.value = false }, 3000)
}

function isPotentialXSS(input) {
  if (!input || input.trim() === '') return false
  const patterns = [
    /<script/i, /javascript:/i, /onerror=/i, /onload=/i, /eval\(/i,
    /document\./i, /window\./i, /alert\(/i, /prompt\(/i, /confirm\(/i,
    /<iframe/i, /<object/i, /<embed/i, /data:/i, /vbscript:/i
  ]
  return patterns.some((p) => p.test(input))
}

function getWorkUrl(path) {
  if (!path) return ''
  if (/^(https?:)?\/\//i.test(path) || path.startsWith('data:')) return path
  return assetUrl(`uploads/${path.replace(/^\/+/, '')}`)
}

function syncFormFromProfile() {
  formData.gender = profileData.gender || 'SECRET'
  formData.age = profileData.age || null
  formData.phone = profileData.phone || ''
  formData.region = profileData.region || ''
  formData.email = profileData.email || ''
  formData.bio = profileData.bio || ''
}

function updateProfileUIData(data) {
  profileData.username = data.username || '用户'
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
  avatarSrc.value = avatarUrl(data.avatar)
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
  if (!username) { isBanned.value = false; return }
  try {
    const response = await api.post('/users/check-ban', { credential: username })
    if (!response.ok) throw new Error('检查封禁状态失败')
    const result = await response.json()
    isBanned.value = result.isBanned
  } catch (error) { isBanned.value = false }
}

/* ---- 头像 ---- */
function triggerAvatarUpload() { avatarInputRef.value?.click() }

async function handleAvatarUpload() {
  const file = avatarInputRef.value?.files?.[0]
  if (!file) return
  const fd = new FormData()
  fd.append('file', file)
  try {
    const response = await api.post('/profile/avatar', fd)
    if (!response.ok) throw new Error('上传失败')
    const data = await response.json()
    if (data.avatar) {
      avatarSrc.value = avatarUrl(data.avatar)
      showToast('头像上传成功', 'success')
    }
  } catch (error) {
    showToast('上传头像失败: ' + error.message, 'error')
  }
}

/* ---- 保存资料 ---- */
async function handleSaveProfile() {
  phoneError.value = ''
  emailError.value = ''
  profileMessage.value = ''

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
  if ([formData.bio, formData.region, phone, email].some(isPotentialXSS)) {
    xssAttempts++
    showToast(INSULTS[Math.floor(Math.random() * INSULTS.length)], 'error')
    return
  }

  const updates = {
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
      if (err.message && err.message.includes('邮箱')) { emailError.value = err.message; return }
      throw new Error(err.message || '更新失败')
    }
    const data = await response.json()
    profileMessage.value = data.message || '资料更新成功'
    setTimeout(() => { profileMessage.value = '' }, 3000)
    showToast(data.message || '资料更新成功', 'success')
    await loadMyProfile()
  } catch (error) {
    showToast(error.message, 'error')
  }
}

/* ---- 作品 ---- */
function triggerWorkUpload() {
  if (!uploading.value) workInputRef.value?.click()
}

async function handleWorkUpload() {
  const files = workInputRef.value?.files
  if (!files || files.length === 0) return
  for (const file of files) {
    if (isPotentialXSS(file.name)) { showToast('文件名包含不安全字符', 'error'); return }
  }
  uploading.value = true
  uploadFileCount.value = files.length
  try {
    await Promise.all(Array.from(files).map((file) => {
      const fd = new FormData()
      fd.append('file', file)
      return api.post('/profile/works', fd)
    }))
    showToast(`成功上传 ${files.length} 个作品`, 'success')
    await loadMyProfile()
  } catch (error) {
    showToast('部分作品上传失败', 'error')
  } finally {
    uploading.value = false
    uploadFileCount.value = 0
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
    if (!response.ok) throw new Error('删除失败')
    showToast('作品删除成功', 'success')
    await loadMyProfile()
  } catch (error) {
    showToast('删除作品失败: ' + error.message, 'error')
  }
}

watch(() => profileData.gender, (val) => { formData.gender = val })

onMounted(() => { loadMyProfile() })
</script>

<style scoped>
.ap-profile {
  /* 渲染在 AppMain 内容区内：绝对定位填充内容区（上方头部、下方导航保留） */
  position: absolute;
  inset: 0;
  bottom: calc(56px + env(safe-area-inset-bottom, 0px));
  z-index: 100;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}
.ap-profile-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 8px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}
.ap-back {
  width: 38px;
  height: 38px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: #3b82f6;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-profile-title { font-weight: 700; font-size: 16px; color: #1f2937; }

.ap-profile-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px;
  padding-bottom: calc(20px + env(safe-area-inset-bottom, 0px));
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ap-card {
  background: #fff;
  border-radius: 14px;
  padding: 16px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}
.ap-card-profile { background: linear-gradient(160deg, #fff, #f8fbff); }

.ap-user { display: flex; align-items: flex-start; gap: 14px; }
.ap-avatar {
  position: relative;
  width: 68px;
  height: 68px;
  border-radius: 50%;
  flex-shrink: 0;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  font-weight: 700;
  font-size: 26px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  box-shadow: 0 4px 12px rgba(102, 126, 234, 0.35);
}
.ap-avatar img { width: 100%; height: 100%; object-fit: cover; }
.ap-avatar-cam {
  position: absolute;
  right: 0;
  bottom: 0;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #fff;
  color: #3b82f6;
  font-size: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.2);
  border: 1px solid #eef2f7;
}
.ap-user-info { flex: 1; min-width: 0; }
.ap-user-name { font-weight: 700; font-size: 18px; color: #1f2937; }
.ap-user-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }
.ap-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 8px;
  font-size: 11px;
  background: #f2f5f9;
  color: #64748b;
  border: 1px solid transparent;
}
.ap-tag-male { color: #3b82f6; background: #e0edff; }
.ap-tag-female { color: #ec4899; background: #ffe4ef; }
.ap-tag-secret { color: #64748b; background: #f2f5f9; }
.ap-tag-region { color: #0f9d58; background: #e6f4ec; }
.ap-tag-title { font-weight: 600; }

.ap-level {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}
.ap-level-track {
  flex: 1;
  height: 6px;
  border-radius: 3px;
  background: #eef0f4;
  overflow: hidden;
}
.ap-level-fill {
  height: 100%;
  border-radius: 3px;
  background: linear-gradient(90deg, #fbbf24, #f59e0b);
  transition: width 0.4s;
}
.ap-level-label { font-size: 11px; color: #f59e0b; font-weight: 600; }

.ap-bio {
  margin: 10px 0 0;
  font-size: 13px;
  color: #64748b;
  line-height: 1.5;
}

.ap-section {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  color: #1f2937;
  margin: 0 0 12px;
}
.ap-section i { color: #3b82f6; }

.ap-form-row { display: flex; gap: 12px; }
.ap-form-group { flex: 1; display: flex; flex-direction: column; gap: 6px; margin-bottom: 12px; }
.ap-form-group label { font-size: 12px; color: #64748b; }
.ap-form-group select,
.ap-form-group input,
.ap-form-group textarea {
  padding: 10px 12px;
  border: 1px solid #eef2f7;
  border-radius: 10px;
  font-size: 14px;
  outline: none;
  background: #fafbfc;
  color: #1f2937;
  font-family: inherit;
}
.ap-form-group select:focus,
.ap-form-group input:focus,
.ap-form-group textarea:focus {
  border-color: #3b82f6;
  background: #fff;
}
.ap-field-error { font-size: 12px; color: #f5573e; }

.ap-form-actions { display: flex; gap: 10px; margin-top: 4px; }
.ap-btn {
  flex: 1;
  padding: 11px 0;
  border: none;
  border-radius: 12px;
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  cursor: pointer;
}
.ap-btn-primary {
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  box-shadow: 0 2px 8px rgba(59, 130, 246, 0.25);
}
.ap-btn-primary:disabled { background: #c4d3f0; box-shadow: none; }
.ap-btn-outline { background: #fff; color: #3b82f6; border: 1px solid #cfe0fb; }
.ap-btn-danger { background: #f5573e; color: #fff; }
.ap-form-feedback {
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 10px;
  background: #e6f4ec;
  color: #0f9d58;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 6px;
}

/* 作品 */
.ap-upload-zone {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 22px;
  border: 1.5px dashed #ccd6e0;
  border-radius: 12px;
  background: #fafbfc;
  color: #64748b;
  font-size: 13px;
  cursor: pointer;
}
.ap-upload-zone i { font-size: 26px; color: #3b82f6; }
.ap-upload-zone.ap-uploading { opacity: 0.7; pointer-events: none; }
.ap-works-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-top: 12px;
}
.ap-work-card {
  position: relative;
  aspect-ratio: 1 / 1;
  border-radius: 10px;
  overflow: hidden;
  background: #f2f5f9;
}
.ap-work-card img { width: 100%; height: 100%; object-fit: cover; }
.ap-work-overlay {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, 0.35);
  opacity: 0;
  transition: opacity 0.15s;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-work-card:active .ap-work-overlay { opacity: 1; }
.ap-work-overlay button {
  width: 34px;
  height: 34px;
  border: none;
  border-radius: 50%;
  background: #f5573e;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-works-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 20px;
  color: #9aa3b2;
  font-size: 13px;
}
.ap-works-empty i { font-size: 30px; opacity: 0.5; }
.ap-works-empty p { margin: 0; }

/* 提示条 */
.ap-toast {
  position: fixed;
  top: 58px;
  left: 50%;
  transform: translateX(-50%);
  padding: 10px 18px;
  border-radius: 10px;
  font-size: 13px;
  color: #fff;
  display: flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
  z-index: 1500;
}
.ap-toast-success { background: #0f9d58; }
.ap-toast-error { background: #f5573e; }
.ap-toast-info { background: #3b82f6; }
.ap-toast-enter-active { animation: apToastIn 0.25s ease; }
.ap-toast-leave-active { animation: apToastIn 0.25s ease reverse; }
@keyframes apToastIn {
  from { opacity: 0; transform: translate(-50%, -16px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

/* 弹层 */
.ap-mask {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.4);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1600;
}
.ap-mask-enter-active, .ap-mask-leave-active { transition: opacity 0.2s ease; }
.ap-mask-enter-from, .ap-mask-leave-to { opacity: 0; }
.ap-dialog {
  box-sizing: border-box;
  width: calc(100% - 32px);
  max-width: 360px;
  max-height: 80vh;
  min-width: 0;
  overflow-y: auto;
  background: #fff;
  border-radius: 16px;
  padding: 16px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.2);
}
.ap-dialog-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.ap-dialog-head h3 { margin: 0; font-size: 16px; color: #1f2937; }
.ap-dialog-close {
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-dialog-foot { display: flex; gap: 10px; margin-top: 4px; }
.ap-confirm-text { color: #4b5563; font-size: 14px; margin: 0 0 8px; font-weight: 400; }
.ap-pwd-checks { display: flex; flex-wrap: wrap; gap: 6px; }
.ap-pwd-checks span { font-size: 11px; padding: 2px 8px; border-radius: 8px; }
.ap-pwd-checks span.ok { color: #0f9d58; background: #e6f4ec; }
.ap-pwd-checks span.no { color: #f5573e; background: #ffe9e4; }

.ap-ban-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  background: #b91c1c;
  color: #fff;
  text-align: center;
  padding: 10px;
  font-size: 14px;
  z-index: 1500;
}
</style>