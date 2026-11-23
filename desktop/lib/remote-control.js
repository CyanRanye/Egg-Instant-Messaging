'use strict'

const { ipcMain, screen } = require('electron')
const inputSim = require('./input')

// 远程控制（rc-*）IPC：高频输入走单向 ipcMain.on，
// 渲染端 ipcRenderer.send，不产生 Promise/IPC 回包开销
function registerRemoteControlIPCHandlers() {
    // 获取屏幕尺寸
    ipcMain.handle('rc-get-screen-size', async () => {
        try {
            const primaryDisplay = screen.getPrimaryDisplay();
            const { width, height } = primaryDisplay.size;
            const scaleFactor = primaryDisplay.scaleFactor || 1;
            return {
                success: true,
                width,
                height,
                scaleFactor,
                physicalWidth: Math.round(width * scaleFactor),
                physicalHeight: Math.round(height * scaleFactor),
                displayId: String(primaryDisplay.id),
                bounds: primaryDisplay.bounds
            };
        } catch (err) {
            return { success: false, error: err.message, width: 1920, height: 1080, scaleFactor: 1, physicalWidth: 1920, physicalHeight: 1080 };
        }
    });

    // 模拟鼠标移动
    ipcMain.on('rc-mouse-move', (event, { x, y }) => {
        try { inputSim.mouseMove(x, y); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标点击
    ipcMain.on('rc-mouse-click', (event, { button, double }) => {
        try { inputSim.mouseClick(button || 'left', double || false); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标按下
    ipcMain.on('rc-mouse-down', (event, { button }) => {
        try { inputSim.mouseDown(button || 'left'); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标松开
    ipcMain.on('rc-mouse-up', (event, { button }) => {
        try { inputSim.mouseUp(button || 'left'); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标滚轮（入参是浏览器原生 delta，换算与累加在 inputSim 内部完成）
    ipcMain.on('rc-mouse-scroll', (event, { deltaY, deltaX, deltaMode }) => {
        try { inputSim.mouseScroll(deltaY || 0, deltaX || 0, deltaMode || 0); } catch (err) { /* ignore */ }
    });

    // 释放所有按下的键与鼠标按钮（需要等待结果，保留 invoke）
    ipcMain.handle('rc-release-all', async () => {
        try {
            await inputSim.releaseAll();
            return { success: true };
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 模拟键盘按键
    ipcMain.on('rc-key-tap', (event, { key, modifier }) => {
        try {
            if (modifier) {
                inputSim.keyDown(modifier);
                inputSim.keyTap(key);
                inputSim.keyUp(modifier);
            } else {
                inputSim.keyTap(key);
            }
        } catch (err) { /* ignore */ }
    });

    // 模拟键盘按下
    ipcMain.on('rc-key-down', (event, { key }) => {
        try { inputSim.keyDown(key); } catch (err) { /* ignore */ }
    });

    // 模拟键盘松开
    ipcMain.on('rc-key-up', (event, { key }) => {
        try { inputSim.keyUp(key); } catch (err) { /* ignore */ }
    });

    // 辅助进程眼中的物理像素信息（用于排查 DPI/多屏偏移）
    ipcMain.handle('rc-get-screen-info', async () => {
        try {
            return await inputSim.getScreenInfo();
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 获取鼠标位置
    ipcMain.handle('rc-get-mouse-pos', async () => {
        try {
            const pos = await inputSim.getMousePos();
            return { success: true, x: pos.x, y: pos.y };
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 输入文本
    ipcMain.on('rc-type-text', (event, { text }) => {
        try { inputSim.typeString(text); } catch (err) { /* ignore */ }
    });
}

module.exports = { registerRemoteControlIPCHandlers }
