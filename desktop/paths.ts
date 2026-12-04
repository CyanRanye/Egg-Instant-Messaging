/**
 * 资源路径收口
 *
 * 原实现里 8 处 `path.join(__dirname, '..', ...)` 依赖「lib/ 只有一层」这个隐含约定，
 * 编译产物改到 dist-electron/ 之后 `..` 会指向 dist-electron 而非应用根目录，
 * preload / dialog.html / splash.html / 图标会全部失效（表现为白窗口，不报编译错误）。
 *
 * 所以所有非 TS 资源统一从 app.getAppPath()（开发时=desktop/，打包后=app.asar 根）解析，
 * 只有编译产物（preload）才用 __dirname 定位。
 */
import path from 'node:path'
import { app } from 'electron'

/** 应用根目录：开发态是 desktop/，打包后是 resources/app.asar */
export function appRoot(): string {
    return app.getAppPath()
}

/** 主窗口 preload（编译产物） */
export function preloadScript(): string {
    // 用 __dirname 而非 appRoot：preload 与调用方同在 dist-electron 内，打包前后都成立
    return path.join(__dirname, 'preload.js')
}

/** 弹窗窗口 preload（编译产物） */
export function dialogPreloadScript(): string {
    return path.join(__dirname, 'dialog-preload.js')
}

/** 自定义弹窗页面 */
export function dialogHtml(): string {
    return path.join(appRoot(), 'dialog.html')
}

/** 启动过渡页 */
export function splashHtml(): string {
    return path.join(appRoot(), 'splash.html')
}

/** 托盘 / 窗口图标 */
export function iconPath(): string {
    return path.join(appRoot(), 'resources', 'icon.ico')
}
