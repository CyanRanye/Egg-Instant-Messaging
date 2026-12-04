'use strict'

import fs from 'node:fs'
import path from 'node:path'
import { state } from './state'
import {
    userDataPath, storagePath, accountsPath, ORPHAN_SKIP_RECENT_MS
} from './config'
import type { Account, AccountsFile, Settings, SettingsStore, StorageData } from '../types/domain'

const SETTINGS_DEFAULTS: Settings = {
    closeBehavior: 'ask',
    alwaysOnTop: false,
    trayNotification: true,
    messagePreview: true,
    hardwareAcceleration: true,
    maxMemory: '0',
    downloadPath: '',
    secretChatAntiCapture: false
}

// 动态导入 electron-store
export async function initSettingsStore(): Promise<void> {
    if (state.settingsStore) return
    try {
        // electron-store v10 是纯 ESM，必须走动态 import；tsconfig 用 nodenext
        // 就是为了让这里的 import() 原样保留（commonjs 模式会把它降级成 require 后崩）
        const Store = (await import('electron-store')).default
        state.settingsStore = new Store<Settings>({
            name: 'settings',
            defaults: SETTINGS_DEFAULTS
        }) as unknown as SettingsStore
    } catch (e) {
        console.error('初始化 settingsStore 失败:', e)
        // 降级使用内存存储
        state.settingsStore = {
            get: <K extends keyof Settings>(key: K) => SETTINGS_DEFAULTS[key],
            set: () => {},
            store: { ...SETTINGS_DEFAULTS }
        }
    }
}

// 初始化存储文件
export function initStorage(): void {
    if (!fs.existsSync(storagePath)) {
        fs.writeFileSync(storagePath, JSON.stringify({}), 'utf-8')
        return
    }
    // 清理已移除的 theme 字段
    try {
        const storage = JSON.parse(fs.readFileSync(storagePath, 'utf-8')) as StorageData
        if (Object.prototype.hasOwnProperty.call(storage, 'theme')) {
            delete storage.theme
            fs.writeFileSync(storagePath, JSON.stringify(storage), 'utf-8')
        }
    } catch (error) {
        console.error('清理历史主题存储失败:', error)
    }
}

// 读取存储数据
export function readStorage(): StorageData {
    try {
        const data = fs.readFileSync(storagePath, 'utf-8')
        return JSON.parse(data) as StorageData
    } catch (error) {
        console.error('读取存储文件失败:', error)
        return {}
    }
}

// 写入存储数据
export function writeStorage(data: StorageData): void {
    try {
        fs.writeFileSync(storagePath, JSON.stringify(data), 'utf-8')
    } catch (error) {
        console.error('写入存储文件失败:', error)
    }
}

// ============================================================
// 账号表（QQ 式账号管理）
// ------------------------------------------------------------
// accounts.json 只存展示信息（账号 / 昵称 / 头像 base64），不存任何凭据。
// 每个账号用独立 partition：persist:eim-<accountId>，登录 Cookie、
// deviceId、免验证凭证都留在各自分区里，窗口之间数据完全隔离。
// ============================================================

export function readAccounts(): AccountsFile {
    try {
        const data = JSON.parse(fs.readFileSync(accountsPath, 'utf-8')) as AccountsFile
        if (data && Array.isArray(data.accounts)) return data
    } catch (e) {
        // 账号表不存在或损坏时按空表处理
    }
    return { accounts: [] }
}

export function writeAccounts(data: AccountsFile): void {
    try {
        fs.writeFileSync(accountsPath, JSON.stringify(data, null, 2), 'utf-8')
    } catch (e) {
        console.error('写入账号表失败:', e)
    }
}

export function newAccountId(): string {
    return `acc_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 8)}`
}

/**
 * 「启动时自动登录」的唯一账号
 * 只认账号表里真实存在的 id，账号被删掉后脏数据自动失效
 */
export function getDefaultAccountId(): string {
    const data = readAccounts()
    const id = data.defaultAccountId
    if (!id) return ''
    return data.accounts.some(a => a && a.id === id) ? id : ''
}

export function setDefaultAccountId(accountId: string | undefined): string {
    const data = readAccounts()
    const valid = accountId && data.accounts.some(a => a && a.id === accountId)
    data.defaultAccountId = valid ? accountId : ''
    writeAccounts(data)
    return data.defaultAccountId
}

export function upsertAccount(account: Account): void {
    if (!account || !account.id) return
    const data = readAccounts()
    const idx = data.accounts.findIndex(a => a && a.id === account.id)
    if (idx >= 0) data.accounts[idx] = { ...data.accounts[idx], ...account }
    else data.accounts.push({ ...account })
    writeAccounts(data)
}

