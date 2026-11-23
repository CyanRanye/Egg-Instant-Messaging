'use strict'

const path = require('path')
const { BrowserWindow, ipcMain } = require('electron')

// 自定义弹窗系统
function showCustomDialog(parentWindow, options = {}) {
    return new Promise((resolve) => {
        const {
            type = 'info',
            title = '',
            message = '',
            detail = '',
            buttons = ['确定']
        } = options;

        // 计算弹窗尺寸
        const lineCount = (detail.match(/\n/g) || []).length + 1;
        const detailHeight = Math.min(Math.max(lineCount * 22, 0), 300);
        const dialogWidth = 420;
        const dialogHeight = 130 + detailHeight + (buttons.length > 2 ? 0 : 0);

        const dialogWindow = new BrowserWindow({
            width: dialogWidth,
            height: dialogHeight,
            parent: parentWindow || undefined,
            modal: true,
            frame: false,
            resizable: false,
            show: false,
            transparent: false,
            backgroundColor: '#ffffff',
            skipTaskbar: true,
            webPreferences: {
                nodeIntegration: false,
                contextIsolation: true,
                devTools: false,
                preload: path.join(__dirname, '..', 'dialog-preload.js')
            }
        });

        // 居中于父窗口
        if (parentWindow) {
            const parentBounds = parentWindow.getBounds();
            const x = Math.round(parentBounds.x + (parentBounds.width - dialogWidth) / 2);
            const y = Math.round(parentBounds.y + (parentBounds.height - dialogHeight) / 2);
            dialogWindow.setPosition(x, y);
        } else {
            dialogWindow.center();
        }

        dialogWindow.loadFile(path.join(__dirname, '..', 'dialog.html'));

        // 等待渲染进程就绪
        ipcMain.once('custom-dialog-ready', () => {
            dialogWindow.show();
            dialogWindow.webContents.send('custom-dialog-data', { type, title, message, detail, buttons });
        });

        // 监听用户响应
        ipcMain.once('custom-dialog-response', (event, responseIndex) => {
            resolve(responseIndex);
            dialogWindow.destroy();
        });

        // 窗口被关闭（如Alt+F4）时默认返回取消
        dialogWindow.on('closed', () => {
            resolve(buttons.length > 1 ? 1 : 0); // 多按钮时返回第二个（取消），单按钮返回0
        });
    });
}

module.exports = { showCustomDialog }
