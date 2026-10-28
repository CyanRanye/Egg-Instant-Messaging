/**
 * 百度地图 JS API 按需加载
 * ============================================================
 * 注意：不能直接注入 https://api.map.baidu.com/api?type=webgl&... 这个入口。
 * 该入口返回的引导脚本内部用 document.write 插入 getscript 和 bmap.css，
 * 只在 HTML 解析阶段同步执行才有效；用动态 <script async> 注入时浏览器会抛
 * "Failed to execute 'write' on 'Document': It isn't possible to write into a
 * document from an asynchronously-loaded external script..."，BMapGL 永远不会就绪。
 *
 * 因此这里直接加载 api 入口最终指向的 getscript（它加载后会自行注入 bmap.css）。
 */

const AK = 'x4zwPoVdcDLikk6831TfkGLLPJqQQGpz'
const API_SRC = `https://api.map.baidu.com/getscript?type=webgl&v=1.0&ak=${AK}&services=`
const SCRIPT_ID = 'bmapgl-api'

const DEFAULT_TIMEOUT = 8000
/** 脚本 onload 后等待 window.BMapGL 挂载的时间 */
const READY_TIMEOUT = 3000

/** 进程内只保留一个加载中的 Promise，避免重复注入 */
let loadPromise = null

function injectScript(src, timeoutMs) {
  return new Promise((resolve, reject) => {
    // 清理上次失败/超时残留的标签，避免重复执行
    const stale = document.getElementById(SCRIPT_ID)
    if (stale && stale.parentNode) stale.parentNode.removeChild(stale)

    const script = document.createElement('script')
    script.id = SCRIPT_ID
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

/** 等待脚本执行完成并把 BMapGL 挂到 window 上（脚本内容异常时 onload 也会触发） */
function waitForApi(timeoutMs) {
  return new Promise((resolve, reject) => {
    if (window.BMapGL) return resolve(window.BMapGL)
    const start = Date.now()
    const timer = setInterval(() => {
      if (window.BMapGL) {
        clearInterval(timer)
        resolve(window.BMapGL)
      } else if (Date.now() - start >= timeoutMs) {
        clearInterval(timer)
        reject(new Error('百度地图 API 未就绪'))
      }
    }, 30)
  })
}

/**
 * 确保百度地图 API 可用
 *
 * @param {object} [opts]
 * @param {number} [opts.timeout] 脚本加载超时（毫秒）
 * @returns {Promise<object>} window.BMapGL
 */
export function ensureBaiduMap({ timeout = DEFAULT_TIMEOUT } = {}) {
  if (typeof window === 'undefined') return Promise.reject(new Error('非浏览器环境'))
  if (window.BMapGL) return Promise.resolve(window.BMapGL)

  if (!loadPromise) {
    loadPromise = (async () => {
      // 强制内部资源走 https，避免 http 地址被浏览器按混合内容拦截
      window.BMAP_PROTOCOL = 'https'
      await injectScript(API_SRC, timeout)
      return waitForApi(READY_TIMEOUT)
    })().catch((e) => {
      // 不缓存失败结果：网络恢复后再次进入地图页应能重试
      loadPromise = null
      throw e
    })
  }

  return loadPromise
}

export default { ensureBaiduMap }
