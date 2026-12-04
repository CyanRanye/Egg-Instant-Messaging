'use strict'

import { screen } from 'electron'
import inputSim from './input'
import { handle, on } from '../types/ipc'
import type { RcScreenSize } from '../types/ipc'

/**
 * 注入失败不应中断主进程：IPC 监听器里抛出的异常会冒泡成 uncaughtException，
 * 而主进程对 uncaughtException 的处理是直接退出应用。
 */
function safe(fn: () => void): void {
    try { fn() } catch (err) { /* ignore */ }
}

// 远程控制（rc-*）IPC：高频输入走单向 ipcMain.on，
// 渲染端 ipcRenderer.send，不产生 Promise/IPC 回包开销
export function registerRemoteControlIPCHandlers(): void {
    // 获取屏幕尺寸
    handle('rc-get-screen-size', async () => {
        try {
            const primaryDisplay = screen.getPrimaryDisplay();
            const { width, height } = primaryDisplay.size;
            const scaleFactor = primaryDisplay.scaleFactor || 1;
            const size: RcScreenSize = {
                success: true,
                width,
                height,
                scaleFactor,
                physicalWidth: Math.round(width * scaleFactor),
                physicalHeight: Math.round(height * scaleFactor),
                displayId: String(primaryDisplay.id),
                bounds: primaryDisplay.bounds
            };
            return size;
        } catch (err) {
            const fallback: RcScreenSize = {
                success: false,
                error: (err as Error).message,
                width: 1920,
                height: 1080,
                scaleFactor: 1,
                physicalWidth: 1920,
                physicalHeight: 1080
            };
            return fallback;
        }
    });

    // 模拟鼠标移动
    on('rc-mouse-move', (event, { x, y }) => {
        safe(() => inputSim.mouseMove(x, y));
    });

    // 模拟鼠标点击
    on('rc-mouse-click', (event, { button, double }) => {
        safe(() => inputSim.mouseClick(button || 'left', double || false));
    });

    // 模拟鼠标按下
    on('rc-mouse-down', (event, { button }) => {
        safe(() => inputSim.mouseDown(button || 'left'));
    });

    // 模拟鼠标松开
    on('rc-mouse-up', (event, { button }) => {
        safe(() => inputSim.mouseUp(button || 'left'));
    });

    // 模拟鼠标滚轮（入参是浏览器原生 delta，换算与累加在 inputSim 内部完成）
    on('rc-mouse-scroll', (event, { deltaY, deltaX, deltaMode }) => {
        safe(() => inputSim.mouseScroll(deltaY || 0, deltaX || 0, deltaMode || 0));
    });

    // 释放所有按下的键与鼠标按钮（需要等待结果，保留 invoke）
    handle('rc-release-all', async () => {
        try {
            await inputSim.releaseAll();
            return { success: true };
        } catch (err) {
            return { success: false, error: (err as Error).message };
        }
    });

    // 模拟键盘按键
    on('rc-key-tap', (event, { key, modifier }) => {
        safe(() => {
            if (modifier) {
                inputSim.keyDown(modifier);
                inputSim.keyTap(key);
                inputSim.keyUp(modifier);
            } else {
                inputSim.keyTap(key);
            }
        });
    });

    // 模拟键盘按下
    on('rc-key-down', (event, { key }) => {
        safe(() => inputSim.keyDown(key));
    });

    // 模拟键盘松开
    on('rc-key-up', (event, { key }) => {
        safe(() => inputSim.keyUp(key));
    });

    // 辅助进程眼中的物理像素信息（用于排查 DPI/多屏偏移）
    handle('rc-get-screen-info', async () => {
        try {
            return await inputSim.getScreenInfo();
        } catch (err) {
            return { success: false, error: (err as Error).message };
        }
    });

    // 获取鼠标位置
    handle('rc-get-mouse-pos', async () => {
        try {
            const pos = await inputSim.getMousePos();
            return { success: true, x: pos.x, y: pos.y };
        } catch (err) {
            return { success: false, error: (err as Error).message };
        }
    });

    // 输入文本
    on('rc-type-text', (event, { text }) => {
        safe(() => inputSim.typeString(text));
    });
}
