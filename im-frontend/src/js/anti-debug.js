/**
 * 防调试脚本
 * 拦截 F12 / Ctrl+Shift+I(J,C) / Ctrl+U 等调试快捷键
 * 检测 DevTools 打开（窗口尺寸差 + debugger 执行耗时）后触发无限 debugger 干扰
 */


// true  = 开启（所有环境生效，含本地 vite dev）
// false = 关闭（完全禁用本脚本）
const ANTI_DEBUG_ENABLED = false

const ENABLED = ANTI_DEBUG_ENABLED

if (ENABLED) {
  // ---------- 拦截调试快捷键 ----------
  document.addEventListener(
    'keydown',
    (e) => {
      const key = e.key.toUpperCase()
      const isDevShortcut =
        e.key === 'F12' ||
        (e.ctrlKey && e.shiftKey && ['I', 'J', 'C'].includes(key)) ||
        (e.ctrlKey && key === 'U')
      if (isDevShortcut) {
        e.preventDefault()
        e.stopPropagation()
        return false
      }
    },
    true // capture 阶段拦截，避免被业务代码吞掉
  )

  // ---------- 检测 DevTools 并触发无限 debug ----------
  let infiniteDebugStarted = false

  const startInfiniteDebug = () => {
    if (infiniteDebugStarted) return
    infiniteDebugStarted = true
    // 无限 debugger：DevTools 打开时反复暂停，干扰调试
    setInterval(() => {
      debugger
    }, 100)
  }

  // 窗口尺寸差检测（DevTools 停靠时 outer 与 inner 差值变大）
  // 普通窗口缩放时 outer 与 inner 同步变化、差值基本不变，不会误报
  const detectBySize = () => {
    if (
      window.outerWidth - window.innerWidth > 200 ||
      window.outerHeight - window.innerHeight > 200
    ) {
      startInfiniteDebug()
    }
  }
  window.addEventListener('resize', detectBySize)
  detectBySize()

  // debugger 耗时检测（DevTools 打开时 debugger 语句会暂停，耗时显著增加）
  const detectByDebugger = () => {
    const start = performance.now()
    debugger
    return performance.now() - start > 100
  }
  setInterval(() => {
    if (detectByDebugger()) startInfiniteDebug()
  }, 2000)
}
