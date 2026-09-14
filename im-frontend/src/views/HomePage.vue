<template>
  <div class="home-page-container">
    <nav class="navbar">
      <div class="logo">
        <img src="@/img/头像.png" alt="EIM Logo" class="logo-img">
        <span class="logo-text">EIM即时通讯平台</span>
      </div>
      <button class="hamburger" :class="{ active: menuOpen }" @click="toggleMenu" aria-label="菜单">
        <i class="fas fa-bars"></i>
      </button>
      <div class="nav-links" :class="{ 'nav-links-open': menuOpen }">
        <button @click="scrollToSection('hero')" class="nav-link">体验/下载</button>
        <button @click="scrollToSection('RTC')" class="nav-link">RTC直播</button>
        <button @click="scrollToSection('phone')" class="nav-link">高清通话</button>
        <button @click="scrollToSection('remote')" class="nav-link">远程控屏</button>
        <button @click="scrollToSection('features')" class="nav-link">系统功能</button>
        <button @click="scrollToSection('footer')" class="nav-link">关于我们</button>
      </div>
    </nav>

    <section class="hero" id="hero">
      <div class="particles" ref="particlesRef"></div>
      <div class="bubbles" ref="bubblesRef"></div>
      <div class="hero-content">
        <div class="hero-text">
          <h1 data-aos="fade-right" data-aos-duration="800">EIM即时通讯平台</h1>
          <p data-aos="fade-right" data-aos-duration="800" data-aos-delay="100">提供高效、稳定、快捷的通讯体验</p>

          <div class="demo-btn">
            <router-link to="/login" class="btn-outline" data-aos="zoom-in" data-aos-delay="200"><i class="fas fa-play"></i>前往Web端体验</router-link>
          </div>

          <div class="download-section" data-aos="fade-up" data-aos-delay="400">
            <div class="platform-tabs">
              <button class="platform-tab" :class="{ active: platform === 'windows' }" @click="platform = 'windows'">
                <i class="fab fa-windows"></i> Windows
              </button>
              <button class="platform-tab" :class="{ active: platform === 'macos' }" @click="platform = 'macos'">
                <i class="fab fa-apple"></i> macOS
              </button>
              <button class="platform-tab" :class="{ active: platform === 'linux' }" @click="platform = 'linux'">
                <i class="fab fa-linux"></i> Linux
              </button>
            </div>

            <template v-if="platform === 'windows'">
              <div class="download-info">
                <div class="download-info-text">
                  <h3>EIM即时通讯平台.exe<span class="badge badge-popular">64位</span></h3>
                  <p>版本: v{{ versionStore.version }} | 更新时间: {{ versionStore.updateDate }} | 文件大小: {{ versionStore.fileSize }}</p>
                </div>
                <div class="download-info-icon">
                  <i class="fab fa-windows"></i>
                </div>
              </div>
              <a href="/api/download" class="btn-outline download-btn">
                <i class="fas fa-download"></i> 立即下载
              </a>
              <div style="margin-top:1rem;font-size:0.9rem;color:#6b7280;text-align:center">
                系统要求: Windows 7/10/11 64位
              </div>
            </template>
            <div v-else class="platform-soon">
              <i class="fas fa-hourglass-half"></i>
              <p>{{ platform === 'macos' ? 'macOS' : 'Linux' }} 版开发中，敬请期待</p>
            </div>
          </div>
        </div>
        <div class="hero-image">
          <div class="hero-image-inner">
            <img src="/src/img/展示.png" alt="EIM界面预览" class="hero-img" data-aos="zoom-in" data-aos-delay="500">
          </div>
        </div>
      </div>
      <div class="scroll-down" @click="scrollDown">
        <i class="fas fa-chevron-down"></i>
      </div>
    </section>

    <section class="hero rtc-section" id="RTC">
      <div class="hero-content">
        <div class="hero-text">
          <h1 data-aos="fade-right">实时直播</h1>
          <p data-aos="fade-right" data-aos-delay="100">基于WebRTC技术实现低延迟直播，打造沉浸式互动体验</p>

          <div class="feature-list">
            <div data-aos="fade-right" data-aos-delay="200">
              <i class="fas fa-check-circle"></i>
              <span>主播与直播间观众直接互动</span>
            </div>
            <div data-aos="fade-right" data-aos-delay="250">
              <i class="fas fa-check-circle"></i>
              <span>支持自适应码率，断线重连</span>
            </div>
            <div data-aos="fade-right" data-aos-delay="300">
              <i class="fas fa-check-circle"></i>
              <span>可控制屏幕流/麦克风流保护主播关键隐私</span>
            </div>
          </div>
        </div>
        <div class="hero-image">
          <div class="hero-image-inner">
            <img src="@/img/直播.png" alt="直播演示" class="hero-img" data-aos="zoom-in" data-aos-delay="400">
          </div>
        </div>
      </div>
    </section>

    <section class="hero phone-section" id="phone">
      <div class="hero-content">
        <div class="hero-image">
          <div class="hero-image-inner">
            <img src="@/img/通话.png" alt="语音通话" class="hero-img" data-aos="zoom-in" data-aos-delay="300">
          </div>
        </div>
        <div class="hero-text">
          <h1 data-aos="fade-left">高清语音通话</h1>
          <p data-aos="fade-left" data-aos-delay="100">采用Opus音频编码技术，16kHz采样率+双滤波器降噪，背景噪音过滤，让沟通更清晰</p>

          <div class="feature-list">
            <div data-aos="fade-left" data-aos-delay="200">
              <i class="fas fa-check-circle"></i>
              <span>40S超时自动挂断</span>
            </div>
            <div data-aos="fade-left" data-aos-delay="250">
              <i class="fas fa-check-circle"></i>
              <span>拥有电话防串线，接通过程无障碍</span>
            </div>
            <div data-aos="fade-left" data-aos-delay="300">
              <i class="fas fa-check-circle"></i>
              <span>80Hz高通滤波器消除环境低频噪声,4kHz低通滤波器消除高频噪声</span>
            </div>
          </div>
        </div>
      </div>
    </section>

    <section class="hero remote-section" id="remote">
      <div class="hero-content">
        <div class="hero-text">
          <h1 data-aos="fade-right">远程控屏</h1>
          <p data-aos="fade-right" data-aos-delay="100">低延迟远程控制对方电脑屏幕，支持鼠标键盘全模拟操作</p>

          <div class="feature-list">
            <div data-aos="fade-right" data-aos-delay="200">
              <i class="fas fa-check-circle"></i>
              <span>点对点直连，画面实时同步，低延迟操控</span>
            </div>
            <div data-aos="fade-right" data-aos-delay="250">
              <i class="fas fa-check-circle"></i>
              <span>完整模拟鼠标移动、点击、滚轮及键盘输入</span>
            </div>
            <div data-aos="fade-right" data-aos-delay="300">
              <i class="fas fa-check-circle"></i>
              <span>被控方随时可紧急断开，安全可控</span>
            </div>
          </div>
        </div>
        <div class="hero-image">
          <div class="hero-image-inner">
            <img src="@/img/远程控屏.png" alt="远程控屏演示" class="hero-img" data-aos="zoom-in" data-aos-delay="400">
          </div>
        </div>
      </div>
    </section>

    <section class="features" id="features">
      <div class="features-container">
        <div class="features-header">
          <div class="section-title" data-aos="fade-up">
            <h2>系统功能</h2>
            <p>多进程架构，提供高性能通讯解决方案</p>
          </div>
        </div>
        <div class="features-grid">
          <div class="feature-card" data-aos="fade-up" data-aos-delay="100">
            <div class="feature-icon">
              <i class="fas fa-layer-group"></i>
            </div>
            <h3 class="feature-title">独立进程</h3>
            <p class="feature-desc">采用多窗口独立进程，数据不共用，可多开账号</p>
          </div>

          <div class="feature-card" data-aos="fade-up" data-aos-delay="200">
            <div class="feature-icon">
              <i class="fas fa-memory"></i>
            </div>
            <h3 class="feature-title">智能内存管理</h3>
            <p class="feature-desc">动态内存回收机制，窗口隐藏时自动释放50%内存，峰值内存使用降低30%</p>
          </div>

          <div class="feature-card" data-aos="fade-up" data-aos-delay="300">
            <div class="feature-icon">
              <i class="fas fa-shield-alt"></i>
            </div>
            <h3 class="feature-title">虚拟线程</h3>
            <p class="feature-desc">多线程架构，每个IO独立运行一个线程，提高响应速度</p>
          </div>

          <div class="feature-card" data-aos="fade-up" data-aos-delay="400">
            <div class="feature-icon">
              <i class="fas fa-desktop"></i>
            </div>
            <h3 class="feature-title">屏幕共享</h3>
            <p class="feature-desc">基于desktopCapturer API实现，支持屏幕共享</p>
          </div>

          <div class="feature-card" data-aos="fade-up" data-aos-delay="500">
            <div class="feature-icon">
              <i class="fas fa-database"></i>
            </div>
            <h3 class="feature-title">本地化存储</h3>
            <p class="feature-desc">加密存储用户配置，支持多窗口数据实时同步</p>
          </div>

          <div class="feature-card" data-aos="fade-up" data-aos-delay="600">
            <div class="feature-icon">
              <i class="fas fa-cog"></i>
            </div>
            <h3 class="feature-title">系统设置</h3>
            <p class="feature-desc">自定义系统参数，消息通知、内存分配、权限管理等</p>
          </div>
        </div>
      </div>
    </section>

    <section class="tech">
      <div class="tech-container">
        <div class="section-title" data-aos="fade-up">
          <h2>技术架构</h2>
          <p>融合多种先进技术实现高效通讯</p>
        </div>
        <div class="tech-grid">
          <div class="tech-item" data-aos="zoom-in" data-aos-delay="100">
            <div class="tech-icon">
              <i class="fab fa-react"></i>
            </div>
            <h3 class="tech-name">Electron</h3>
            <p>原生桌面应用框架</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="150">
            <div class="tech-icon">
              <i class="fas fa-bolt"></i>
            </div>
            <h3 class="tech-name">Vue3</h3>
            <p>响应式前端框架</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="200">
            <div class="tech-icon">
              <i class="fas fa-cube"></i>
            </div>
            <h3 class="tech-name">SpringCloud</h3>
            <p>微服务后端框架</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="300">
            <div class="tech-icon">
              <i class="fas fa-memory"></i>
            </div>
            <h3 class="tech-name">Redis</h3>
            <p>高速缓存</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="350">
            <div class="tech-icon">
              <i class="fas fa-rocket"></i>
            </div>
            <h3 class="tech-name">RocketMQ</h3>
            <p>消息队列中间件</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="400">
            <div class="tech-icon">
              <i class="fas fa-network-wired"></i>
            </div>
            <h3 class="tech-name">WebRTC</h3>
            <p>实时音视频技术</p>
          </div>

          <div class="tech-item" data-aos="zoom-in" data-aos-delay="450">
            <div class="tech-icon">
              <i class="fas fa-sitemap"></i>
            </div>
            <h3 class="tech-name">Nacos</h3>
            <p>微服务注册与配置中心</p>
          </div>
        </div>
      </div>
    </section>

    <footer class="footer" id="footer">
      <div class="footer-container">
        <div class="footer-about" data-aos="fade-right">
          <div class="footer-logo">
            <img src="/src/img/头像.png" alt="EIM Logo" class="footer-logo-img">
            <span class="footer-logo-text">EIM-Pivot</span>
          </div>
          <p>EIM即时通讯平台是一个基于现代Web技术构建的轻量级通讯解决方案，采用前沿技术实现高效安全的消息传递。</p>
        </div>

        <div class="footer-links" data-aos="fade-up" data-aos-delay="100">
          <h3>技术支持</h3>
          <ul>
            <li><a href="https://spring.io/projects/spring-boot" target="_blank" class="footer-link">
              <i class="fas fa-leaf" style="color: #6DB33F;"></i> SpringBoot
            </a></li>
            <li><a href="https://electronjs.p2hp.com/" target="_blank" class="footer-link">
              <i class="fab fa-react" style="color: #47848F;"></i> Electron
            </a></li>
            <li><a href="https://www.mysql.com/" target="_blank" class="footer-link">
              <i class="fas fa-database" style="color: #00758F;"></i> MySQL
            </a></li>
            <li><a href="https://cn.vuejs.org/" target="_blank" class="footer-link">
              <i class="fab fa-js-square" style="color: #F7DF1E;"></i> Vue
            </a></li>
            <li><a href="https://redis.io/" target="_blank" class="footer-link">
              <i class="fas fa-memory" style="color: #DC382D;"></i> Redis
            </a></li>
            <li><a href="https://rocketmq.apache.org/" target="_blank" class="footer-link">
              <i class="fas fa-rocket" style="color: #FF6B00;"></i> RocketMQ
            </a></li>
          </ul>
        </div>

        <div class="footer-links" data-aos="fade-up" data-aos-delay="200">
          <h3>联系我</h3>
          <ul>
            <li><a href="mailto:CyanRanye@163.com" class="footer-link">
              <i class="fas fa-envelope"></i> 网易邮箱
            </a></li>
            <li><a href="tencent://message/?uin=3284701953&Site=&Menu=yes" class="footer-link">
              <i class="fab fa-qq"></i> QQ
            </a></li>
          </ul>
        </div>
      </div>
      <div class="copyright">
        Copyright &copy; 2026 EIM即时通讯平台. 保留所有权利
      </div>
    </footer>
  </div>
