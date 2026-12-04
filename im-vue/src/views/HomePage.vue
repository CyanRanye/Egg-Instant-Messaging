<template>
  <div class="home">
    <div class="fx-grid" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--one" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--two" aria-hidden="true"></div>

    <header class="site-nav" :class="{ 'is-scrolled': scrolled }">
      <div class="nav-inner">
        <a class="brand" href="#hero" @click.prevent="scrollToSection('hero')">
          <img src="@/img/头像.png" alt="EIM" class="brand-logo" />
          <span class="brand-name">EIM<small>即时通讯平台</small></span>
        </a>

        <button class="nav-toggle" :class="{ 'is-open': menuOpen }" aria-label="菜单" @click="menuOpen = !menuOpen">
          <span></span><span></span><span></span>
        </button>

        <nav class="menu-links" :class="{ 'is-open': menuOpen }">
          <button v-for="item in navItems" :key="item.id" class="menu-link" @click="scrollToSection(item.id)">
            {{ item.label }}
          </button>
        </nav>
      </div>
    </header>

    <main>
      <!-- ================= 主视觉 ================= -->
      <section id="hero" class="hero">
        <div class="hero-inner">
          <div class="hero-copy">
            <h1>EIM即时通讯平台</h1>
            <p class="intro">
              提供高效、稳定、快捷的通讯体验
            </p>

            <div class="hero-actions">
              <router-link to="/login" class="eim-btn eim-btn--primary">
                进入 Web 端体验 <i class="fas fa-arrow-right"></i>
              </router-link>
              <button class="eim-btn eim-btn--ghost" @click="scrollToSection('download')">
                <i class="fas fa-download"></i> 下载客户端
              </button>
            </div>
          </div>

          <div class="hero-visual">
            <div class="stage stage--square" ref="heroStage"></div>
            <p class="stage-tip"><i class="fas fa-hand-pointer"></i> 拖拽旋转 · 点击释放信号</p>
          </div>
        </div>

        <button class="scroll-cue" @click="scrollDown">
          <span class="scroll-cue__line"><i></i></span>
          向下探索
        </button>
      </section>

      <!-- ================= 下载 ================= -->
      <section id="download" class="section">
        <div class="section-inner">
          <div class="download-panel reveal">
            <div class="download-head">
              <span class="tag">CLIENT DOWNLOAD</span>
              <h2>EIM即时通讯平台客户端</h2>
              <p>桌面端与移动端消息实时同步，选择你的平台下载最新版本</p>
              <div class="download-points">
                <span><i class="fas fa-shield-alt"></i>端到端加密</span>
                <span><i class="fas fa-clone"></i> 多窗口独立进程</span>
                <span><i class="fas fa-sync"></i> 消息同步</span>
              </div>
            </div>

            <div class="download-body">
              <div class="tabs">
                <button
                  v-for="item in platforms"
                  :key="item.id"
                  class="tab"
                  :class="{ 'is-active': platform === item.id }"
                  @click="platform = item.id"
                >
                  <i :class="item.icon"></i>{{ item.label }}
                </button>
              </div>

              <template v-if="platform === 'windows'">
                <div class="file-card">
                  <div class="file-main">
                    <strong>{{ pcPackage ? pcPackage.fileName : 'EIM即时通讯平台.exe' }}</strong>
                    <span v-if="pcPackage">版本 {{ pcPackage.version }} · {{ formatBytes(pcPackage.fileSize) }}</span>
                    <span v-else>适用于 Windows 桌面端</span>
                  </div>
                  <i class="fab fa-windows file-icon"></i>
                </div>
                <a
                  v-if="pcPackage"
                  :href="pcPackage.downloadUrl"
                  class="eim-btn eim-btn--primary eim-btn--wide"
                >
                  <i class="fas fa-download"></i> 立即下载
                </a>
                <div v-else class="soon">
                  <i class="fas fa-hourglass-half"></i>
                  <p>暂无可用桌面端安装包</p>
                </div>
              </template>

              <template v-else-if="platform === 'android'">
                <div class="file-card">
                  <div class="file-main">
                    <strong>{{ appPackage ? appPackage.fileName : 'EIM即时通讯平台.apk' }}</strong>
                    <span v-if="appPackage">版本 {{ appPackage.version }} · {{ formatBytes(appPackage.fileSize) }}</span>
                    <span v-else>适用于 Android 移动端</span>
                  </div>
                  <i class="fab fa-android file-icon"></i>
                </div>
                <a
                  v-if="appPackage"
                  :href="appPackage.downloadUrl"
                  class="eim-btn eim-btn--primary eim-btn--wide"
                >
                  <i class="fas fa-download"></i> 立即下载
                </a>
                <div v-else class="soon">
                  <i class="fas fa-hourglass-half"></i>
                  <p>暂无可用 APP 安装包</p>
                </div>
              </template>
            </div>
          </div>
        </div>
      </section>

      <!-- ================= 多节点 ================= -->
      <section id="network" class="section hairline">
        <div class="section-inner split">
          <div class="copy reveal">
            <span class="tag">NETWORK</span>
            <h2>多节点互联，<span class="grad">消息走近路</span></h2>
            <p class="intro">
              多个接入节点互相兜底，就近接入、链路自动择优。
              某条链路不可用时自动切换，会话不会断在中间。
            </p>
            <ul class="checks">
              <li><i class="fas fa-check"></i>就近接入，客户端自动选择更优链路</li>
              <li><i class="fas fa-check"></i>链路异常自动切换，会话不中断</li>
              <li><i class="fas fa-check"></i>节点与链路状态实时可视</li>
            </ul>
          </div>
          <div class="visual reveal">
            <div class="stage stage--wide" ref="networkStage"></div>
            <p class="stage-tip"><i class="fas fa-globe"></i> 拖拽旋转球体 · 悬停高亮节点 · 点击点亮链路</p>
          </div>
        </div>
      </section>

      <!-- ================= RTC 直播 ================= -->
      <section id="rtc" class="section hairline">
        <div class="section-inner split split--flip">
          <div class="copy reveal">
            <span class="tag">RTC LIVE</span>
            <h2>实时直播，<span class="grad">延迟低到看得见</span></h2>
            <p class="intro">
              基于 WebRTC 的低延迟推拉流，主播开口的瞬间观众就能收到。
              自适应码率与断线重连，让弱网环境也不会断在半句话上。
            </p>
            <ul class="checks">
              <li><i class="fas fa-check"></i>主播与直播间观众直接连麦互动</li>
              <li><i class="fas fa-check"></i>自适应码率、断线自动重连</li>
              <li><i class="fas fa-check"></i>屏幕流与麦克风流可独立开关，保护主播隐私</li>
            </ul>
          </div>
          <div class="visual reveal">
            <div class="stage stage--wide" ref="liveStage"></div>
            <p class="stage-tip"><i class="fas fa-arrows-alt"></i> 移动鼠标牵引信号球 · 点击扩散激波</p>
          </div>
        </div>
      </section>

      <!-- ================= 高清通话 ================= -->
      <section id="phone" class="section hairline">
        <div class="section-inner split">
          <div class="copy reveal">
            <span class="tag">VOICE</span>
            <h2>高清语音，<span class="grad">只留下人声</span></h2>
            <p class="intro">
              Opus 编码配合降噪滤波，先把环境噪音切掉，再把人声送出去。
              接通过程无串线，无应答自动挂断。
            </p>
            <ul class="checks">
              <li><i class="fas fa-check"></i>高通 + 低通双层滤波，削掉低频轰鸣与高频嘶声</li>
              <li><i class="fas fa-check"></i>无应答自动挂断，防串线</li>
              <li><i class="fas fa-check"></i>呼叫、振铃、接通全流程状态可视</li>
            </ul>
          </div>
          <div class="visual reveal">
            <div class="stage stage--wide" ref="voiceStage"></div>
            <p class="stage-tip"><i class="fas fa-arrows-alt"></i> 指针扫过提升该方位音量 · 点击听一次回声</p>
          </div>
        </div>
      </section>

      <!-- ================= 远程控屏 ================= -->
      <section id="remote" class="section hairline">
        <div class="section-inner split split--flip">
          <div class="copy reveal">
            <span class="tag">REMOTE DESKTOP</span>
            <h2>远程控屏，<span class="grad">像坐在对面</span></h2>
            <p class="intro">
              点对点直连，画面实时同步。鼠标移动、点击、滚轮、键盘输入完整映射到对方桌面，
              被控方随时可以一键断开。
            </p>
            <ul class="checks">
              <li><i class="fas fa-check"></i>P2P 直连，画面低延迟同步</li>
              <li><i class="fas fa-check"></i>完整模拟鼠标与键盘输入</li>
              <li><i class="fas fa-check"></i>被控方拥有最高权限，可随时中断</li>
            </ul>
          </div>
          <div class="visual reveal">
            <div class="stage stage--wide" ref="remoteStage"></div>
            <p class="stage-tip"><i class="fas fa-mouse-pointer"></i> 移动鼠标操控光标 · 点击留下涟漪</p>
          </div>
        </div>
      </section>

      <!-- ================= 系统功能 ================= -->
      <section id="features" class="section hairline">
        <div class="section-inner">
          <header class="section-head reveal">
            <span class="tag">CAPABILITIES</span>
            <h2>系统功能，<span class="grad">全链路可控</span></h2>
            <p>多进程架构、虚拟线程与本地加密存储，把性能与安全同时握在手里。</p>
          </header>

          <div class="feature-grid">
            <article
              v-for="(item, index) in features"
              :key="item.title"
              class="feature-card reveal"
              :style="{ '--d': `${index * 60}ms` }"
              @pointermove="trackPointer"
            >
              <span class="feature-icon"><i :class="item.icon"></i></span>
              <h3>{{ item.title }}</h3>
              <p>{{ item.desc }}</p>
            </article>
          </div>
        </div>
      </section>

      <!-- ================= 技术架构 ================= -->
      <section id="tech" class="section hairline">
        <div class="section-inner">
          <header class="section-head reveal">
            <span class="tag">ARCHITECTURE</span>
            <h2>技术架构，<span class="grad">一层层搭起来</span></h2>
            <p>从渲染层到消息中间件，每个环节都为“快”与“稳”让路。</p>
          </header>

          <div class="tech-grid">
            <div
              v-for="(item, index) in techStack"
              :key="item.name"
              class="tech reveal"
              :style="{ '--d': `${index * 50}ms` }"
              @pointermove="trackPointer"
            >
              <i :class="item.icon"></i>
              <div class="tech-text">
                <strong>{{ item.name }}</strong>
                <span>{{ item.desc }}</span>
              </div>
            </div>
          </div>
        </div>
      </section>
    </main>

    <!-- ================= 页脚 ================= -->
    <footer id="footer" class="footer">
      <div class="footer-inner">
        <div class="footer-about">
          <div class="brand brand--footer">
            <img src="@/img/头像.png" alt="EIM" class="brand-logo" />
            <span class="brand-name">EIM<small>即时通讯平台</small></span>
          </div>
          <p>
            EIM即时通讯平台是一个基于现代Web技术构建的轻量级通讯解决方案，采用前沿技术实现高效安全的消息传递
          </p>
        </div>

        <div class="footer-col">
          <h3 class="footer-title">技术支撑</h3>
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
            <li><a href="https://flutter.cn/" target="_blank" class="footer-link">
              <i class="fas fa-mobile-screen-button" style="color: #027DFD;"></i> Flutter
            </a></li>
          </ul>
        </div>

        <div class="footer-col">
          <h3>联系我</h3>
          <ul>
            <li><a href="mailto:CyanRanye@163.com"><i class="fas fa-envelope"></i> 网易邮箱</a></li>
            <li><a href="tencent://message/?uin=3284701953&Site=&Menu=yes"><i class="fab fa-qq"></i> QQ</a></li>
            <li><router-link to="/login"><i class="fas fa-arrow-right-to-bracket"></i> Web 端登录</router-link></li>
          </ul>
        </div>
      </div>

      <div class="copyright">Copyright &copy; EIM即时通讯平台 · 保留所有权利</div>
    </footer>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { request } from '@/api/request.js'
