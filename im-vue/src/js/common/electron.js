// electron 窗口控制方法
function minimizeWindow() {
    if (window.electronAPI) {
    window.electronAPI.windowControl('minimize')
}
}
    function maximizeWindow() {
    if (window.electronAPI) {
    window.electronAPI.windowControl('maximize')
}
}
    function closeWindow() {
    if (window.electronAPI) {
    window.electronAPI.windowControl('close')
}
}
    function hideWindow() {
    if (window.electronAPI) {
    window.electronAPI.windowControl('hide')
}
}

/**
 * 显示自定义弹窗
 * @param {Object} options - 弹窗配置
 * @param {string} options.type - 类型: question | warning | error | info
 * @param {string} options.title - 标题
 * @param {string} options.message - 主消息
 * @param {string} options.detail - 详情文本
 * @param {string[]} options.buttons - 按钮文本数组
 * @returns {Promise<number>} 用户点击的按钮索引
 */
async function showDialog(options) {
    if (window.electronAPI && window.electronAPI.showDialog) {
        const result = await window.electronAPI.showDialog(options)
        return result.response
    }
    // 降级方案：使用浏览器原生 confirm
    const message = [options.message, options.detail].filter(Boolean).join('\n\n')
    const confirmed = confirm(message)
    return confirmed ? 0 : (options.buttons && options.buttons.length > 1 ? 1 : 0)
}


