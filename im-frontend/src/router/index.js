import { createRouter, createWebHistory } from 'vue-router'

const DEFAULT_TITLE = 'EIM即时通讯平台'

/* ============================================================
 * Web 端路由
 * ============================================================ */
const routes = [
  {
    path: '/',
    name: 'home',
    component: () => import('@/views/HomePage.vue'),
    // guestOnly：游客可见页面，App.vue 不会为其发 refreshToken 引导请求
    meta: { title: DEFAULT_TITLE, guestOnly: true },
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login.vue'),
    meta: { title: '登录 - ' + DEFAULT_TITLE, guestOnly: true },
  },
  {
    path: '/email-login',
    name: 'email-login',
    redirect: '/login?mode=email',
    meta: { title: '邮箱登录 - ' + DEFAULT_TITLE, guestOnly: true },
  },
  {
    path: '/admin-login',
    name: 'admin-login',
    redirect: '/login?mode=admin',
    meta: { title: '管理员登录 - ' + DEFAULT_TITLE, guestOnly: true },
  },
  {
    path: '/admin',
    name: 'admin',
    component: () => import('@/views/admin/AdminLayout.vue'),
    meta: { title: '管理后台 - ' + DEFAULT_TITLE },
  },
  {
    path: '/register',
    name: 'register',
    redirect: '/login?mode=register',
    meta: { title: '注册 - ' + DEFAULT_TITLE, guestOnly: true },
  },
  {
    path: '/logging',
    name: 'logging',
    component: () => import('@/views/Loging.vue'),
    meta: { title: DEFAULT_TITLE },
  },
  {
    path: '/main',
    name: 'main',
    component: () => import('@/views/user/MainLayout.vue'),
    meta: { title: DEFAULT_TITLE },
  },
  {
    path: '/live-stream',
    name: 'live-stream',
    component: () => import('@/views/user/media/LiveStream.vue'),
    meta: { title: '直播 - ' + DEFAULT_TITLE },
  },
  {
    path: '/remote-control',
    name: 'remote-control',
    component: () => import('@/views/user/media/RemoteControl.vue'),
    meta: { title: '远程控制 - ' + DEFAULT_TITLE },
  },
  {
    path: '/screen-recorder',
    name: 'screen',
    component: () => import('@/views/user/media/ScreenRecorder.vue'),
    meta: { title: '屏幕录制 - ' + DEFAULT_TITLE },
  },
  {
    path: '/ai-chat',
    name: 'ai-chat',
    component: () => import('@/views/user/tools/AIChat.vue'),
    meta: { title: 'AI对话 - ' + DEFAULT_TITLE },
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

router.afterEach((to) => {
  if (to.meta && to.meta.title) {
    document.title = to.meta.title
  } else {
    document.title = DEFAULT_TITLE
  }
})

export default router