import { createHeroScene } from '@/three/heroScene.js'
import { createLiveScene } from '@/three/liveScene.js'
import { createVoiceScene } from '@/three/voiceScene.js'
import { createRemoteScene } from '@/three/remoteScene.js'
import { createNetworkScene } from '@/three/networkScene.js'

const heroStage = ref(null)
const networkStage = ref(null)
const liveStage = ref(null)
const voiceStage = ref(null)
const remoteStage = ref(null)

const menuOpen = ref(false)
const scrolled = ref(false)
const platform = ref('windows')
/** 官网公开下载：后端返回最新 PC / APP 安装包元数据 */
const pcPackage = ref(null)
const appPackage = ref(null)

function formatBytes(bytes) {
  const value = Number(bytes) || 0
  if (value <= 0) return '未知大小'
  const units = ['B', 'KB', 'MB', 'GB']
  let size = value
  let index = 0
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024
    index++
  }
  return `${size.toFixed(index === 0 ? 0 : 1)} ${units[index]}`
}

async function loadLatestPackages() {
  try {
    pcPackage.value = await request.get('/public/client-packages/latest?channel=PC')
  } catch (e) {
    pcPackage.value = null
  }
  try {
    appPackage.value = await request.get('/public/client-packages/latest?channel=APP')
  } catch (e) {
    appPackage.value = null
  }
}

