/**
 * 百度地图 JS API 按需加载
 * ============================================================
 */

const AK = 'x4zwPoVdcDLikk6831TfkGLLPJqQQGpz'
const API_SRC = `https://api.map.baidu.com/api?type=webgl&v=1.0&ak=${AK}&s=1`

/** 依赖主 API 的扩展库；加载失败不阻断主图 */
const LIB_SRCS = [
  'https://api.map.baidu.com/library/GeoUtils/1.2/src/GeoUtils_min.js',
  'https://api.map.baidu.com/library/GeolocationControl/1.0/src/GeolocationControl_min.js',
]

const DEFAULT_TIMEOUT = 8000

/** 进程内只保留一个加载中的 Promise，避免重复注入 */
let loadPromise = null

function injectScript(src, timeoutMs) {
  return new Promise((resolve, reject) => {
    const script = document.createElement('script')
    script.src = src
    script.async = true

    let settled = false
    const cleanup = () => {
      script.onload = null
      script.onerror = null
      clearTimeout(timer)
    }

    const timer = setTimeout(() => {
      if (settled) return
      settled = true
      cleanup()
      // 超时后必须移除标签，否则网络恢复前它会一直挂起
      if (script.parentNode) script.parentNode.removeChild(script)
      reject(new Error(`加载超时(${timeoutMs}ms): ${src}`))
    }, timeoutMs)

    script.onload = () => {
      if (settled) return
      settled = true
      cleanup()
      resolve()
    }
    script.onerror = () => {
      if (settled) return
      settled = true
      cleanup()
      if (script.parentNode) script.parentNode.removeChild(script)
      reject(new Error(`加载失败: ${src}`))
    }

    document.head.appendChild(script)
  })
}

/**
 * 确保百度地图 API 可用
 *
 * @param {object} [opts]
 * @param {number} [opts.timeout] 单个脚本超时（毫秒）
 * @returns {Promise<object>} window.BMapGL
 */
export function ensureBaiduMap({ timeout = DEFAULT_TIMEOUT } = {}) {
  if (typeof window === 'undefined') return Promise.reject(new Error('非浏览器环境'))
  if (window.BMapGL) return Promise.resolve(window.BMapGL)

  if (!loadPromise) {
    loadPromise = (async () => {
      await injectScript(API_SRC, timeout)

      // 两个库都依赖主 API，必须等主 API onload 之后再串行注入
      for (const src of LIB_SRCS) {
        try {
          await injectScript(src, timeout)
        } catch (e) {
          // 扩展库缺失只影响区域判断/定位控件，主图仍可用
          console.warn('[map]', e.message)
        }
      }

      if (!window.BMapGL) throw new Error('百度地图 API 未就绪')
      return window.BMapGL
    })().catch((e) => {
      // 不缓存失败结果：网络恢复后再次进入地图页应能重试
      loadPromise = null
      throw e
    })
  }

  return loadPromise
}

export default { ensureBaiduMap }
