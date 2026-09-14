//心跳检测封装
import { api } from './api-client.js';

let heartbeatInterval = null;

async function sendHeartbeat() {
    try {
        await api.post('/users/heartbeat');
    } catch (error) {
        console.error('发送心跳失败:', error);
    }
}

export function startHeartbeat() {
    if (heartbeatInterval) return;
    sendHeartbeat();
    heartbeatInterval = setInterval(sendHeartbeat, 30000);
}

export function stopHeartbeat() {
    if (heartbeatInterval) {
        clearInterval(heartbeatInterval);
        heartbeatInterval = null;
    }
}

window.addEventListener('beforeunload', () => {
    stopHeartbeat();
});