const navItems = [
  { id: 'download', label: '客户端下载' },
  { id: 'network', label: '多节点' },
  { id: 'rtc', label: 'RTC直播' },
  { id: 'phone', label: '高清通话' },
  { id: 'remote', label: '远程控屏' },
  { id: 'features', label: '系统功能' },
  { id: 'footer', label: '关于我们' },
]

const platforms = [
  { id: 'windows', label: 'Windows', icon: 'fab fa-windows' },
  { id: 'android', label: 'Android', icon: 'fab fa-android' },
]

const features = [
  {
    icon: 'fas fa-layer-group',
    title: '独立进程',
    desc: '每个窗口独立进程运行，数据互不共用，可同时登录多个账号。',
  },
  {
    icon: 'fas fa-memory',
    title: '智能内存管理',
    desc: '窗口隐藏时自动回收内存，长时间在线也不会越用越卡。',
  },
  {
    icon: 'fas fa-bolt',
    title: '虚拟线程',
    desc: '每个 IO 独立线程调度，消息收发与文件传输互不阻塞。',
  },
  {
    icon: 'fas fa-desktop',
    title: '屏幕共享',
    desc: '基于 desktopCapturer 采集画面，把窗口或整屏推给对面。',
  },
  {
    icon: 'fas fa-lock',
    title: '本地化存储',
    desc: '用户配置加密落盘，多窗口之间数据实时同步。',
  },
  {
    icon: 'fas fa-sliders-h',
    title: '系统设置',
    desc: '消息通知、内存策略、权限管理，都可按习惯调整。',
  },
]

const techStack = [
  { icon: 'fab fa-react', name: 'Electron', desc: '原生桌面容器' },
  { icon: 'fas fa-bolt', name: 'Vue 3', desc: '响应式渲染层' },
  { icon: 'fas fa-cube', name: 'SpringCloud', desc: '微服务后端' },
  { icon: 'fas fa-memory', name: 'Redis', desc: '会话与缓存' },
  { icon: 'fas fa-rocket', name: 'RocketMQ', desc: '消息队列' },
  { icon: 'fas fa-network-wired', name: 'WebRTC', desc: '实时音视频' },
  { icon: 'fas fa-sitemap', name: 'Nacos', desc: '注册与配置中心' },
  { icon: 'fas fa-tower-broadcast', name: 'mediasoup', desc: 'SFU 媒体转发' },
]

/* ============================================================
 * 交互与生命周期
 * ============================================================ */

let revealObserver = null
let revealSweepOff = null
let stageSweepOff = null
const stageObservers = []
const stageInstances = []
const stageSweep = []

