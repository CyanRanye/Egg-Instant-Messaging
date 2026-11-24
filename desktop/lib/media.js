'use strict'

const { ipcMain, BrowserWindow, desktopCapturer } = require('electron')
const state = require('./state')
const { CONFIG } = require('./config')
const { showCustomDialog } = require('./dialog')
const { readStorage, writeStorage } = require('./storage')
const { requestScreenPermission } = require('./permissions')

// 屏幕捕捉 / 共享相关 IPC
function registerMediaIPCHandlers() {
    // 全局屏幕捕捉
    ipcMain.handle('get-sources', async (event, options = {}) => {
        if (!CONFIG.SCREEN_CAPTURE.ENABLED) {
            throw new Error('屏幕捕捉功能已禁用');
        }

        const storage = readStorage();

        // 检查是否已经授权过屏幕捕捉
        if (!storage.screenCaptureGranted) {
            const window = BrowserWindow.fromWebContents(event.sender);
            if (!window) throw new Error('无法找到窗口');

            const granted = await requestScreenPermission(window);
            if (!granted) {
                throw new Error('用户拒绝了屏幕捕捉权限');
            }
            storage.screenCaptureGranted = true;
            writeStorage(storage);
        }

        try {
            const sources = await desktopCapturer.getSources({
                types: options.types || ['screen', 'window'],
                // 默认不生成缩略图：1600x900 的缩略图会给每个窗口都截一张，开销很大；
                // 需要预览的调用方显式传 thumbnailSize
                thumbnailSize: options.thumbnailSize || { width: 0, height: 0 }
            });
            return sources;
        } catch (error) {
            throw new Error(`无法获取屏幕源: ${error.message}`);
        }
    });

    // 渲染进程调用 getDisplayMedia 前指定采集源与是否需要系统声
    // 主进程在 setDisplayMediaRequestHandler 中消费该记录，未指定时回退到主屏
    ipcMain.handle('screen-capture-prepare', (event, options = {}) => {
        state.pendingDisplaySources.set(event.sender.id, {
            sourceId: options.sourceId || null,
            audio: options.audio === true
        });
        return { success: true };
    });

    ipcMain.handle('confirm-screen-share', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return false

        try {
            const response = await showCustomDialog(window, {
                type: 'question',
                title: '屏幕共享请求',
                message: '是否允许此应用捕捉您的屏幕？',
                detail: '选择"允许"将让应用访问您的屏幕内容。',
                buttons: ['允许', '拒绝']
            })
            return response === 0
        } catch (err) {
            return false
        }
    })
}

module.exports = { registerMediaIPCHandlers }
