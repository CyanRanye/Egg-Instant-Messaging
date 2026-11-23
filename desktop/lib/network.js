'use strict'

const os = require('os')
const https = require('https')
const state = require('./state')
const { showCustomDialog } = require('./dialog')
const { cleanupAndExit } = require('./lifecycle')

/**
 * 主进程下载头像并转 base64
 * 只接受相对路径，避免被当作任意 URL 请求
 */
async function fetchAvatarBase64(avatarPath) {
    if (!avatarPath || typeof avatarPath !== 'string') return ''
    const clean = avatarPath.replace(/^\/+/, '')
    if (!clean || clean.includes('://') || clean.includes('..') || clean.includes('\\')) return ''
    if (!state.appLocalIP) state.appLocalIP = await getLocalIP()

    return new Promise((resolve) => {
        const url = `https://${state.appLocalIP}:8443/uploads/${encodeURI(clean)}`
        const req = https.get(url, { rejectUnauthorized: false, timeout: 10000 }, (res) => {
            if (res.statusCode !== 200) {
                res.resume()
                resolve('')
                return
            }
            const chunks = []
            let size = 0
            res.on('data', (chunk) => {
                size += chunk.length
                if (size > 2 * 1024 * 1024) {
                    req.destroy()
                    resolve('')
                    return
                }
                chunks.push(chunk)
            })
            res.on('end', () => {
                const type = (res.headers['content-type'] || 'image/png').split(';')[0]
                resolve(`data:${type};base64,${Buffer.concat(chunks).toString('base64')}`)
            })
        })
        req.on('error', () => resolve(''))
        req.on('timeout', () => { req.destroy(); resolve('') })
    })
}

// 获取本地IP地址（按优先级顺序）
async function getLocalIP() {
    const interfaces = os.networkInterfaces()
    let ipv4 = null

    for (const name of Object.keys(interfaces)) {
        for (const iface of interfaces[name]) {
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

module.exports = { fetchAvatarBase64, getLocalIP }