function initReveal() {
  const items = [...document.querySelectorAll('.home .reveal')]
  const show = (el) => {
    el.classList.add('in')
    revealObserver?.unobserve(el)
  }

  if (!('IntersectionObserver' in window)) {
    items.forEach(show)
    return
  }

  revealObserver = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (entry.isIntersecting) show(entry.target)
      }
    },
    { threshold: 0.08, rootMargin: '0px 0px -4% 0px' }
  )

  items.forEach((el) => revealObserver.observe(el))

  // 兜底：锚点跳转 / 拖动滚动条 / 无渲染帧的环境下，
  // IntersectionObserver 可能来不及回调，这里按几何位置再扫一遍。
  let ticking = false
  const sweep = () => {
    ticking = false
    const limit = window.innerHeight * 0.96
    for (const el of items) {
      if (el.classList.contains('in')) continue
      const r = el.getBoundingClientRect()
      if (r.height > 0 && r.top < limit && r.bottom > 0) show(el)
    }
  }
  const onSweep = () => {
    if (ticking) return
    ticking = true
    requestAnimationFrame(sweep)
  }

  window.addEventListener('scroll', onSweep, { passive: true })
  window.addEventListener('resize', onSweep)
  sweep()

  revealSweepOff = () => {
    window.removeEventListener('scroll', onSweep)
    window.removeEventListener('resize', onSweep)
  }
}

/**
 * WebGL 场景按需初始化：进入视口附近才创建，离开视口暂停渲染，
 * 既保证首屏速度，也避免多个画布同时跑帧。
 */
function initStages() {
  const defs = [
    { el: heroStage.value, factory: createHeroScene },
    { el: networkStage.value, factory: createNetworkScene },
    { el: liveStage.value, factory: createLiveScene },
    { el: voiceStage.value, factory: createVoiceScene },
    { el: remoteStage.value, factory: createRemoteScene },
  ]

  for (const def of defs) {
    if (!def.el) continue

    let instance = null
    const ensure = (visible) => {
      if (visible && !instance) {
        try {
          instance = def.factory(def.el)
          if (instance) stageInstances.push(instance)
        } catch (err) {
          console.warn('[HomePage] 场景初始化失败', err)
        }
      }
      if (instance) instance.setActive(visible)
    }

    const observer = new IntersectionObserver(
      (entries) => ensure(entries[0].isIntersecting),
      { rootMargin: '220px 0px' }
    )

    observer.observe(def.el)
    stageObservers.push(observer)

    // 与 reveal 相同的兜底逻辑
    stageSweep.push(() => {
      const r = def.el.getBoundingClientRect()
      ensure(r.top < window.innerHeight + 240 && r.bottom > -240)
    })
  }

  const runSweep = () => stageSweep.forEach((fn) => fn())
  runSweep()
  let ticking = false
  const onSweep = () => {
    if (ticking) return
    ticking = true
    requestAnimationFrame(() => {
      ticking = false
      runSweep()
    })
  }
  window.addEventListener('scroll', onSweep, { passive: true })
  window.addEventListener('resize', onSweep)
  stageSweepOff = () => {
    window.removeEventListener('scroll', onSweep)
    window.removeEventListener('resize', onSweep)
  }
}

function destroyStages() {
  stageObservers.forEach((observer) => observer.disconnect())
  stageObservers.length = 0
  stageInstances.forEach((instance) => instance.dispose())
  stageInstances.length = 0
}

function trackPointer(event) {
  const target = event.currentTarget
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}

function scrollToSection(id) {
  menuOpen.value = false
  const el = document.getElementById(id)
  if (!el) return
  const top = el.getBoundingClientRect().top + window.scrollY - 74
  window.scrollTo({ top, behavior: 'smooth' })
}

function scrollDown() {
  window.scrollTo({ top: window.innerHeight - 80, behavior: 'smooth' })
}

function onScroll() {
  scrolled.value = window.scrollY > 16
}

onMounted(() => {
  document.body.style.overflowX = 'hidden'
  document.body.style.background = '#ffffff'

  window.addEventListener('scroll', onScroll, { passive: true })
  onScroll()
  loadLatestPackages()

  // 等首帧渲染完成再挂载 WebGL，避免阻塞首次绘制
  requestAnimationFrame(() => {
    initReveal()
    initStages()
  })
})

onBeforeUnmount(() => {
  document.body.style.overflowX = ''
  document.body.style.background = ''
  window.removeEventListener('scroll', onScroll)

  revealSweepOff?.()
  revealSweepOff = null
  stageSweepOff?.()
  stageSweepOff = null
  stageSweep.length = 0

  if (revealObserver) {
    revealObserver.disconnect()
    revealObserver = null
  }
  destroyStages()
})
</script>

