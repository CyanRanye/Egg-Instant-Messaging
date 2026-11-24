'use strict'

/**
 * 【临时测量模块】远程控屏端到端指标采集
 * ------------------------------------------------------------------
 * 测试完成后需要：
 *   1. 删除本文件
 *   2. 搜索 "RC-METRICS" 删除各处埋点（input-simulator.js、
 *      lib/remote-control.js、preload.js、前端 remote-control.js、
 *      RemoteControl.vue）
 *   3. 删除 userData 目录下的 rc-metrics.json
 * ------------------------------------------------------------------
 */

const fs = require('fs')
const path = require('path')
const { app } = require('electron')

const ENABLED = true

const startedAt = Date.now()
const main = { ipc: {} }
const simulator = {
    written: 0,           // 写入 PowerShell stdin 的命令数
    movesSent: 0,         // 实际发出的鼠标移动
    movesDeduped: 0,      // 被 2px 阈值丢弃的移动
    dedupeMaxDelta: 0,    // 被丢弃的最大位移（px）
    movesDropped: 0,      // stdin 背压期间丢弃的移动
    flushes: 0,           // 合并刷新次数
    spawnToReadyMs: null  // PowerShell 启动 + Add-Type 编译耗时
}
const ps = {
    count: 0, avgUs: 0, maxUs: 0,
    moves: 0, clicks: 0, keys: 0, scrolls: 0,
    lastSeq: -1, lastX: null, lastY: null,
    workingSetMB: null, cpuMs: null
}
const renderer = {
    received: {},
    ipcTotalMs: 0,
    ipcMaxMs: 0,
    inactiveDropped: 0,
    controller: null
}
const precision = { compared: 0, mismatched: 0, samples: [] }

// 已发出的 move：seq -> { x, y }，用于和 PowerShell 回传的坐标比对
const sentMoves = new Map()
let lastAutoDumpAt = 0

function enabled() {
    return ENABLED
}

function outputFile() {
    return path.join(app.getPath('userData'), 'rc-metrics.json')
}

/** 主进程各 IPC 处理耗时（微秒） */
function countIpc(type, us) {
    if (!ENABLED) return
    const bucket = main.ipc[type] || (main.ipc[type] = { count: 0, totalUs: 0, maxUs: 0 })
    bucket.count++
    bucket.totalUs += us
    if (us > bucket.maxUs) bucket.maxUs = us
}

function noteWritten() {
    if (!ENABLED) return
    simulator.written++
    maybeAutoDump()
}

function noteMoveSent(seq, x, y) {
    if (!ENABLED || typeof seq !== 'number') return
    simulator.movesSent++
    sentMoves.set(seq, { x, y })
    if (sentMoves.size > 1000) {
        sentMoves.delete(sentMoves.keys().next().value)
    }
}

function noteDedupe(dx, dy) {
    if (!ENABLED) return
    simulator.movesDeduped++
    const delta = Math.max(Math.abs(dx), Math.abs(dy))
    if (delta > simulator.dedupeMaxDelta) simulator.dedupeMaxDelta = delta
}

function noteDrop() {
    if (ENABLED) simulator.movesDropped++
}

function noteFlush() {
    if (ENABLED) simulator.flushes++
}

function noteReady(ms) {
    if (ENABLED) simulator.spawnToReadyMs = ms
}

/** PowerShell 每 500 条回传一次统计 */
function onPsStats(stats) {
    if (!ENABLED || !stats) return
    Object.assign(ps, stats)

    const seq = stats.lastSeq
    if (typeof seq === 'number' && sentMoves.has(seq)) {
        const sent = sentMoves.get(seq)
        precision.compared++
        if (sent.x !== stats.lastX || sent.y !== stats.lastY) {
            precision.mismatched++
            if (precision.samples.length < 10) {
                precision.samples.push({
                    seq,
                    sent,
                    injected: { x: stats.lastX, y: stats.lastY }
                })
            }
        }
        for (const key of sentMoves.keys()) {
            if (key <= seq) sentMoves.delete(key)
            else break
        }
    }
}

function setRendererStats(data) {
    if (!ENABLED || !data) return
    if (data.controller) renderer.controller = data.controller
    for (const key of ['received', 'ipcTotalMs', 'ipcMaxMs', 'inactiveDropped']) {
        if (data[key] !== undefined) renderer[key] = data[key]
    }
}

function buildReport() {
    const ipc = {}
    for (const [type, v] of Object.entries(main.ipc)) {
        ipc[type] = {
            count: v.count,
            avgUs: v.count ? Math.round((v.totalUs / v.count) * 10) / 10 : 0,
            maxUs: Math.round(v.maxUs * 10) / 10
        }
    }
    return {
        generatedAt: new Date().toISOString(),
        uptimeMs: Date.now() - startedAt,
        simulator: { ...simulator, pendingCoordCache: sentMoves.size },
        ps: { ...ps },
        main: { ipc },
        renderer: { ...renderer },
        precision: { ...precision },
        queue: { writtenMinusProcessed: simulator.written - (ps.count || 0) }
    }
}

function dump(reason = 'manual') {
    if (!ENABLED) return null
    try {
        const file = outputFile()
        fs.writeFileSync(file, JSON.stringify({ reason, ...buildReport() }, null, 2), 'utf-8')
        console.log('[RC-METRICS] 已写入', file)
        return file
    } catch (e) {
        console.error('[RC-METRICS] 写入失败:', e.message)
        return null
    }
}

/** 有数据时每 15 秒自动落盘一次，避免会话异常结束时丢数据 */
function maybeAutoDump() {
    if (!ENABLED) return
    const now = Date.now()
    if (now - lastAutoDumpAt < 15000) return
    lastAutoDumpAt = now
    dump('auto')
}

module.exports = {
    enabled,
    outputFile,
    countIpc,
    noteWritten,
    noteMoveSent,
    noteDedupe,
    noteDrop,
    noteFlush,
    noteReady,
    onPsStats,
    setRendererStats,
    dump
}