export function removeAccount(accountId: string | undefined): void {
    if (!accountId) return
    const data = readAccounts()
    const next = data.accounts.filter(a => a && a.id !== accountId)
    if (next.length !== data.accounts.length) {
        // 被删的账号如果正是「启动时自动登录」目标，标记一并清空
        const defaultAccountId = data.defaultAccountId === accountId ? '' : (data.defaultAccountId || '')
        writeAccounts({ accounts: next, defaultAccountId })
    }
}

export function normalizeUsername(value: unknown): string {
    return String(value || '').trim().toLowerCase()
}

/**
 * 同一账号只保留一条
 */
export function dedupeAccounts(): boolean {
    const data = readAccounts()
    const source = data.accounts.filter(a => a && a.id)
    const seen = new Map<string, Account>()
    const dropped: Array<{ id: string; keptId: string }> = []
    const kept: Account[] = []

    // 最近使用优先，保证留下的是最新一次登录
    source.sort((a, b) => (b.lastUsedAt || 0) - (a.lastUsedAt || 0))
    for (const account of source) {
        const key = normalizeUsername(account.username)
        if (!key) {
            kept.push(account)
            continue
        }
        const winner = seen.get(key)
        if (winner) {
            dropped.push({ id: account.id, keptId: winner.id })
            continue
        }
        seen.set(key, account)
        kept.push(account)
    }
    if (!dropped.length) return false

    let defaultAccountId = data.defaultAccountId || ''
    const remapped = dropped.find(item => item.id === defaultAccountId)
    if (remapped) defaultAccountId = remapped.keptId
    writeAccounts({ accounts: kept, defaultAccountId })
    return true
}

export function touchAccount(accountId: string | undefined): void {
    if (!accountId) return
    const data = readAccounts()
    const target = data.accounts.find(a => a && a.id === accountId)
    if (!target) return
    target.lastUsedAt = Date.now()
    writeAccounts(data)
}

/**
 * 清理孤立分区（启动时跑一次）
 * 每次登录都会新建一个 persist:eim-<accountId> 分区，重复登录同名账号
 *
 * 全部使用异步 fs：分区目录里带 HTTP cache / Code Cache，单个可能几百 MB，
 * 同步删除会把主进程事件循环阻塞数秒（启动后界面假死）。
 */
export async function pruneOrphanPartitions(): Promise<number> {
    try {
        const partitionsDir = path.join(userDataPath, 'Partitions')
        try {
            await fs.promises.access(partitionsDir)
        } catch (e) {
            return 0
        }

        let data: AccountsFile
        try {
            data = JSON.parse(await fs.promises.readFile(accountsPath, 'utf-8')) as AccountsFile
        } catch (e) {
            return 0
        }
        if (!data || !Array.isArray(data.accounts)) return 0

        const keep = new Set<string>()
        for (const account of data.accounts) {
            if (account && account.id) keep.add(`eim-${account.id}`)
        }
        for (const win of Array.from(state.windows)) {
            const meta = win.eimWindow
            if (!meta) continue
            if (meta.accountId) keep.add(`eim-${meta.accountId}`)
            if (meta.pendingAccountId) keep.add(`eim-${meta.pendingAccountId}`)
        }
        // 早期版本的账号选择窗分区，已废弃但可能残留
        keep.add('eim-selector')

        const now = Date.now()
        const orphanDirs: Array<{ name: string; dir: string }> = []
        for (const name of await fs.promises.readdir(partitionsDir)) {
            if (!name.startsWith('eim-') || keep.has(name)) continue
            const dir = path.join(partitionsDir, name)
            let stat: fs.Stats
            try { stat = await fs.promises.stat(dir) } catch (e) { continue }
            if (!stat.isDirectory()) continue
            if (now - stat.mtimeMs < ORPHAN_SKIP_RECENT_MS) continue
            orphanDirs.push({ name, dir })
        }

        let removed = 0
        for (const { name, dir } of orphanDirs) {
            try {
                await fs.promises.rm(dir, { recursive: true, force: true, maxRetries: 3 })
                removed++
            } catch (e) {
                console.warn(`[分区清理] 跳过 ${name}:`, (e as Error).message)
            }
        }
        if (removed) console.log(`[分区清理] 已删除 ${removed} 个孤立分区`)
        return removed
    } catch (e) {
        console.warn('[分区清理] 失败:', (e as Error).message)
        return 0
    }
}
