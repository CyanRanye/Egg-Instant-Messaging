'use strict'

const { ipcMain, screen } = require('electron')
const inputSim = require('./input')
const rcMetrics = require('./rc-metrics') // RC-METRICS

// RC-METRICS: 记录主进程每个输入 IPC 的处理耗时（微秒）
function timed(type, fn) {
    const start = process.hrtime.bigint()
    try { fn() } catch (err) { /* ignore */ }
    rcMetrics.countIpc(type, Number(process.hrtime.bigint() - start) / 1000)
}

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
        timed('move', () => inputSim.mouseMove(x, y));
    });

    // 模拟鼠标点击
    ipcMain.on('rc-mouse-click', (event, { button, double }) => {
        timed('click', () => inputSim.mouseClick(button || 'left', double || false));
    });

    // 模拟鼠标按下
    ipcMain.on('rc-mouse-down', (event, { button }) => {
        timed('down', () => inputSim.mouseDown(button || 'left'));
    });

    // 模拟鼠标松开
    ipcMain.on('rc-mouse-up', (event, { button }) => {
        timed('up', () => inputSim.mouseUp(button || 'left'));
    });

    // 模拟鼠标滚轮（入参是浏览器原生 delta，换算与累加在 inputSim 内部完成）
    ipcMain.on('rc-mouse-scroll', (event, { deltaY, deltaX, deltaMode }) => {
        timed('scroll', () => inputSim.mouseScroll(deltaY || 0, deltaX || 0, deltaMode || 0));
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
        timed('key', () => {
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
    ipcMain.on('rc-key-down', (event, { key }) => {
        timed('key', () => inputSim.keyDown(key));
    });

    // 模拟键盘松开
    ipcMain.on('rc-key-up', (event, { key }) => {
        timed('key', () => inputSim.keyUp(key));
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
        timed('text', () => inputSim.typeString(text));
    });

    // RC-METRICS-START: 渲染端上报 / 手动落盘（测试后删除）
    ipcMain.on('rc-metrics-renderer', (event, data) => {
        rcMetrics.setRendererStats(data);
    });

    ipcMain.handle('rc-metrics-dump', () => {
        return { success: true, file: rcMetrics.dump('manual') };
    });
    // RC-METRICS-END
}

module.exports = { registerRemoteControlIPCHandlers }