</template>

<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import AOS from 'aos'
import '@/css/aos.css'
import { useVersionStore } from '@/stores/version.js'

const versionStore = useVersionStore()

const particlesRef = ref(null)
const bubblesRef = ref(null)
const menuOpen = ref(false)
const platform = ref('windows')

function toggleMenu() {
  menuOpen.value = !menuOpen.value
}

function createParticles() {
  const container = particlesRef.value
  if (!container) return

  const count = Math.floor(window.innerWidth / 10)

  for (let i = 0; i < count; i++) {
    const particle = document.createElement('div')
    particle.className = 'particle'

    const size = Math.random() * 5 + 1
    particle.style.width = `${size}px`
    particle.style.height = `${size}px`
    particle.style.left = `${Math.random() * 100}%`
    particle.style.top = `${Math.random() * 100}%`
    particle.style.opacity = Math.random() * 0.5 + 0.1

    container.appendChild(particle)
  }
}

function createBubbles() {
  const container = bubblesRef.value
  if (!container) return

  const count = 15

  for (let i = 0; i < count; i++) {
    const bubble = document.createElement('div')
    bubble.className = 'bubble'

    const size = Math.random() * 60 + 20
    bubble.style.width = `${size}px`
    bubble.style.height = `${size}px`
    bubble.style.left = `${Math.random() * 100}%`
    bubble.style.opacity = Math.random() * 0.5 + 0.3

    const duration = Math.random() * 20 + 10
    bubble.style.animationDuration = `${duration}s`
    bubble.style.animationDelay = `${Math.random() * 5}s`

    container.appendChild(bubble)
  }
}

