import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'
import basicSsl from '@vitejs/plugin-basic-ssl'
import { createRequire } from 'node:module'

/**
 * 生产构建代码混淆插件。
 */
const require = createRequire(import.meta.url)
/** 超过该体积(kb)的 chunk 跳过混淆：多为第三方 SDK，混淆收益低且易触发混淆器的病态耗时 */
const OBFUSCATE_MAX_KB = 400
const obfuscatorOptions = {
  compact: true,
  controlFlowFlattening: false,
  deadCodeInjection: false,
  debugProtection: false,
  disableConsoleOutput: false,
  identifierNamesGenerator: 'hexadecimal',
  log: false,
  renameGlobals: false,
  rotateStringArray: true,
  selfDefending: false,
  stringArray: true,
  stringArrayEncoding: ['base64'],
  stringArrayThreshold: 0.75,
  transformObjectKeys: false,
  unicodeEscapeSequence: false,
}

function obfuscatePlugin() {
  // 底层库是 vite-plugin-obfuscator 的嵌套依赖，从该包解析
  const pkgPath = require.resolve('vite-plugin-obfuscator/package.json')
  const pkgRequire = createRequire(pkgPath)
  const JavaScriptObfuscator = pkgRequire('javascript-obfuscator')
  return {
    name: 'local:obfuscate',
    apply: 'build',
    enforce: 'post',
    generateBundle(_options, bundle) {
      let obfuscated = 0
      let skipped = 0
      for (const chunk of Object.values(bundle)) {
        if (chunk.type !== 'chunk' || !chunk.code) continue
        // 跳过超大 chunk（trtc / three / chart.js 等第三方库）与 vendor 壳
        if (chunk.code.length / 1024 > OBFUSCATE_MAX_KB) {
          skipped++
          continue
        }
        try {
          chunk.code = JavaScriptObfuscator.obfuscate(chunk.code, obfuscatorOptions).getObfuscatedCode()
          obfuscated++
        } catch (e) {
          console.warn(`[obfuscate] 跳过 ${chunk.fileName}: ${e.message}`)
        }
      }
      console.log(`[obfuscate] 已混淆 ${obfuscated} 个 chunk，跳过 ${skipped} 个（超大/vendor）`)
    },
  }
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const apiTarget = env.VITE_API_TARGET || 'https://localhost:8443'
  const wssTarget = env.VITE_WSS_TARGET || 'wss://localhost:8443'
  const isProd = mode === 'production'
  // 开发环境开启 devtools
  // const isDev = mode === 'development'
  // 生产环境关闭 devtools
  const isDev = mode === 'production'

  return {
    plugins: [
      basicSsl(),
      vue(),
      ...(isDev ? [vueDevTools()] : []),
      // 混淆只在生产构建启用；开发模式跳过，避免热更新时反复混淆拖慢速度
      ...(isProd ? [obfuscatePlugin()] : []),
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
        '/uploads': {
          target: apiTarget,
          secure: false,
          changeOrigin: true,
        },
      },
    },
  }
})