import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import pinia from './stores'
import './css/bootstrap.min.css'
import './css/sweetalert2.min.css'
import './cdn-js/purify.min.js'
import './cdn-js/webRTC.js'
import './js/anti-debug.js'
import { isAndroidApp } from './js/common/env.js'

/* APP 端移动端适配层
 *
 * 只在 Android 套壳内加载。原因是这份样式会覆盖
 * PrivateChat / GroupChat 的双栏布局（压成单栏），
 * Web 端与 Electron 端必须保持原样，不能跟着生效。
 *
 * 用动态 import 而不是静态 import：Web 端连这个请求都不会发出，
 * 从加载层面就彻底隔离（样式表内部另有 html.app-shell 作用域兜底）。
 * 不阻塞应用挂载 —— 适配层晚一两帧到位不影响首屏。 */
if (isAndroidApp()) {
  import('./styles/app-mobile.css').catch((e) => {
    console.error('[APP] 移动端样式加载失败:', e)
  })
}

const app = createApp(App)

app.use(router)
app.use(pinia)

app.mount('#app')