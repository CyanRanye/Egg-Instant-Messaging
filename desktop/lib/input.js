'use strict'

// 输入模拟器全局单例：退出清理和远程控制 IPC 共用同一个实例，
// 保证退出时能统一释放远端注入的按键/鼠标。
const InputSimulator = require('../input-simulator')

module.exports = new InputSimulator()
