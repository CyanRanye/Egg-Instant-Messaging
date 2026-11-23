'use strict'

const fs = require('fs')
const path = require('path')
const https = require('https')
const { ipcMain, BrowserWindow, dialog, shell } = require('electron')
const state = require('./state')
const { showCustomDialog } = require('./dialog')
const { readStorage, writeStorage } = require('./storage')
const { requestScreenPermission, requestAudioPermission } = require('./permissions')

function getDownloadPath(window) {
    const downloadPath = state.settingsStore.get('downloadPath');
    if (!downloadPath) {
        showCustomDialog(window, {
            type: 'warning',
            title: '下载路径未设置',
            message: '请先配置默认下载路径',
            detail: '下载功能需要先设置默认保存位置。\n\n请前往「系统设置 > 文件与存储 > 默认下载路径」配置后再下载文件。',
            buttons: ['我知道了']
        });
        return null;
    }
    return downloadPath;
}

function registerDownloadIPCHandlers() {
    // 选择下载路径
    ipcMain.handle('select-download-path', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false }

        const result = await dialog.showOpenDialog(window, {
            title: '选择默认下载路径',
            properties: ['openDirectory', 'createDirectory']
        })

        if (result.canceled || result.filePaths.length === 0) {
            return { success: false }
        }

        return { success: true, path: result.filePaths[0] }
    })

    // 通过 URL 下载（浏览器下载管线）
    ipcMain.handle('download-file', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            // 发起下载
            const session = window.webContents.session;
            session.downloadURL(url);

            // 设置默认保存路径
            session.defaultSession.once('will-download', (ev, item) => {
                item.setSavePath(fullPath);

                // 保存任务引用
                state.downloadTasks.set(taskId, item);

                // 发送下载开始事件
                window.webContents.send('download-started', {
                    taskId,
                    filename: item.getFilename(),
                    totalBytes: item.getTotalBytes(),
                    savePath: fullPath
                });

                // 监听下载进度
                item.on('updated', (event, downloadState) => {
                    if (downloadState === 'interrupted') {
                        window.webContents.send('download-progress', {
                            taskId,
                            state: 'interrupted',
                            receivedBytes: item.getReceivedBytes(),
                            totalBytes: item.getTotalBytes(),
                            speed: 0
                        });
                    } else if (downloadState === 'progressing') {
                        // 计算下载速度
                        const receivedBytes = item.getReceivedBytes();
                        const totalBytes = item.getTotalBytes();
                        const speed = item.getReceivedBytesPerSecond();

                        window.webContents.send('download-progress', {
                            taskId,
                            state: 'progressing',
                            receivedBytes,
                            totalBytes,
                            speed
                        });
                    }
                });

                // 监听下载完成
                item.on('done', (event, downloadState) => {
                    state.downloadTasks.delete(taskId);

                    window.webContents.send('download-done', {
                        taskId,
                        state: downloadState,
                        savePath: item.getSavePath(),
                        filename: item.getFilename(),
                        totalBytes: item.getTotalBytes()
                    });
                });
            });

            return { success: true, taskId };
        } catch (error) {
            console.error('发起下载失败:', error);
            return { success: false, message: error.message };
        }
    });

    // 取消下载
    ipcMain.handle('cancel-download', (event, taskId) => {
        const item = state.downloadTasks.get(taskId);
        if (item) {
            item.cancel();
            state.downloadTasks.delete(taskId);
            return { success: true };
        }
        return { success: false, message: '未找到下载任务' };
    });

    // 打开文件所在文件夹
    ipcMain.handle('open-folder', (event, filePath) => {
        try {
            shell.showItemInFolder(filePath);
            return { success: true };
        } catch (error) {
            console.error('打开文件夹失败:', error);
            return { success: false, message: error.message };
        }
    });

    // 通过文件ID下载（携带认证信息，适用于 FileTransfer 组件）
    ipcMain.handle('download-file-by-id', async (event, { url, filename, accessToken }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            // 确保下载目录存在
            const dir = path.dirname(fullPath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            // 发送下载开始事件（通知 DownloadManager）
            window.webContents.send('download-started', {
                taskId,
                filename,
                totalBytes: 0,
                savePath: fullPath
            });

            // 使用 Node.js https 模块下载（支持自签名证书）
            const parsedUrl = new URL(url);

            const response = await new Promise((resolve, reject) => {
                const opts = {
                    hostname: parsedUrl.hostname,
                    port: parsedUrl.port,
                    path: parsedUrl.pathname + parsedUrl.search,
                    method: 'GET',
                    headers: { 'Authorization': `Bearer ${accessToken}` },
                    rejectUnauthorized: false
                };

                const req = https.request(opts, (res) => resolve(res));
                req.on('error', (err) => reject(err));
                req.end();
            });

            if (response.statusCode < 200 || response.statusCode >= 300) {
                window.webContents.send('download-done', {
                    taskId,
                    state: 'failed',
                    savePath: fullPath,
                    filename,
                    totalBytes: 0
                });
                return { success: false, message: `服务器返回 ${response.statusCode}` };
            }

            const totalBytes = parseInt(response.headers['content-length'] || '0');
            const writeStream = fs.createWriteStream(fullPath);
            let receivedBytes = 0;
            let lastTime = Date.now();
            let lastBytes = 0;

            await new Promise((resolve, reject) => {
                response.on('data', (chunk) => {
                    writeStream.write(chunk);
                    receivedBytes += chunk.length;

                    const now = Date.now();
                    const elapsed = (now - lastTime) / 1000;
                    let speed = 0;
                    if (elapsed >= 0.5) {
                        speed = Math.round((receivedBytes - lastBytes) / elapsed);
                        lastTime = now;
                        lastBytes = receivedBytes;
                    }

                    window.webContents.send('download-progress', {
                        taskId,
                        state: 'progressing',
                        receivedBytes,
                        totalBytes,
                        speed
                    });
                });

                response.on('end', () => {
                    writeStream.end();
                    resolve();
                });

                response.on('error', (err) => reject(err));
            });

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: fullPath,
                filename,
                totalBytes: receivedBytes
            });

            return { success: true, taskId, filename, savePath: fullPath, totalBytes: receivedBytes };
        } catch (error) {
            console.error('文件下载失败:', error);
            window.webContents.send('download-done', {
                taskId,
                state: 'failed',
                savePath: '',
                filename,
                totalBytes: 0
            });
            return { success: false, message: error.message };
        }
    });

    // 从 URL 下载文件（无需认证）
    ipcMain.handle('download-file-from-url', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            const dir = path.dirname(fullPath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            window.webContents.send('download-started', {
                taskId,
                filename,
                totalBytes: 0,
                savePath: fullPath
            });

            const parsedUrl = new URL(url);

            const response = await new Promise((resolve, reject) => {
                const opts = {
                    hostname: parsedUrl.hostname,
                    port: parsedUrl.port,
                    path: parsedUrl.pathname + parsedUrl.search,
                    method: 'GET',
                    rejectUnauthorized: false
                };

                const req = https.request(opts, (res) => resolve(res));
                req.on('error', (err) => reject(err));
                req.end();
            });

            if (response.statusCode < 200 || response.statusCode >= 300) {
                window.webContents.send('download-done', {
                    taskId,
                    state: 'failed',
                    savePath: fullPath,
                    filename,
                    totalBytes: 0
                });
                return { success: false, message: `服务器返回 ${response.statusCode}` };
            }

            const totalBytes = parseInt(response.headers['content-length'] || '0');
            const writeStream = fs.createWriteStream(fullPath);
            let receivedBytes = 0;
            let lastTime = Date.now();
            let lastBytes = 0;

            await new Promise((resolve, reject) => {
                response.on('data', (chunk) => {
                    writeStream.write(chunk);
                    receivedBytes += chunk.length;

                    const now = Date.now();
                    const elapsed = (now - lastTime) / 1000;
                    let speed = 0;
                    if (elapsed >= 0.5) {
                        speed = Math.round((receivedBytes - lastBytes) / elapsed);
                        lastTime = now;
                        lastBytes = receivedBytes;
                    }

                    window.webContents.send('download-progress', {
                        taskId,
                        state: 'progressing',
                        receivedBytes,
                        totalBytes,
                        speed
                    });
                });

                response.on('end', () => {
                    writeStream.end();
                    resolve();
                });

                response.on('error', (err) => reject(err));
            });

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: fullPath,
                filename,
                totalBytes: receivedBytes
            });

            return { success: true, taskId, filename, savePath: fullPath, totalBytes: receivedBytes };
        } catch (error) {
            console.error('文件下载失败:', error);
            window.webContents.send('download-done', {
                taskId,
                state: 'failed',
                savePath: '',
                filename,
                totalBytes: 0
            });
            return { success: false, message: error.message };
        }
    });

    // 视频录制保存
    ipcMain.handle('start-recording', async (event, options = {}) => {
        try {
            const window = BrowserWindow.fromWebContents(event.sender);
            if (!window) throw new Error('无法找到窗口');

            // 一次性请求所有需要的权限
            const storage = readStorage();
            let permissionsGranted = true;

            // 屏幕捕捉权限
            if (!storage.screenCaptureGranted) {
                permissionsGranted = await requestScreenPermission(window);
                if (permissionsGranted) {
                    storage.screenCaptureGranted = true;
                    writeStorage(storage);
                }
            }

            // 如果是系统音频，需要额外权限
            if (options.audioSource === 'system' && !storage.audioCaptureGranted) {
                permissionsGranted = await requestAudioPermission(window);
                if (permissionsGranted) {
                    storage.audioCaptureGranted = true;
                    writeStorage(storage);
                }
            }

            if (!permissionsGranted) {
                throw new Error('用户拒绝了必要的权限');
            }

            return { success: true };
        } catch (error) {
            throw new Error(`开始录制失败: ${error.message}`);
        }
    });

    ipcMain.handle('stop-recording', async (event) => {
        return { success: true };
    });

    ipcMain.handle('save-recording', async (event, buffer) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) throw new Error('无法找到窗口');

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        try {
            const filename = `screen-recording-${Date.now()}.webm`;
            const filePath = path.join(downloadPath, filename);

            const dir = path.dirname(filePath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            const videoBuffer = Buffer.from(buffer);
            fs.writeFileSync(filePath, videoBuffer);

            const taskId = `rec-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: filePath,
                filename,
                totalBytes: videoBuffer.length
            });

            return { success: true, filePath, filename, totalBytes: videoBuffer.length, taskId };
        } catch (error) {
            throw new Error(`保存视频失败: ${error.message}`);
        }
    });
}

module.exports = { registerDownloadIPCHandlers }
