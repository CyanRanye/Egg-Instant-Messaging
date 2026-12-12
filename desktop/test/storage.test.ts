/**
 * PC 端本地存储 / 账号表 的单元测试
 *
 * accounts.json 是账号列表的唯一数据源：
 * 去重、默认账号指向、删除账号时的脏数据清理出错，表现是账号列表重复、
 * 或启动时自动登录到一个已经删除的账号。存储文件本身则决定权限状态是否持久。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {
    initStorage,
    readStorage,
    writeStorage,
    readAccounts,
    writeAccounts,
    newAccountId,
    getDefaultAccountId,
    setDefaultAccountId,
    upsertAccount,
    removeAccount,
    normalizeUsername,
    dedupeAccounts,
    touchAccount,
    pruneOrphanPartitions,
} from '../lib/storage.js'
import { storagePath, accountsPath, userDataPath, ORPHAN_SKIP_RECENT_MS } from '../lib/config.js'
import type { Account } from '../types/domain.js'

const probes = (globalThis as unknown as { __EIM_ELECTRON__: any }).__EIM_ELECTRON__

function resetFiles(): void {
    fs.rmSync(storagePath, { force: true })
    fs.rmSync(accountsPath, { force: true })
    fs.rmSync(path.join(userDataPath, 'Partitions'), { recursive: true, force: true })
}

function account(id: string, username: string, lastUsedAt = 0): Account {
    return { id, username, nickname: username, avatar: '', lastUsedAt }
}

test.beforeEach(() => {
    probes.reset()
    resetFiles()
})

test.after(() => {
    resetFiles()
})

test('配置路径都落在测试专属的 userData 目录里', () => {
    assert.equal(userDataPath, probes.userDataPath)
    assert.equal(storagePath, path.join(probes.userDataPath, 'storage.json'))
    assert.equal(accountsPath, path.join(probes.userDataPath, 'accounts.json'))
    assert.ok(userDataPath.includes('eim-desktop-test'), '必须使用临时目录，不能写真实用户数据目录')
})

test('initStorage: 首次启动创建空存储文件', () => {
    assert.equal(fs.existsSync(storagePath), false)
    initStorage()
    assert.equal(fs.existsSync(storagePath), true)
    assert.deepEqual(JSON.parse(fs.readFileSync(storagePath, 'utf-8')), {})
    assert.deepEqual(readStorage(), {})
})

test('initStorage: 清掉已废弃的 theme 字段，其余字段保持不动', () => {
    fs.writeFileSync(storagePath, JSON.stringify({ theme: 'dark', rememberedUsername: 'alice' }), 'utf-8')
    initStorage()
    assert.deepEqual(JSON.parse(fs.readFileSync(storagePath, 'utf-8')), { rememberedUsername: 'alice' })
})

test('readStorage: 文件不存在或内容损坏时返回空对象，不抛异常', () => {
    assert.deepEqual(readStorage(), {})
    fs.writeFileSync(storagePath, '{ 这不是 JSON', 'utf-8')
    assert.deepEqual(readStorage(), {})
})

test('writeStorage / readStorage: 往返写入权限状态', () => {
    writeStorage({ rememberedUsername: 'alice', permissionsGranted: true })
    assert.deepEqual(readStorage(), { rememberedUsername: 'alice', permissionsGranted: true })
    writeStorage({})
    assert.deepEqual(readStorage(), {})
})

test('readAccounts: 账号表不存在或结构不对时按空表处理', () => {
    assert.deepEqual(readAccounts(), { accounts: [] })
    fs.writeFileSync(accountsPath, JSON.stringify({ accounts: 'oops' }), 'utf-8')
    assert.deepEqual(readAccounts(), { accounts: [] })
})

test('upsertAccount: 新增与更新都只保留一条', () => {
    upsertAccount(account('acc_1', 'alice'))
    upsertAccount(account('acc_2', 'bob'))
    assert.equal(readAccounts().accounts.length, 2)

    upsertAccount({ ...account('acc_1', 'alice'), nickname: '爱丽丝' })
    const list = readAccounts().accounts
    assert.equal(list.length, 2)
    assert.equal(list.find(a => a.id === 'acc_1')?.nickname, '爱丽丝')
})

test('upsertAccount: 缺少 id 的脏数据被忽略', () => {
    upsertAccount({ ...account('', '') })
    assert.deepEqual(readAccounts().accounts, [])
})

test('removeAccount: 删除账号并清空指向它的默认账号', () => {
    upsertAccount(account('acc_1', 'alice'))
    upsertAccount(account('acc_2', 'bob'))
    setDefaultAccountId('acc_1')

    removeAccount('acc_1')
    assert.deepEqual(readAccounts().accounts.map(a => a.id), ['acc_2'])
    assert.equal(readAccounts().defaultAccountId, '', '被删账号不能继续作为自动登录目标')
})

test('removeAccount: 删的是普通账号时保留原有默认账号', () => {
    upsertAccount(account('acc_1', 'alice'))
    upsertAccount(account('acc_2', 'bob'))
    setDefaultAccountId('acc_1')

    removeAccount('acc_2')
    assert.equal(readAccounts().defaultAccountId, 'acc_1')
})

test('getDefaultAccountId / setDefaultAccountId: 只认账号表里真实存在的 id', () => {
    upsertAccount(account('acc_1', 'alice'))
    assert.equal(getDefaultAccountId(), '', '未设置时为空串')

    assert.equal(setDefaultAccountId('acc_1'), 'acc_1')
    assert.equal(getDefaultAccountId(), 'acc_1')

    assert.equal(setDefaultAccountId('acc_missing'), '', '不存在的账号写入会被清空')
    assert.equal(getDefaultAccountId(), '')

    upsertAccount(account('acc_1', 'alice'))
    setDefaultAccountId('acc_1')
    writeAccounts({ accounts: [], defaultAccountId: 'acc_1' })
    assert.equal(getDefaultAccountId(), '', '账号被手工删掉后脏数据自动失效')
})

test('normalizeUsername: 去空格并转小写', () => {
    assert.equal(normalizeUsername('  Alice '), 'alice')
    assert.equal(normalizeUsername(''), '')
    assert.equal(normalizeUsername(undefined), '')
    assert.equal(normalizeUsername(123), '123')
})

test('dedupeAccounts: 同名账号只留最近使用的一条，并重定向默认账号', () => {
    writeAccounts({
        accounts: [
            account('acc_old', 'Alice', 100),
            account('acc_new', 'alice', 900),
            account('acc_bob', 'bob', 50),
        ],
        defaultAccountId: 'acc_old',
    })

    assert.equal(dedupeAccounts(), true, '有重复时应报告已清理')
    const data = readAccounts()
    assert.deepEqual(data.accounts.map(a => a.id).sort(), ['acc_bob', 'acc_new'])
    assert.equal(data.accounts.find(a => a.id === 'acc_new')?.username, 'alice')
    assert.equal(data.defaultAccountId, 'acc_new', '默认账号要跟着改到保留下来的那条')
})

test('dedupeAccounts: 没有重复时不动文件并返回 false', () => {
    writeAccounts({ accounts: [account('acc_1', 'alice'), account('acc_2', 'bob')] })
    const before = fs.readFileSync(accountsPath, 'utf-8')
    assert.equal(dedupeAccounts(), false)
    assert.equal(fs.readFileSync(accountsPath, 'utf-8'), before)
})

test('touchAccount: 只更新目标账号的最近使用时间', () => {
    writeAccounts({ accounts: [account('acc_1', 'alice', 1), account('acc_2', 'bob', 2)] })
    touchAccount('acc_2')
    const list = readAccounts().accounts
    assert.equal(list[0].lastUsedAt, 1)
    assert.ok((list[1].lastUsedAt || 0) > 2)

    touchAccount('acc_missing')
    touchAccount(undefined)
    assert.equal(readAccounts().accounts.length, 2, '未知账号不应产生新记录')
})

test('newAccountId: 形如 acc_<时间>_<随机> 且互不重复', () => {
    const ids = new Set(Array.from({ length: 200 }, () => newAccountId()))
    assert.equal(ids.size, 200)
    for (const id of ids) assert.match(id, /^acc_[0-9a-z]+_[0-9a-z]{6}$/)
})

test('pruneOrphanPartitions: 只删「不再被账号/窗口引用且不新鲜」的分区', async () => {
    const partitionsDir = path.join(userDataPath, 'Partitions')
    const make = (name: string, ageMs: number) => {
        const dir = path.join(partitionsDir, name)
        fs.mkdirSync(dir, { recursive: true })
        fs.writeFileSync(path.join(dir, 'marker'), 'x')
        const stamp = new Date(Date.now() - ageMs)
        fs.utimesSync(dir, stamp, stamp)
        return dir
    }

    const kept = make('eim-acc_keep', ORPHAN_SKIP_RECENT_MS * 10)
    const orphan = make('eim-acc_orphan', ORPHAN_SKIP_RECENT_MS * 10)
    const recent = make('eim-acc_recent', 1000)
    const unrelated = make('temp-cache', ORPHAN_SKIP_RECENT_MS * 10)
    writeAccounts({ accounts: [account('acc_keep', 'alice')] })

    assert.equal(await pruneOrphanPartitions(), 1, '只有过期且无引用的 eim-* 分区应被删除')
    assert.equal(fs.existsSync(kept), true, '账号表引用的分区必须保留')
    assert.equal(fs.existsSync(orphan), false)
    assert.equal(fs.existsSync(recent), true, '最近动过的分区可能正在登录，不能删')
    assert.equal(fs.existsSync(unrelated), true, '非 eim- 前缀目录不属于本应用')
})

test('pruneOrphanPartitions: 分区目录或账号表缺失时返回 0', async () => {
    assert.equal(await pruneOrphanPartitions(), 0)
    fs.mkdirSync(path.join(userDataPath, 'Partitions'), { recursive: true })
    assert.equal(await pruneOrphanPartitions(), 0, '账号表不存在时不做任何删除')
})