function scrollToSection(sectionId) {
  menuOpen.value = false
  const element = document.getElementById(sectionId)
  if (element) {
    element.scrollIntoView({ behavior: 'smooth' })
  }
}

function scrollDown() {
  window.scrollBy({
    top: window.innerHeight - 100,
    behavior: 'smooth'
  })
}

onMounted(() => {
  AOS.init({
    duration: 800,
    easing: 'ease-out-quad',
    once: true,
    offset: 100
  })

  document.body.style.overflowX = 'hidden'
  document.body.style.background = '#f8fafc'

  createParticles()
  createBubbles()
})

onUnmounted(() => {
  document.body.style.overflowX = ''
  document.body.style.background = ''
})
</script>

<style>
@keyframes float {
  0%, 100% { transform: translateY(0) rotateY(-10deg) rotateX(5deg); }
  50% { transform: translateY(-20px) rotateY(-5deg) rotateX(3deg); }
}

@keyframes floating {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-10px); }
}

@keyframes pulse {
  0% { transform: scale(1); }
  50% { transform: scale(1.05); }
  100% { transform: scale(1); }
}

@keyframes float-up {
  0% { transform: translateY(0) rotate(0deg); opacity: 1; }
  100% { transform: translateY(-1000px) rotate(720deg); opacity: 0; }
}

