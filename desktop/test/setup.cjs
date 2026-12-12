/**
 * PC(Electron) 测试基座
 *
 * 主进程模块在顶层 import 'electron'，普通 node 进程里拿不到这个模块，
 * 所以测试进程启动时（node --require）把 require('electron') 重定向到一个可观测的桩：
 *  - 记录 shell.openExternal / Menu / ipcMain 的调用，供断言使用
 *  - app.getPath('userData') 指向临时目录，测试产生的账号表 / 存储文件可以随意读写
 *  - 进程退出时删除临时目录（测试数据不留在磁盘上）
 *
 * 桩里的可变探针挂在 globalThis.__EIM_ELECTRON__ 上，测试直接读写，
 * 不用为了拿到同一个实例再写一层导出。
 */
'use strict'

const Module = require('node:module')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')

const appRoot = path.resolve(__dirname, '..')
// 每个测试文件都由 node --test 拉起独立进程，各自用独立临时目录；
// 不能复用父进程的目录：子进程退出时会把目录删掉，后面的测试文件就写不进去了
const userDataPath = path.join(os.tmpdir(), `eim-desktop-test-${process.pid}-${Date.now()}`)
fs.mkdirSync(userDataPath, { recursive: true })

const probes = {
    userDataPath,
    appRoot,
    externalOpened: [],
    appMenu: undefined,
    appCommandSwitches: [],
    ipcHandlers: new Map(),
    ipcListeners: new Map(),
    desktopSources: [],
    lastSourcesOptions: undefined,
    fromFrame: null,
    fromWebContents: null,
    /** 模拟 ses.setDisplayMediaRequestHandler 收到的回调 */
    reset() {
        this.externalOpened.length = 0
        this.appMenu = undefined
        this.appCommandSwitches.length = 0
        this.desktopSources = []
        this.lastSourcesOptions = undefined
        this.fromFrame = null
        this.fromWebContents = null
    },
}

const electronStub = {
    app: {
        isPackaged: false,
        getPath(name) {
            if (name === 'exe') return path.join(userDataPath, 'EIM.exe')
            return userDataPath
        },
        getAppPath() {
            return appRoot
        },
        getVersion() {
            return '7.26.12.4'
        },
        disableHardwareAcceleration() {},
        relaunch() {},
        exit() {},
        on() {},
        whenReady() {
            return Promise.resolve()
        },
        getAppMetrics() {
            return []
        },
        commandLine: {
            appendSwitch(name, value) {
                probes.appCommandSwitches.push(value === undefined ? name : `${name}=${value}`)
            },
        },
    },
    Menu: {
        setApplicationMenu(menu) {
            probes.appMenu = menu
        },
    },
    shell: {
        openExternal(url) {
            probes.externalOpened.push(url)
            return Promise.resolve()
        },
        openPath() {
            return Promise.resolve('')
        },
    },
    ipcMain: {
        handle(channel, listener) {
            probes.ipcHandlers.set(channel, listener)
        },
        on(channel, listener) {
            probes.ipcListeners.set(channel, listener)
        },
        removeHandler(channel) {
            probes.ipcHandlers.delete(channel)
        },
        removeAllListeners() {},
    },
    ipcRenderer: {
        invoke() {
            return Promise.resolve(undefined)
        },
        send() {},
        on() {},
    },
    BrowserWindow: class BrowserWindow {
        static fromWebContents() {
            return probes.fromWebContents
        }
        static getAllWindows() {
            return []
        }
    },
    webContents: {
        fromFrame() {
            return probes.fromFrame
        },
    },
    desktopCapturer: {
        getSources(options) {
            probes.lastSourcesOptions = options
            return Promise.resolve(probes.desktopSources)
        },
    },
    session: {
        fromPartition() {
            return {
                clearStorageData() {
                    return Promise.resolve()
                },
            }
        },
    },
    screen: {
        getPrimaryDisplay() {
            return { id: 1, size: { width: 1920, height: 1080 }, scaleFactor: 1, bounds: { x: 0, y: 0, width: 1920, height: 1080 }, workAreaSize: { width: 1920, height: 1040 } }
        },
    },
    dialog: {
        showMessageBox() {
            return Promise.resolve({ response: 0 })
        },
    },
    nativeImage: { createFromPath: () => ({}) },
    Tray: class Tray {},
}

globalThis.__EIM_ELECTRON__ = probes
probes.electron = electronStub
/** 调用通过 ipcMain.handle 注册的处理器（主进程里等价于渲染进程 invoke） */
probes.invoke = function invoke(channel, event, ...args) {
    const listener = probes.ipcHandlers.get(channel)
    if (!listener) throw new Error(`未注册的 IPC 渠道: ${channel}`)
    return listener(event, ...args)
}
/** 触发通过 ipcMain.on 注册的单向监听 */
probes.emit = function emit(channel, event, payload) {
    const listener = probes.ipcListeners.get(channel)
    if (!listener) throw new Error(`未注册的 IPC 渠道: ${channel}`)
    return listener(event, payload)
}

const originalLoad = Module._load
Module._load = function load(request, parent, isMain) {
    if (request === 'electron') return electronStub
    return originalLoad.apply(this, arguments)
}

process.on('exit', () => {
    try {
        fs.rmSync(userDataPath, { recursive: true, force: true })
    } catch (e) {
        // 临时目录已不存在或被占用，忽略
    }
})
