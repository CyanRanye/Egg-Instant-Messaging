import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import pinia from './stores'
import './css/bootstrap.min.css'
import './css/sweetalert2.min.css'
import '@fortawesome/fontawesome-free/css/fontawesome.min.css'
import '@fortawesome/fontawesome-free/css/solid.min.css'
import '@fortawesome/fontawesome-free/css/regular.min.css'
import '@fortawesome/fontawesome-free/css/brands.min.css'
import './cdn-js/purify.min.js'
import './cdn-js/webRTC.js'
import './js/anti-debug.js'

const app = createApp(App)

app.use(router)
app.use(pinia)

app.mount('#app')