@keyframes bounce {
  0%, 20%, 50%, 80%, 100% { transform: translateY(0) translateX(-50%); }
  40% { transform: translateY(-20px) translateX(-50%); }
  60% { transform: translateY(-10px) translateX(-50%); }
}

@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(20px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes fadeInDown {
  from { opacity: 0; transform: translateY(-20px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes loaderProgress {
  0% { width: 0; }
  100% { width: 100%; }
}
</style>

<style scoped>
.home-page-container {
  --primary: #38BDF8;     /* 天蓝 */
  --secondary: #0EA5E9;   /* 深天蓝 */
  --accent-1: #0284C7;    /* 湛蓝 */
  --accent-2: #22D3EE;    /* 青色 */
  --accent-3: #ef4444;    /* 红色 */
  --accent-4: #8b5cf6;    /* 紫色 */
  --dark: #1f2937;
  --light: #f0f9ff;       /* 淡蓝白 */
  --text: #4b5563;
  width: 100%;
  min-height: 100vh;
}

.navbar {
  background: linear-gradient(40deg, #38BDF8, #0EA5E9, #0284C7);
  color: #fff;
  padding: 1rem 5%;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 4px 6px rgba(0, 0, 0, 0.1);
  position: fixed;
  width: 100%;
  z-index: 1000;
  opacity: 0;
  transform: translateY(-20px);
  animation: fadeInDown 0.5s ease-out forwards;
}

.logo {
  display: flex;
  align-items: center;
  gap: 10px;
}

.logo-img {
  width: 40px;
  height: 40px;
}

.logo-text {
  font-size: 1.5rem;
  font-weight: 700;
}

.nav-links {
  display: flex;
  gap: 2rem;
}

.nav-link {
  color: rgba(255, 255, 255, 0.9);
  text-decoration: none;
  font-weight: 500;
  transition: all 0.3s;
  position: relative;
  background: none;
  border: none;
  cursor: pointer;
  font-size: inherit;
}

.nav-link:hover {
  color: #fff;
  transform: translateY(-2px);
}

.nav-link::after {
  content: '';
  position: absolute;
  bottom: -5px;
  left: 0;
  width: 0;
  height: 2px;
  background: #fff;
  transition: width 0.3s;
}

.nav-link:hover::after {
  width: 100%;
}

.hero {
  min-height: 100vh;
  display: flex;
  align-items: center;
  padding: 6rem 5% 5rem;
  background: linear-gradient(135deg, rgba(56, 189, 248, 0.08) 0%, rgba(240, 249, 255, 0.5) 100%);
  position: relative;
}

.rtc-section {
  background: linear-gradient(135deg, rgba(56, 189, 248, 0.06) 0%, rgba(2, 132, 199, 0.06) 100%);
}

.phone-section {
  background: linear-gradient(135deg, rgba(14, 165, 233, 0.05) 0%, rgba(2, 132, 199, 0.09) 100%);
}

.remote-section {
  background: linear-gradient(135deg, rgba(56, 189, 248, 0.07) 0%, rgba(14, 165, 233, 0.05) 100%);
}

.hero-content {
  max-width: 1200px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 3rem;
  align-items: center;
}

@media (max-width: 992px) {
  .hero-content {
    grid-template-columns: 1fr;
  }
}

.hero-text {
  position: relative;
  z-index: 10;
  opacity: 0;
  transform: translateY(20px);
  animation: fadeInUp 0.8s ease-out 0.3s forwards;
}

.hero-text h1 {
  font-size: 3rem;
  margin-bottom: 1.5rem;
  background: linear-gradient(90deg, #38BDF8, #0284C7);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  line-height: 1.2;
}

.hero-text p {
  font-size: 1.2rem;
  color: var(--text);
  margin-bottom: 2rem;
  line-height: 1.6;
}

.hero-image {
  position: relative;
  perspective: 1000px;
  opacity: 0;
  transform: translateY(20px);
  animation: fadeInUp 0.8s ease-out 0.5s forwards;
}

.hero-image-inner {
  position: relative;
  transform-style: preserve-3d;
  animation: float 8s ease-in-out infinite;
}

.hero-img {
  width: 100%;
  max-width: 900px;
  border-radius: 20px;
  box-shadow: 0 25px 50px -12px rgba(0, 0, 0, 0.25);
  transform: rotateY(-10deg) rotateX(5deg);
}

.download-card {
  background: #fff;
  border-radius: 16px;
  padding: 2.5rem;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.1);
  max-width: 500px;
  margin: 0 auto;
  position: relative;
  overflow: hidden;
}

.download-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 5px;
  height: 100%;
  background: linear-gradient(to bottom, var(--primary), var(--accent-1));
}

.download-title {
  font-size: 1.5rem;
  margin-bottom: 1.5rem;
  color: var(--dark);
}

.file-info {
  margin-bottom: 1.5rem;
}

.file-name {
  font-size: 1.1rem;
  font-weight: 600;
  color: var(--dark);
  margin-bottom: 0.5rem;
}

.file-size {
  font-size: 0.9rem;
  color: #6b7280;
}

.download-btn {
  display: inline-block;
  width: 100%;
  padding: 1rem;
  border: none;
  border-radius: 8px;
  background: linear-gradient(90deg, var(--primary), var(--accent-1));
  color: #fff;
  font-size: 1rem;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 4px 15px rgba(56, 189, 248, 0.3);
  transition: all 0.3s;
  text-decoration: none;
  text-align: center;
}

.download-btn:hover {
  transform: translateY(-3px);
  box-shadow: 0 6px 20px rgba(56, 189, 248, 0.4);
}

.download-btn:active {
  transform: translateY(0);
}

/* 汉堡菜单按钮（桌面端隐藏） */
.hamburger {
  display: none;
  background: none;
  border: none;
  color: #fff;
  font-size: 1.5rem;
  cursor: pointer;
  padding: 0.4rem;
  transition: transform 0.3s;
}

.hamburger.active {
  transform: rotate(90deg);
}

/* 下载区多平台切换 */
.platform-tabs {
  display: flex;
  gap: 0.5rem;
  margin-bottom: 1.5rem;
  border-bottom: 1px solid #eee;
  padding-bottom: 0.8rem;
}

.platform-tab {
  background: none;
  border: none;
  padding: 0.5rem 1rem;
  border-radius: 6px;
  cursor: pointer;
  font-size: 0.92rem;
  color: #6b7280;
  transition: all 0.3s;
}

.platform-tab:hover {
  color: var(--accent-1);
}

.platform-tab.active {
  background: rgba(2, 132, 199, 0.1);
  color: var(--accent-1);
  font-weight: 600;
}

.platform-soon {
  text-align: center;
  padding: 2.5rem 0;
  color: #9ca3af;
}

.platform-soon i {
  font-size: 2rem;
  margin-bottom: 0.8rem;
  display: block;
}

.features {
  background: #fff;
  padding: 5rem 5%;
}

.features-container {
  max-width: 1200px;
  margin: 0 auto;
}

.section-title {
  text-align: center;
  margin-bottom: 3rem;
  opacity: 0;
  transform: translateY(20px);
  animation: fadeInUp 0.8s ease-out 0.7s forwards;
}

.section-title h2 {
  font-size: 2.5rem;
  margin-bottom: 1rem;
  color: var(--dark);
}

.section-title p {
  font-size: 1.1rem;
  color: #6b7280;
  max-width: 700px;
  margin: 0 auto;
}

.features-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
  gap: 2rem;
}

.feature-card {
  background: #fff;
  border-radius: 12px;
  padding: 2rem;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.05);
  transition: all 0.3s;
  border: 1px solid rgba(0, 0, 0, 0.05);
  position: relative;
  overflow: hidden;
}

.feature-card:hover {
  transform: translateY(-10px);
  box-shadow: 0 15px 30px rgba(0, 0, 0, 0.1);
}

.feature-icon {
  width: 60px;
  height: 60px;
  background: linear-gradient(135deg, rgba(56, 189, 248, 0.15) 0%, rgba(2, 132, 199, 0.1) 100%);
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 1.5rem;
  color: var(--accent-1);
  font-size: 1.5rem;
}

.feature-title {
  font-size: 1.2rem;
  margin-bottom: 1rem;
  color: var(--dark);
}

.feature-desc {
  color: #6b7280;
  line-height: 1.6;
}

.feature-list {
  margin-top: 1.5rem;
}

.feature-list > div {
  display: flex;
  align-items: center;
  margin-bottom: 0.8rem;
}

.feature-list > div:last-child {
  margin-bottom: 0;
}

.feature-list i {
  margin-right: 0.5rem;
  color: var(--accent-1);
}

.tech {
  background: var(--light);
  padding: 5rem 5%;
}

.tech-container {
  max-width: 1200px;
  margin: 0 auto;
}

.tech-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 2rem;
  margin-top: 3rem;
}

.tech-item {
  text-align: center;
  padding: 2rem;
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.05);
  transition: all 0.3s;
}

