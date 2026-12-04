/**
 * 统一外链出口
 *
 *  - Electron：交给主进程用系统默认浏览器打开
 *  - Web：在当前浏览器新开一个标签页
 *
 * 所有指向站外 http(s) 的 <a> 都由全局点击守卫接住，
 * 包括 v-html 渲染出来的消息内容里的链接，避免出现“点了以后当前页被替换”的情况。
 */

const ALLOWED_PROTOCOLS = ['http:', 'https:']

function parseUrl(url) {
  try {
    return new URL(url, window.location.href)
  } catch (e) {
    return null
  }
}

export function isExternalUrl(url) {
  const target = parseUrl(url)
  if (!target || !ALLOWED_PROTOCOLS.includes(target.protocol)) return false
  return target.origin !== window.location.origin
}

export function openExternal(url) {
  const target = parseUrl(url)
  if (!target || !ALLOWED_PROTOCOLS.includes(target.protocol)) return

  if (window.electronAPI && typeof window.electronAPI.openExternal === 'function') {
    window.electronAPI.openExternal(target.href)
    return
  }

  window.open(target.href, '_blank', 'noopener,noreferrer')
}

let installed = false

export function installExternalLinkGuard() {
  if (installed) return
  installed = true

  document.addEventListener('click', (event) => {
    if (event.defaultPrevented || event.button !== 0) return
    // 带修饰键的点击（新标签/新窗口/下载）交给浏览器默认行为
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return

    const anchor = event.target instanceof Element ? event.target.closest('a[href]') : null
    if (!anchor || anchor.hasAttribute('download')) return

    const href = anchor.getAttribute('href')
    if (!href || href.startsWith('#')) return
    if (!isExternalUrl(href)) return

    event.preventDefault()
    openExternal(href)
  }, true)
}
