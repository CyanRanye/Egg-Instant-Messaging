import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vitest/config'

/**
 * 单元测试配置（与 vite.config.js 分开：测试不需要 https 证书、devtools 与混淆插件）
 *
 * 环境用 jsdom：被测模块大量依赖 window / localStorage / CustomEvent / WebSocket 常量。
 */
export default defineConfig({
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    include: ['test/**/*.spec.js'],
    setupFiles: ['./test/setup.js'],
    // 每个用例后恢复被 spy / stub 的全局对象，避免用例之间串味
    restoreMocks: true,
    unstubGlobals: true,
    clearMocks: true,
  },
})
