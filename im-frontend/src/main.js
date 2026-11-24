import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import pinia from './stores'
import './css/bootstrap.min.css'
import '@fortawesome/fontawesome-free/css/fontawesome.min.css'
import '@fortawesome/fontawesome-free/css/solid.min.css'
import '@fortawesome/fontawesome-free/css/regular.min.css'
import '@fortawesome/fontawesome-free/css/brands.min.css'
import './cdn-js/purify.min.js'
import './cdn-js/webRTC.js'
import './js/anti-debug.js'
import { installExternalLinkGuard } from './js/common/external-link.js'

const app = createApp(App)

// 统一外链出口：站外链接一律新标签页（Electron 由主进程交给系统浏览器）
installExternalLinkGuard()

app.use(router)
app.use(pinia)

app.mount('#app')