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

/* APP 端移动端适配层 */
if (isAndroidApp()) {
  import('./styles/app-mobile.css').catch((e) => {
    console.error('[APP] 移动端样式加载失败:', e)
  })
}

const app = createApp(App)

app.use(router)
app.use(pinia)

app.mount('#app')