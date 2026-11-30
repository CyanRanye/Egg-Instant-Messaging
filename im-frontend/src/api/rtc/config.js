/** RTC 配置接口（对应文件：src/rtc/config.js） */
import { request } from '@/api/request.js'

// ── 常量 ──

const RTC_CONFIG_URL = '/rtc/config'

// ── 查询 ──

/** 按场景（可选房间标识、角色）获取后端下发的 RTC 配置 */
export function getRtcConfig({ scene, roomKey = null, role = null } = {}) {
    const qs = new URLSearchParams({ scene })
    if (roomKey) qs.set('roomKey', roomKey)
    if (role) qs.set('role', role)
    return request.get(`${RTC_CONFIG_URL}?${qs.toString()}`)
}