.tech-item:hover {
  transform: scale(1.05);
}

.tech-icon {
  font-size: 3rem;
  margin-bottom: 1rem;
  background: linear-gradient(90deg, var(--primary), var(--accent-1));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.tech-name {
  font-size: 1.1rem;
  font-weight: 600;
  color: var(--dark);
}

.footer {
  background: var(--dark);
  color: #fff;
  padding: 4rem 5% 2rem;
}

.footer-container {
  max-width: 1200px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 3rem;
}

.footer-logo {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 1.5rem;
}

.footer-logo-img {
  width: 40px;
  height: 40px;
}

.footer-logo-text {
  font-size: 1.5rem;
  font-weight: 700;
}

.footer-about p {
  color: rgba(255, 255, 255, 0.7);
  line-height: 1.6;
  margin-bottom: 1.5rem;
}

.footer-links h3 {
  font-size: 1.2rem;
  margin-bottom: 1.5rem;
  position: relative;
  display: inline-block;
}

.footer-links h3::after {
  content: '';
  position: absolute;
  bottom: -8px;
  left: 0;
  width: 40px;
  height: 3px;
  background: var(--accent-1);
}

.footer-links ul {
  list-style: none;
}

.footer-links li {
  margin-bottom: 0.8rem;
}

.footer-link {
  color: rgba(255, 255, 255, 0.7);
  text-decoration: none;
  transition: all 0.3s;
}

.footer-link:hover {
  color: #fff;
  padding-left: 5px;
}

.social-links {
  display: flex;
  gap: 1rem;
  margin-top: 1.5rem;
}

.social-link {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.1);
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.3s;
}