<style scoped>
.home {
  /* 全站只用蓝 / 白两个色系，不掺灰、不掺黑 */
  --blue-50: #f4faff;
  --blue-100: #e4f4ff;
  --blue-200: #c9e8fd;
  --blue-300: #9fd6f8;
  --cyan: #38bdf8;
  --blue: #0ea5e9;
  --deep: #0277bd;
  --navy: #0a4a7a;
  --line: rgba(2, 119, 189, 0.13);
  --line-strong: rgba(2, 119, 189, 0.32);
  --text: #0a4a7a;
  --muted: #4a7fa5;

  position: relative;
  min-height: 100vh;
  background:
    radial-gradient(940px 620px at 84% -8%, rgba(56, 189, 248, 0.2), transparent 62%),
    radial-gradient(860px 580px at 0% 16%, rgba(14, 165, 233, 0.13), transparent 64%),
    radial-gradient(760px 520px at 100% 62%, rgba(147, 197, 253, 0.16), transparent 66%),
    linear-gradient(180deg, #ffffff 0%, #eff8ff 34%, #eaf6ff 62%, #ffffff 100%);
  color: var(--text);
  overflow-x: clip;
}

/* ---------------- 背景装饰 ---------------- */
.fx-grid {
  position: fixed;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(2, 119, 189, 0.055) 1px, transparent 1px),
    linear-gradient(90deg, rgba(2, 119, 189, 0.055) 1px, transparent 1px);
  background-size: 72px 72px;
  mask-image: radial-gradient(circle at 50% 28%, #000 8%, transparent 74%);
  -webkit-mask-image: radial-gradient(circle at 50% 28%, #000 8%, transparent 74%);
}

.fx-aura {
  position: fixed;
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
  50% { transform: translate3d(-40px, 30px, 0) scale(1.12); }
}

main,
.site-nav,
.footer {
  position: relative;
  z-index: 1;
}

/* ---------------- 导航 ---------------- */
.site-nav {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 60;
  padding: 0 6%;
  border-bottom: 1px solid transparent;
  transition: background 0.35s ease, border-color 0.35s ease, box-shadow 0.35s ease;
}

.site-nav.is-scrolled {
  background: rgba(255, 255, 255, 0.82);
  border-bottom-color: var(--line);
  backdrop-filter: blur(18px) saturate(140%);
  -webkit-backdrop-filter: blur(18px) saturate(140%);
  box-shadow: 0 10px 30px -24px rgba(2, 119, 189, 0.6);
}

.nav-inner {
  max-width: 1180px;
  margin: 0 auto;
  padding: 0.85rem 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 2rem;
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 0.7rem;
  text-decoration: none;
  color: var(--text);
  cursor: pointer;
}

.brand-logo {
  display: block;
  width: 46px;
  height: 46px;
  flex: 0 0 46px;
  object-fit: contain;
  object-position: center;
  background: transparent;
  border-radius: 0;
  box-shadow: none;
  transform: scale(1.14);
  transform-origin: center;
  user-select: none;
  -webkit-user-drag: none;
  filter: drop-shadow(0 6px 10px rgba(2, 119, 189, 0.22));
}

.brand-name {
  display: flex;
  flex-direction: column;
  font-size: 1.16rem;
  font-weight: 800;
  letter-spacing: 0.02em;
  line-height: 1.15;
}

.brand-name small {
  font-size: 0.68rem;
  font-weight: 500;
  letter-spacing: 0.14em;
  color: var(--muted);
}

.menu-links {
  display: flex;
  align-items: center;
  gap: 1.45rem;
}

.menu-link {
  position: relative;
  padding: 0.35rem 0;
  border: none;
  background: none;
  color: var(--muted);
  font-size: 0.9rem;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.25s ease;
}

.menu-link::after {
  content: '';
  position: absolute;
  left: 0;
  bottom: -2px;
  width: 0;
  height: 2px;
  border-radius: 2px;
  background: linear-gradient(90deg, var(--blue), transparent);
  transition: width 0.3s ease;
}

.menu-link:hover {
  color: var(--deep);
}

.menu-link:hover::after {
  width: 100%;
}

.nav-cta {
  padding: 0.6rem 1.1rem;
  border-radius: 10px;
  border: 1px solid rgba(2, 119, 189, 0.24);
  background: #fff;
  color: var(--deep);
  font-size: 0.86rem;
  font-weight: 600;
  text-decoration: none;
  transition: all 0.25s ease;
}

.nav-cta:hover {
  border-color: var(--blue);
  box-shadow: 0 8px 20px -14px rgba(2, 119, 189, 0.9);
  transform: translateY(-1px);
}

.nav-toggle {
  display: none;
  flex-direction: column;
  gap: 5px;
  padding: 8px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  cursor: pointer;
}

.nav-toggle span {
  display: block;
  width: 18px;
  height: 1.5px;
  background: var(--navy);
  transition: transform 0.3s ease, opacity 0.3s ease;
}

.nav-toggle.is-open span:nth-child(1) { transform: translateY(6.5px) rotate(45deg); }
.nav-toggle.is-open span:nth-child(2) { opacity: 0; }
.nav-toggle.is-open span:nth-child(3) { transform: translateY(-6.5px) rotate(-45deg); }

/* ---------------- 通用 ---------------- */
.section {
  padding: 6.5rem 6%;
  scroll-margin-top: 80px;
}

.section.hairline {
  border-top: 1px solid rgba(2, 119, 189, 0.07);
}

.section-inner {
  max-width: 1180px;
  margin: 0 auto;
}

.section-head {
  max-width: 700px;
  margin-bottom: 3.2rem;
}

.section-head h2,
.copy h2 {
  font-size: clamp(1.95rem, 3.4vw, 2.75rem);
  line-height: 1.22;
  letter-spacing: -0.02em;
  margin: 0.9rem 0 1rem;
  color: var(--navy);
}

.section-head p,
.copy .intro {
  color: var(--muted);
  font-size: 1.02rem;
  line-height: 1.85;
}

.grad {
  background: linear-gradient(100deg, #38bdf8, #0284c7 50%, #0a4a7a);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.tag {
  display: inline-block;
  font-size: 0.7rem;
  font-weight: 700;
  letter-spacing: 0.22em;
  color: var(--deep);
  text-transform: uppercase;
}

.tag::before {
  content: '';
  display: inline-block;
  width: 18px;
  height: 1px;
  margin-right: 0.6rem;
  vertical-align: middle;
  background: linear-gradient(90deg, transparent, var(--blue));
}

.split {
  display: grid;
  grid-template-columns: 1fr 1.05fr;
  gap: 3.6rem;
  align-items: center;
}

.split--flip .visual {
  order: -1;
}

.copy .checks {
  list-style: none;
  margin-top: 1.8rem;
  display: grid;
  gap: 0.85rem;
}

.copy .checks li {
  display: flex;
  align-items: flex-start;
  gap: 0.7rem;
  font-size: 0.95rem;
  color: #2f6b95;
  line-height: 1.65;
}

.copy .checks i {
  flex: none;
  margin-top: 0.32rem;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 0.55rem;
  color: #fff;
  background: linear-gradient(140deg, #38bdf8, #0277bd);
  box-shadow: 0 6px 14px -8px rgba(2, 119, 189, 0.9);
}

/* ---------------- 按钮 ---------------- */
.eim-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.55rem;
  padding: 0.95rem 1.55rem;
  border-radius: 12px;
  border: 1px solid transparent;
  font-size: 0.95rem;
  font-weight: 600;
  font-family: inherit;
  text-decoration: none;
  cursor: pointer;
  transition: transform 0.25s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.25s ease, background 0.25s ease,
    border-color 0.25s ease, color 0.25s ease;
}

.eim-btn--primary {
  background: linear-gradient(135deg, #38bdf8, #0277bd);
  color: #fff;
  box-shadow: 0 16px 32px -18px rgba(2, 119, 189, 0.95);
}

.eim-btn--primary:hover {
  transform: translateY(-3px);
  box-shadow: 0 22px 40px -20px rgba(2, 119, 189, 1);
  color: #fff;
}

.eim-btn--ghost {
  background: #fff;
  border-color: rgba(2, 119, 189, 0.22);
  color: var(--deep);
}

.eim-btn--ghost:hover {
  border-color: var(--blue);
  color: var(--deep);
  transform: translateY(-3px);
  box-shadow: 0 18px 34px -24px rgba(2, 119, 189, 0.9);
}

.eim-btn--wide {
  width: 100%;
  margin-top: 1.1rem;
}

.eim-btn i {
  font-size: 0.85em;
}

.text-link {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  margin-top: 0.9rem;
  color: var(--deep);
  font-size: 0.9rem;
  text-decoration: none;
  border-bottom: 1px solid rgba(2, 119, 189, 0.3);
  padding-bottom: 2px;
  transition: all 0.25s ease;
}

.text-link:hover {
  color: var(--navy);
  border-color: var(--navy);
  gap: 0.65rem;
}

/* ---------------- 首屏 ---------------- */
.hero {
  position: relative;
  min-height: 100vh;
  display: flex;
  align-items: center;
  padding: 8rem 6% 5rem;
}

.hero-inner {
  width: 100%;
  max-width: 1180px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 1.02fr 1fr;
  gap: 3rem;
  align-items: center;
}

.eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 0.6rem;
  padding: 0.42rem 0.9rem;
  border-radius: 999px;
  border: 1px solid rgba(2, 119, 189, 0.16);
  background: #fff;
  color: var(--deep);
  font-size: 0.76rem;
  letter-spacing: 0.06em;
  box-shadow: 0 12px 26px -22px rgba(2, 119, 189, 0.9);
}

.eyebrow .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--blue);
  box-shadow: 0 0 0 0 rgba(14, 165, 233, 0.45);
  animation: ping 2.4s ease-out infinite;
}

@keyframes ping {
  0% { box-shadow: 0 0 0 0 rgba(14, 165, 233, 0.45); }
  70% { box-shadow: 0 0 0 10px rgba(14, 165, 233, 0); }
  100% { box-shadow: 0 0 0 0 rgba(14, 165, 233, 0); }
}

.hero h1 {
  margin: 1.4rem 0 1.2rem;
  font-size: clamp(2.5rem, 5.2vw, 4.1rem);
  line-height: 1.08;
  letter-spacing: -0.035em;
  font-weight: 800;
  color: var(--navy);
}

.hero-copy > .intro {
  max-width: 33rem;
  color: var(--muted);
  font-size: 1.05rem;
  line-height: 1.85;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.9rem;
  margin-top: 2.1rem;
}

.hero-points {
  display: flex;
  flex-wrap: wrap;
  gap: 1.4rem;
  margin-top: 2.6rem;
  padding-top: 1.4rem;
  border-top: 1px solid var(--line);
  list-style: none;
  font-size: 0.86rem;
  color: var(--muted);
}

.hero-points li {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
}

.hero-points i {
  color: var(--blue);
  font-size: 0.85rem;
}

.scroll-cue {
  position: absolute;
  left: 50%;
  bottom: 1.6rem;
  transform: translateX(-50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.5rem;
  padding: 0;
  border: none;
  background: none;
  color: var(--muted);
  font-size: 0.72rem;
  letter-spacing: 0.18em;
  cursor: pointer;
  transition: color 0.25s ease;
}

.scroll-cue:hover {
  color: var(--deep);
}

.scroll-cue__line {
  position: relative;
  width: 1px;
  height: 34px;
  background: linear-gradient(180deg, transparent, rgba(2, 119, 189, 0.35));
  overflow: hidden;
}

.scroll-cue__line i {
  position: absolute;
  top: 0;
  left: 0;
  width: 1px;
  height: 12px;
  background: var(--blue);
  animation: cue-run 2s ease-in-out infinite;
}

@keyframes cue-run {
  0% { transform: translateY(-14px); opacity: 0; }
  40% { opacity: 1; }
  100% { transform: translateY(36px); opacity: 0; }
}

/* ---------------- 3D 舞台 ---------------- */
.visual,
.hero-visual {
  position: relative;
}

.stage {
  position: relative;
  width: 100%;
  border-radius: 26px;
  background: radial-gradient(circle at 50% 46%, rgba(224, 244, 255, 0.95), rgba(255, 255, 255, 0) 68%);
  cursor: grab;
  touch-action: pan-y;
  -webkit-tap-highlight-color: transparent;
}

.stage:active {
  cursor: grabbing;
}

.stage--square {
  aspect-ratio: 1 / 1;
  max-height: 560px;
}

.stage--wide {
  aspect-ratio: 4 / 3;
}

.stage::before {
  content: '';
  position: absolute;
  inset: 4%;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(56, 189, 248, 0.14), transparent 62%);
  filter: blur(18px);
  pointer-events: none;
  z-index: 0;
}

.stage::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 26px;
  border: 1px solid rgba(2, 119, 189, 0.1);
  box-shadow: inset 0 0 60px rgba(224, 244, 255, 0.7);
  pointer-events: none;
  z-index: 2;
}

