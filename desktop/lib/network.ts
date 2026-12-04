'use strict'

import os from 'node:os'
import https from 'node:https'
import { state } from './state'
import { showCustomDialog } from './dialog'
import { cleanupAndExit } from './lifecycle'

// 头像 base64 缓存：账号列表每次渲染都会取头像，不缓存等于每次重下一遍
const AVATAR_CACHE_TTL = 10 * 60 * 1000
const AVATAR_CACHE_MAX_CHARS = 8 * 1024 * 1024
const avatarCache = new Map<string, { value: string; at: number }>()      // path -> { value, at }
const avatarInflight = new Map<string, Promise<string>>()   // path -> Promise（同一路径并发请求只发一次）

function trimAvatarCache(): void {
    let total = 0
    for (const entry of avatarCache.values()) total += entry.value.length
    // Map 按插入顺序迭代，先淘汰最旧的
    while (total > AVATAR_CACHE_MAX_CHARS && avatarCache.size > 1) {
        const oldestKey = avatarCache.keys().next().value
        if (oldestKey === undefined) break
        const oldest = avatarCache.get(oldestKey)
        total -= oldest ? oldest.value.length : 0
        avatarCache.delete(oldestKey)
    }
}

/**
 * 主进程下载头像并转 base64
 * 只接受相对路径，避免被当作任意 URL 请求
 */
export async function fetchAvatarBase64(avatarPath: string): Promise<string> {
    if (!avatarPath || typeof avatarPath !== 'string') return ''
    const clean = avatarPath.replace(/^\/+/, '')
    if (!clean || clean.includes('://') || clean.includes('..') || clean.includes('\\')) return ''

    const cached = avatarCache.get(clean)
    if (cached && Date.now() - cached.at < AVATAR_CACHE_TTL) return cached.value

    const inflight = avatarInflight.get(clean)
    if (inflight) return inflight

    const task = downloadAvatarBase64(clean)
        .then((value) => {
            if (value) {
                avatarCache.set(clean, { value, at: Date.now() })
                trimAvatarCache()
            }
            return value
        })
        .finally(() => avatarInflight.delete(clean))

    avatarInflight.set(clean, task)
    return task
}

async function downloadAvatarBase64(clean: string): Promise<string> {
    if (!state.appLocalIP) state.appLocalIP = await getLocalIP()

    return new Promise<string>((resolve) => {
        const url = `https://${state.appLocalIP}:8443/uploads/${encodeURI(clean)}`
        const req = https.get(url, { rejectUnauthorized: false, timeout: 10000 }, (res) => {
            if (res.statusCode !== 200) {
                res.resume()
                resolve('')
                return
            }
            const chunks: Buffer[] = []
            let size = 0
            res.on('data', (chunk: Buffer) => {
                size += chunk.length
                if (size > 2 * 1024 * 1024) {
                    req.destroy()
                    resolve('')
                    return
                }
                chunks.push(chunk)
            })
            res.on('end', () => {
                const rawType = res.headers['content-type']
                const headerType = typeof rawType === 'string' ? rawType : 'image/png'
                const type = headerType.split(';')[0]
                resolve(`data:${type};base64,${Buffer.concat(chunks).toString('base64')}`)
            })
        })
        req.on('error', () => resolve(''))
        req.on('timeout', () => { req.destroy(); resolve('') })
    })
}

// 获取本地IP地址（按优先级顺序）
export async function getLocalIP(): Promise<string> {
    const interfaces = os.networkInterfaces()
    let ipv4: string | null = null

    for (const name of Object.keys(interfaces)) {
        const list = interfaces[name]
        if (!list) continue
        for (const iface of list) {
            if (iface.internal) continue

            if (iface.family === 'IPv4') {
                ipv4 = iface.address
                break
            }
        }
        if (ipv4) break
    }

    if (ipv4) return ipv4

    await showCustomDialog(null, {
        type: 'error',
        title: '网络连接错误',
        message: '请检查网络连接',
        detail: '无法获取有效的网络地址，请确保您的设备已连接到网络。',
        buttons: ['确定']
    })
    cleanupAndExit(1)
    return 'localhost'
}