.social-link:hover {
  background: var(--accent-1);
  transform: translateY(-3px);
}

.copyright {
  text-align: center;
  margin-top: 3rem;
  padding-top: 2rem;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  color: rgba(255, 255, 255, 0.5);
}

.floating {
  animation: floating 3s ease-in-out infinite;
}

.pulse {
  animation: pulse 2s infinite;
}

.bubbles {
  position: absolute;
  width: 100%;
  height: 100%;
  z-index: 0;
  overflow: hidden;
  top: 0;
  left: 0;
}

.bubble {
  position: absolute;
  bottom: -100px;
  background: rgba(56, 189, 248, 0.1);
  border-radius: 50%;
  pointer-events: none;
  animation: float-up linear infinite;
}

.particles {
  position: absolute;
  width: 100%;
  height: 100%;
  z-index: 0;
  overflow: hidden;
  top: 0;
  left: 0;
}

.particle {
  position: absolute;
  background: rgba(56, 189, 248, 0.2);
  border-radius: 50%;
  pointer-events: none;
}

.scroll-down {
  position: absolute;
  bottom: 30px;
  left: 50%;
  transform: translateX(-50%);
  color: var(--accent-1);
  font-size: 2rem;
  animation: bounce 2s infinite;
  cursor: pointer;
}