.stage :deep(canvas) {
  z-index: 1;
}

.stage-tip {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0.45rem;
  margin-top: 0.9rem;
  font-size: 0.76rem;
  letter-spacing: 0.04em;
  color: #5f93b8;
}

.stage-tip i {
  color: var(--blue);
}

/* ---------------- 下载区 ---------------- */
.download-panel {
  position: relative;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 3rem;
  padding: 2.8rem;
  border-radius: 26px;
  border: 1px solid var(--line);
  background: #fff;
  box-shadow: 0 40px 80px -60px rgba(2, 119, 189, 0.55);
  overflow: hidden;
}

.download-panel::before {
  content: '';
  position: absolute;
  top: -1px;
  left: 8%;
  right: 8%;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(14, 165, 233, 0.6), transparent);
}

.download-panel::after {
  content: '';
  position: absolute;
  right: -18%;
  bottom: -55%;
  width: 460px;
  height: 460px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(201, 232, 253, 0.6), transparent 65%);
  pointer-events: none;
}

.download-head h2 {
  font-size: clamp(1.6rem, 2.6vw, 2.1rem);
  margin: 0.8rem 0 0.9rem;
  letter-spacing: -0.02em;
  color: var(--navy);
}

.download-head > p {
  color: var(--muted);
  line-height: 1.8;
  max-width: 26rem;
}

