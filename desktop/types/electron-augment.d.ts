/**
 * 给 Electron 的 BrowserWindow 挂上项目自己的窗口标记。
 *
 * 原 JS 实现里 `mainWindow.eimWindow = {...}` 是运行时挂属性，
 * 这里通过「类 + 接口合并」让它在类型层面合法，避免全项目到处 `as any`。
 */
import type { WindowMeta } from './domain'

declare global {
    namespace Electron {
        interface BrowserWindow {
            eimWindow?: WindowMeta
        }
    }
}

export {}