.btn-outline {
  display: inline-block;
  padding: 0.8rem 1.5rem;
  border-radius: 8px;
  border: 2px solid var(--accent-1);
  color: var(--accent-1);
  font-weight: 600;
  text-decoration: none;
  transition: all 0.3s;
  background: transparent;
}

.btn-outline:hover {
  background: var(--accent-1);
  color: #fff;
  transform: translateY(-3px);
}

.btn-outline i {
  margin-right: 8px;
}

.gradient-text {
  background: linear-gradient(90deg, var(--primary), var(--accent-1));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.badge {
  display: inline-block;
  padding: 0.25rem 0.75rem;
  border-radius: 50px;
  font-size: 0.8rem;
  font-weight: 600;
  margin-left: 0.5rem;
  vertical-align: middle;
}

.badge-new {
  background: rgba(16, 185, 129, 0.1);
  color: #10b981;
}

.badge-beta {
  background: rgba(245, 158, 11, 0.1);
  color: #f59e0b;
}

.badge-popular {
  background: rgba(239, 68, 68, 0.1);
  color: #ef4444;
}

.demo-btn {
  margin-top: 2rem;
}

.demo-btn .btn-outline {
  margin-right: 1rem;
}

.download-section {
  background: #fff;
  border-radius: 16px;
  padding: 2rem;
  margin-top: 2rem;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.1);
  border-left: 5px solid var(--accent-1);
}