.download-points {
  display: flex;
  flex-wrap: wrap;
  gap: 1.3rem;
  margin-top: 1.6rem;
  font-size: 0.85rem;
  color: #2f6b95;
}

.download-points i {
  color: var(--blue);
  margin-right: 0.4rem;
}

.download-body {
  position: relative;
  z-index: 1;
  padding: 1.5rem;
  border-radius: 18px;
  border: 1px solid rgba(2, 119, 189, 0.1);
  background: var(--blue-50);
}

.tabs {
  display: flex;
  gap: 0.4rem;
  padding: 0.3rem;
  border-radius: 12px;
  background: #fff;
  border: 1px solid rgba(2, 119, 189, 0.1);
}

.tab {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
  padding: 0.62rem 0.5rem;
  border: 1px solid transparent;
  border-radius: 9px;
  background: none;
  color: var(--muted);
  font-size: 0.86rem;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.25s ease;
}

.tab:hover {
  color: var(--deep);
}

.tab.is-active {
  background: linear-gradient(140deg, rgba(56, 189, 248, 0.16), rgba(2, 119, 189, 0.08));
  border-color: rgba(2, 119, 189, 0.26);
  color: var(--deep);
  box-shadow: 0 8px 20px -16px rgba(2, 119, 189, 0.9);
}

.file-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  margin-top: 1.2rem;
  padding: 1rem 1.1rem;
  border-radius: 14px;
  border: 1px solid rgba(2, 119, 189, 0.12);
  background: #fff;
}

.file-main {
  display: flex;
  flex-direction: column;
  gap: 0.3rem;
  min-width: 0;
}

.file-main strong {
  font-size: 0.96rem;
  color: var(--navy);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-main span {
  font-size: 0.78rem;
  color: var(--muted);
}

.file-icon {
  font-size: 1.5rem;
  color: var(--blue);
}

.soon {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 2.2rem 1rem 1rem;
  color: var(--muted);
  text-align: center;
}

.soon i {
  font-size: 1.6rem;
  color: var(--blue);
  margin-bottom: 0.8rem;
}

/* ---------------- 功能卡片 ---------------- */
.feature-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(290px, 1fr));
  gap: 1.2rem;
}

.feature-card {
  position: relative;
  padding: 1.9rem 1.7rem;
  border-radius: 18px;
  border: 1px solid var(--line);
  background: #fff;
  overflow: hidden;
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1), border-color 0.35s ease, box-shadow 0.35s ease;
}

.feature-card::before {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(240px circle at var(--mx, 50%) var(--my, 50%), rgba(56, 189, 248, 0.16), transparent 68%);
  opacity: 0;
  transition: opacity 0.35s ease;
  pointer-events: none;
}

.feature-card::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  height: 2px;
  background: linear-gradient(90deg, transparent, rgba(14, 165, 233, 0.7), transparent);
  opacity: 0;
  transition: opacity 0.35s ease;
}

.feature-card:hover {
  transform: translateY(-6px);
  border-color: var(--line-strong);
  box-shadow: 0 30px 60px -44px rgba(2, 119, 189, 0.9);
}

.feature-card:hover::before,
.feature-card:hover::after {
  opacity: 1;
}

.feature-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 46px;
  height: 46px;
  margin-bottom: 1.2rem;
  border-radius: 13px;
  color: var(--deep);
  font-size: 1.1rem;
  background: linear-gradient(150deg, rgba(56, 189, 248, 0.16), rgba(2, 119, 189, 0.06));
  border: 1px solid rgba(2, 119, 189, 0.16);
  transition: color 0.3s ease, box-shadow 0.3s ease, transform 0.3s ease;
}

