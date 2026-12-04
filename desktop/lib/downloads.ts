'use strict'

import fs from 'node:fs'
import path from 'node:path'
import https from 'node:https'
import type { IncomingMessage } from 'node:http'
import { app, BrowserWindow, dialog, shell } from 'electron'
import { state } from './state'
import { showCustomDialog } from './dialog'
import { readStorage, writeStorage } from './storage'
import { requestScreenPermission, requestAudioPermission } from './permissions'
import { handle, on, type SendMap } from '../types/ipc'
import type { DownloadResult, RecordingSaveResult } from '../types/ipc'

// 下载进度节流间隔：每个数据块都发 IPC 会把主进程和渲染进程一起拖慢
const PROGRESS_INTERVAL_MS = 200

function newTaskId(prefix = 'download'): string {
    return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`
}

// 窗口可能已关闭：向已销毁的 webContents 发送会抛异常并冒泡成 uncaughtException
function sendToWindow<K extends keyof SendMap>(
    window: BrowserWindow | null | undefined,
    channel: K,
    payload: SendMap[K]
): boolean {
    if (!window || window.isDestroyed() || window.webContents.isDestroyed()) return false
    try {
        window.webContents.send(channel, payload)
        return true
    } catch (e) {
        return false
    }
}

/**
 * 边收边写：写不动时暂停 response，等 drain 再继续
 * 避免大文件整个堆在内存里，也避免忽略背压导致内存无限增长
 */
function pipeResponseToFile(
    response: IncomingMessage,
    fullPath: string,
    onProgress?: (received: number) => void
): Promise<number> {
    return new Promise<number>((resolve, reject) => {
        const writeStream = fs.createWriteStream(fullPath)
        let received = 0
        let settled = false

        const fail = (err: Error): void => {
            if (settled) return
            settled = true
            try { response.destroy() } catch (e) { /* ignore */ }
            try { writeStream.destroy() } catch (e) { /* ignore */ }
            reject(err)
        }

        writeStream.on('error', fail)
        response.on('error', fail)
        // 连接被中途掐断时 'end' 不会触发，避免 Promise 永远挂着
        response.on('aborted', () => fail(new Error('下载已中断')))

        response.on('data', (chunk: Buffer) => {
            received += chunk.length
            if (onProgress) onProgress(received)
            if (!writeStream.write(chunk)) {
                response.pause()
                writeStream.once('drain', () => response.resume())
            }
        })

        response.on('end', () => {
            writeStream.end(() => {
                if (settled) return
                settled = true
                resolve(received)
            })
        })
    })
}

interface StreamUrlToFileOptions {
    window: BrowserWindow
    url: string
    filename: string
    accessToken?: string
    downloadPath: string
    taskId: string
}

// 通过 Node https 直连下载（支持自签名证书）；accessToken 可选
async function streamUrlToFile({
    window, url, filename, accessToken, downloadPath, taskId
}: StreamUrlToFileOptions): Promise<DownloadResult> {
    const fullPath = path.join(downloadPath, filename)
    await fs.promises.mkdir(path.dirname(fullPath), { recursive: true })

    sendToWindow(window, 'download-started', { taskId, filename, totalBytes: 0, savePath: fullPath })

    const parsedUrl = new URL(url)
    const headers: Record<string, string> = {}
    if (accessToken) headers['Authorization'] = `Bearer ${accessToken}`

    const response = await new Promise<IncomingMessage>((resolve, reject) => {
        const req = https.request({
            hostname: parsedUrl.hostname,
            port: parsedUrl.port,
            path: parsedUrl.pathname + parsedUrl.search,
            method: 'GET',
            headers,
            rejectUnauthorized: false
        }, resolve)
        req.on('error', reject)
        req.end()
    })

    if (response.statusCode! < 200 || response.statusCode! >= 300) {
        response.resume()
        sendToWindow(window, 'download-done', {
            taskId, state: 'failed', savePath: fullPath, filename, totalBytes: 0
        })
        return { success: false, message: `服务器返回 ${response.statusCode}` }
    }

    const rawLength = response.headers['content-length']
    const totalBytes = parseInt(typeof rawLength === 'string' ? rawLength : '0')
    let lastAt = 0
    let lastBytes = 0

    const receivedBytes = await pipeResponseToFile(response, fullPath, (received) => {
        const now = Date.now()
        if (now - lastAt < PROGRESS_INTERVAL_MS) return
        const elapsed = (now - lastAt) / 1000
        const speed = elapsed > 0 ? Math.round((received - lastBytes) / elapsed) : 0
        lastAt = now
        lastBytes = received
        sendToWindow(window, 'download-progress', {
            taskId, state: 'progressing', receivedBytes: received, totalBytes, speed
        })
    })

    sendToWindow(window, 'download-done', {
        taskId, state: 'completed', savePath: fullPath, filename, totalBytes: receivedBytes
    })

    return { success: true, taskId, filename, savePath: fullPath, totalBytes: receivedBytes }
}

// ============================================================
// 录屏：分片直写临时文件
// ------------------------------------------------------------
// 渲染进程每 1s 产出一个分片，直接 append 到临时文件；
// 保存时只做一次 rename，不再把整段视频经 IPC 拷进主进程。
// ============================================================
interface RecordingSession {
    id: string
    tempPath: string
    stream: fs.WriteStream
    bytes: number
    closed: boolean
    error: Error | null
    window: BrowserWindow
}

const recordingSessions = new Map<string, RecordingSession>()

function createRecordingSession(window: BrowserWindow): RecordingSession {
    const sessionId = newTaskId('rec')
    const tempPath = path.join(app.getPath('temp'), `eim-recording-${Date.now()}-${Math.random().toString(36).slice(2, 7)}.webm`)
    const session: RecordingSession = {
        id: sessionId,
        tempPath,
        stream: fs.createWriteStream(tempPath),
        bytes: 0,
        closed: false,
        error: null,
        window
    }
    session.stream.on('error', (err) => {
        session.error = err
        console.error('录制临时文件写入失败:', err)
    })
    recordingSessions.set(sessionId, session)
    return session
}

function closeRecordingStream(session: RecordingSession): Promise<void> {
    if (session.closed) return Promise.resolve()
    session.closed = true
    return new Promise<void>((resolve) => {
        session.stream.end(() => resolve())
    })
}

function disposeRecordingSession(session: RecordingSession): void {
    recordingSessions.delete(session.id)
    try { session.stream.destroy() } catch (e) { /* ignore */ }
    fs.promises.unlink(session.tempPath).catch(() => {})
}

function getDownloadPath(window: BrowserWindow | null): string | null {
    const downloadPath = state.settingsStore!.get('downloadPath');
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

export function registerDownloadIPCHandlers(): void {
    // 选择下载路径
    handle('select-download-path', async (event) => {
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
    handle('download-file', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        // 发起失败时用于摘掉监听：残留的 once 会抢走下一笔下载并写错保存路径
        let detachWillDownload: (() => void) | null = null;

        try {
            const fullPath = path.join(downloadPath, filename);

            const session = window.webContents.session;

            /**
             * 修复记录：原实现写的是 `session.defaultSession.once(...)`，而 defaultSession 是
             * Session 类的静态成员，实例上取到 undefined，这一行必然抛 TypeError 被 catch 掉，
             * 表现为「下载接口永远返回失败」。这里改用窗口自己的 session。
             */
            const onWillDownload = (_ev: Electron.Event, item: Electron.DownloadItem): void => {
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
                        // 修复记录：getReceivedBytesPerSecond() 在 Electron 45 已改名为
                        // getCurrentBytesPerSecond()，原调用会抛 TypeError
                        const speed = item.getCurrentBytesPerSecond();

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
            };

            // 先挂监听再发起下载：downloadURL 是异步触发 will-download，反序会漏事件
            session.once('will-download', onWillDownload);
            detachWillDownload = () => session.removeListener('will-download', onWillDownload);
            session.downloadURL(url);

            return { success: true, taskId };
        } catch (error) {
            if (detachWillDownload) detachWillDownload();
            console.error('发起下载失败:', error);
            return { success: false, message: (error as Error).message };
        }
    });

    // 取消下载
    handle('cancel-download', (event, taskId) => {
        const item = state.downloadTasks.get(taskId);
        if (item) {
            item.cancel();
            state.downloadTasks.delete(taskId);
            return { success: true };
        }
        return { success: false, message: '未找到下载任务' };
    });

    // 打开文件所在文件夹
    handle('open-folder', (event, filePath) => {
        try {
            shell.showItemInFolder(filePath);
            return { success: true };
        } catch (error) {
            console.error('打开文件夹失败:', error);
            return { success: false, message: (error as Error).message };
        }
    });

    // 通过文件ID下载（携带认证信息，适用于 FileTransfer 组件）
    handle('download-file-by-id', async (event, { url, filename, accessToken }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = newTaskId();
        try {
            return await streamUrlToFile({ window, url, filename, accessToken, downloadPath, taskId });
        } catch (error) {
            console.error('文件下载失败:', error);
            sendToWindow(window, 'download-done', {
                taskId, state: 'failed', savePath: '', filename, totalBytes: 0
            });
            return { success: false, message: (error as Error).message };
        }
    });

    // 从 URL 下载文件（无需认证）
    handle('download-file-from-url', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = newTaskId();
        try {
            return await streamUrlToFile({ window, url, filename, downloadPath, taskId });
        } catch (error) {
            console.error('文件下载失败:', error);
            sendToWindow(window, 'download-done', {
                taskId, state: 'failed', savePath: '', filename, totalBytes: 0
            });
            return { success: false, message: (error as Error).message };
        }
    });

    // 视频录制保存
    handle('start-recording', async (event, options = {}) => {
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
            throw new Error(`开始录制失败: ${(error as Error).message}`);
        }
    });

    handle('stop-recording', async (event) => {
        return { success: true };
    });

    // 开始一次录制会话：只建临时文件，不要求先配置下载路径
    handle('recording-start', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };
        const session = createRecordingSession(window);
        return { success: true, sessionId: session.id };
    });

    // 分片落盘：高频且不需要回包，用 on + send
    on('recording-chunk', (event, payload) => {
        if (!payload) return
        const { sessionId, chunk } = payload;
        const session = recordingSessions.get(sessionId);
        if (!session || session.closed || session.error || !chunk) return;

        let buf: Buffer
        try {
            buf = Buffer.from(chunk)
        } catch (e) {
            console.error('录制分片格式异常:', (e as Error).message)
            return
        }
        session.bytes += buf.length;
        session.stream.write(buf);
    });

    // 放弃录制：销毁临时文件（重新开始录制、组件卸载、录制出错时调用）
    on('recording-abort', (event, sessionId) => {
        const session = recordingSessions.get(sessionId);
        if (session) disposeRecordingSession(session);
    });

    // 保存录制：关闭写入流后把临时文件移到下载目录
    handle('recording-save', async (event, sessionId) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) throw new Error('无法找到窗口');

        const session = recordingSessions.get(sessionId);
        if (!session) throw new Error('录制会话不存在或已保存');

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            // 分片已在临时文件里，配置好路径后可以再点一次保存
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        try {
            await closeRecordingStream(session);
            if (session.error) throw session.error;

            const filename = `screen-recording-${Date.now()}.webm`;
            const filePath = path.join(downloadPath, filename);
            await fs.promises.mkdir(path.dirname(filePath), { recursive: true });

            try {
                await fs.promises.rename(session.tempPath, filePath);
            } catch (e) {
                // 跨盘符 rename 会失败：退化为复制后删除
                await fs.promises.copyFile(session.tempPath, filePath);
                await fs.promises.unlink(session.tempPath).catch(() => {});
            }

            recordingSessions.delete(sessionId);
            const taskId = newTaskId('rec');

            sendToWindow(window, 'download-done', {
                taskId,
                state: 'completed',
                savePath: filePath,
                filename,
                totalBytes: session.bytes
            });

            return { success: true, filePath, filename, totalBytes: session.bytes, taskId };
        } catch (error) {
            disposeRecordingSession(session);
            throw new Error(`保存视频失败: ${(error as Error).message}`);
        }
    });
}