.download-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 1.5rem;
}

.download-info-text h3 {
  font-size: 1.2rem;
  margin-bottom: 0.5rem;
  color: var(--dark);
}

.download-info-text p {
  font-size: 0.9rem;
  color: #6b7280;
}

.download-info-icon {
  font-size: 2rem;
  color: var(--accent-1);
}

/* 统一各分区标题与图标为品牌蓝色系 */
.rtc-section .hero-text h1 {
  background: linear-gradient(90deg, var(--primary), var(--accent-1));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.rtc-section .feature-list i {
  color: var(--accent-1);
}

/* 通话部分样式 */
.phone-section .hero-text h1 {
  background: linear-gradient(90deg, var(--secondary), var(--accent-1));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.phone-section .feature-list i {
  color: var(--accent-1);
}

/* 远程控屏部分样式 */
.remote-section .hero-text h1 {
  background: linear-gradient(90deg, var(--primary), var(--accent-1));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.remote-section .feature-list i {
  color: var(--accent-1);
}

/* 技术架构部分：统一品牌色图标（技术栈以内容取胜，配色统一） */
@media (max-width: 768px) {
  .hero-text h1 {
    font-size: 2.2rem;
  }

  .footer-container {
    grid-template-columns: 1fr;
  }

  .download-info {
    flex-direction: column;
    align-items: flex-start;
    gap: 1rem;
  }

  .hero {
    padding: 5rem 5% 4rem;
  }

  .demo-btn .btn-outline {
    display: block;
    width: 100%;
    box-sizing: border-box;
    text-align: center;
    margin-bottom: 0.8rem;
  }

  /* 汉堡菜单 */
  .hamburger {
    display: flex;
  }

  .nav-links {
    position: absolute;
    top: 100%;
    left: 0;
    right: 0;
    flex-direction: column;
    gap: 0;
    background: rgba(2, 132, 199, 0.97);
    padding: 0;
    max-height: 0;
    overflow: hidden;
    transition: max-height 0.3s ease;
    z-index: 100;
  }

  .nav-links-open {
    max-height: 70vh;
    overflow-y: auto;
    padding: 0.5rem 0;
  }

  .nav-links .nav-link {
    padding: 0.9rem 1.5rem;
    width: 100%;
    text-align: left;
    border-bottom: 1px solid rgba(255, 255, 255, 0.12);
  }

  .nav-links .nav-link::after {
    display: none;
  }
}
</style>