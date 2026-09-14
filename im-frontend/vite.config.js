import { fileURLToPath, URL } from 'node:url'

import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'
import basicSsl from '@vitejs/plugin-basic-ssl'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const apiTarget = env.VITE_API_TARGET || 'https://localhost:8443'
  const wssTarget = env.VITE_WSS_TARGET || 'wss://localhost:8443'
  // 开发环境开启 devtools
  // const isDev = mode === 'development'
  // 生产环境关闭 devtools
  const isDev = mode === 'production'

  return {
    plugins: [
      basicSsl(),
      vue(),
      ...(isDev ? [vueDevTools()] : []),
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      https: true,
      host: '0.0.0.0',
      port: 5173,
      proxy: {
        '/api': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
        '/wss': {
          target: wssTarget,
          ws: true,
          secure: false,
        },
        '/getWeather': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
        '/getLocation': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
        '/news': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
        '/uploads': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
      },
    },
  }
})