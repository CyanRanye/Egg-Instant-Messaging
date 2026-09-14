const { ipcRenderer } = require('electron');

// 图标映射
const iconMap = {
    question: { icon: '?', cls: 'icon-question' },
    warning:  { icon: '!', cls: 'icon-warning' },
    error:    { icon: '✕', cls: 'icon-error' },
    info:     { icon: 'i', cls: 'icon-info' }
};

// 按钮样式规则：最后一个非取消按钮为主按钮/危险按钮
function getButtonClass(index, total, isCancel) {
    if (isCancel) return 'btn-cancel';
    // 最后一个按钮为主按钮样式（如果是关闭/退出类操作则用危险样式）
    if (index === total - 1) return 'btn-primary';
    return 'btn-default';
}

// 判断是否为危险操作按钮（包含"退出"、"卸载"等关键词）
function isDangerButton(btnText) {
    return /退出|卸载|删除|拒绝/.test(btnText);
}

// 渲染弹窗
function renderDialog(config) {
    const { type, title, message, detail, buttons } = config;

    // 图标
    const iconEl = document.getElementById('dialogIcon');
    const iconCfg = iconMap[type] || iconMap.info;
    iconEl.className = 'dialog-icon ' + iconCfg.cls;
    document.getElementById('iconText').textContent = iconCfg.icon;

    // 标题
    document.getElementById('dialogTitle').textContent = title || '';

    // 消息
    document.getElementById('dialogMessage').textContent = message || '';

    // 详情
    const detailEl = document.getElementById('dialogDetail');
    if (detail) {
        detailEl.textContent = detail;
        detailEl.style.display = '';
    } else {
        detailEl.style.display = 'none';
    }

    // 按钮
    const footer = document.getElementById('dialogFooter');
    footer.innerHTML = '';

    const btnList = buttons || ['确定'];
    btnList.forEach((btnText, index) => {
        const btn = document.createElement('button');
        btn.className = 'dialog-btn';
        btn.textContent = btnText;

        const isCancel = index === 0 && btnList.length > 1;
        const baseCls = getButtonClass(index, btnList.length, isCancel);

        // 危险按钮用 danger 样式
        if (isDangerButton(btnText)) {
            btn.className += ' btn-danger';
        } else {
            btn.className += ' ' + baseCls;
        }

        btn.addEventListener('click', () => {
            ipcRenderer.send('custom-dialog-response', index);
        });

        footer.appendChild(btn);
    });

    // 自动聚焦默认按钮
    const lastBtn = footer.lastElementChild;
    if (lastBtn) {
        setTimeout(() => lastBtn.focus(), 50);
    }
}

// 监听主进程发送的弹窗数据
ipcRenderer.on('custom-dialog-data', (event, config) => {
    renderDialog(config);
});

// 通知主进程渲染已就绪
ipcRenderer.send('custom-dialog-ready');