.feature-card:hover .feature-icon {
  color: #fff;
  background: linear-gradient(150deg, #38bdf8, #0277bd);
  transform: translateY(-2px);
  box-shadow: 0 14px 26px -14px rgba(2, 119, 189, 0.9);
}

.feature-card h3 {
  font-size: 1.08rem;
  margin-bottom: 0.7rem;
  letter-spacing: -0.01em;
  color: var(--navy);
}

.feature-card p {
  color: var(--muted);
  font-size: 0.9rem;
  line-height: 1.75;
}

/* ---------------- 技术栈 ---------------- */
.tech-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(230px, 1fr));
  gap: 0.9rem;
}

.tech {
  display: flex;
  align-items: center;
  gap: 0.9rem;
  padding: 1.05rem 1.15rem;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: #fff;
  transition: transform 0.3s ease, border-color 0.3s ease, box-shadow 0.3s ease;
}

.tech:hover {
  transform: translateY(-4px);
  border-color: var(--line-strong);
  box-shadow: 0 22px 44px -38px rgba(2, 119, 189, 0.9);
}

.tech > i {
  flex: none;
  width: 40px;
  height: 40px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  font-size: 1rem;
  color: var(--deep);
  background: var(--blue-50);
  border: 1px solid rgba(2, 119, 189, 0.12);
}

.tech-text {
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
  min-width: 0;
}

.tech-text strong {
  font-size: 0.95rem;
  font-weight: 600;
  color: var(--navy);
}

.tech-text span {
  font-size: 0.76rem;
  color: var(--muted);
}

/* ---------------- 页脚 ---------------- */
.footer {
  padding: 4.5rem 6% 2.2rem;
  border-top: 1px solid var(--line);
  background: linear-gradient(180deg, #e9f5ff, #f6fbff 62%, #ffffff);
  scroll-margin-top: 80px;
}

.footer-inner {
  max-width: 1180px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 1.6fr 1fr 1fr;
  gap: 3rem;
}

.brand--footer {
  margin-bottom: 1.1rem;
}

.footer-about p {
  max-width: 24rem;
  color: var(--muted);
  font-size: 0.9rem;
  line-height: 1.85;
}

.footer-col h3 {
  font-size: 0.82rem;
  font-weight: 600;
  letter-spacing: 0.14em;
  color: var(--navy);
  margin-bottom: 1.2rem;
  text-transform: uppercase;
}

.footer-col ul {
  list-style: none;
  display: grid;
  gap: 0.7rem;
}

.footer-col a {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  color: var(--muted);
  font-size: 0.9rem;
  text-decoration: none;
  transition: color 0.25s ease, transform 0.25s ease;
}

.footer-col a:hover {
  color: var(--deep);
  transform: translateX(3px);
}

.footer-col a i {
  font-size: 0.8rem;
  color: var(--blue);
}

.copyright {
  max-width: 1180px;
  margin: 3.2rem auto 0;
  padding-top: 1.6rem;
  border-top: 1px solid var(--line);
  text-align: center;
  font-size: 0.78rem;
  letter-spacing: 0.04em;
  color: #6d9fc4;
}

/* ---------------- 入场动画 ---------------- */
.reveal {
  opacity: 0;
  transform: translateY(26px);
  transition: opacity 0.75s cubic-bezier(0.22, 1, 0.36, 1), transform 0.75s cubic-bezier(0.22, 1, 0.36, 1);
  transition-delay: var(--d, 0ms);
}

.reveal.in {
  opacity: 1;
  transform: none;
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 1024px) {
  .hero-inner,
  .split {
    grid-template-columns: 1fr;
    gap: 2.6rem;
  }

  .split--flip .visual {
    order: 0;
  }

  .hero {
    padding-top: 7.5rem;
  }

  .stage--square {
    max-height: none;
    aspect-ratio: 4 / 3;
  }

  .download-panel {
    grid-template-columns: 1fr;
    gap: 2rem;
    padding: 2.2rem;
  }

  .footer-inner {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 900px) {
  .nav-toggle {
    display: inline-flex;
  }

  .menu-links {
    position: absolute;
    top: 100%;
    left: 4%;
    right: 4%;
    flex-direction: column;
    align-items: stretch;
    gap: 0.2rem;
    padding: 0;
    max-height: 0;
    overflow: hidden;
    border-radius: 16px;
    border: 1px solid transparent;
    background: rgba(255, 255, 255, 0.98);
    backdrop-filter: blur(18px);
    -webkit-backdrop-filter: blur(18px);
    transition: max-height 0.35s ease, padding 0.35s ease, border-color 0.35s ease;
  }

  .menu-links.is-open {
    max-height: 70vh;
    padding: 0.7rem;
    border-color: var(--line);
    box-shadow: 0 30px 60px -40px rgba(2, 119, 189, 0.7);
  }

  .menu-link {
    padding: 0.8rem 0.6rem;
    text-align: left;
    border-bottom: 1px solid rgba(2, 119, 189, 0.07);
  }

  .menu-link::after {
    display: none;
  }

  .nav-cta {
    margin-top: 0.7rem;
    text-align: center;
  }
}

@media (max-width: 640px) {
  .section {
    padding: 4.5rem 6%;
  }

  .hero {
    padding: 7rem 6% 4.5rem;
    min-height: auto;
  }

  .hero-actions .eim-btn {
    flex: 1 1 100%;
  }

  .hero-points {
    gap: 0.9rem;
  }

  .scroll-cue {
    display: none;
  }

  .download-panel {
    padding: 1.6rem;
  }

  .download-body {
    padding: 1.1rem;
  }

  .footer-inner {
    grid-template-columns: 1fr;
    gap: 2.2rem;
  }

  .feature-card {
    padding: 1.6rem 1.4rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .reveal {
    opacity: 1;
    transform: none;
    transition: none;
  }

  .fx-aura,
  .eyebrow .dot,
  .scroll-cue__line i {
    animation: none;
  }
}
</style>
