import { ref } from 'vue'

/**
 * APP 私聊跨层共享状态（极简）。
 *
 * APP 私聊在重构成 Web PrivateChat.vue 移植版之后，消息数据与 WebSocket
 * 全部由 AppPrivateChat.vue 单组件内部持有（每次开会话都拉云端、不写本地）。
 * 这里只放 AppMain 跨层需要的最小状态：底部 Tab 的红点总数。
 * 这样既能给 Tab 栏显示未读，又避免再引入一套 WS / 消息数据源（防止双连接互顶）。
 */

const totalUnread = ref(0)

/** 新组件在未读总数变化时调用 */
function syncPrivateUnread(n) {
  totalUnread.value = Number(n) || 0
}

/** 登出时清空红点 */
function resetPrivateStatus() {
  totalUnread.value = 0
}

export {
  totalUnread,
  syncPrivateUnread,
  resetPrivateStatus,
}

export default function usePrivateStatus() {
  return { totalUnread, syncPrivateUnread, resetPrivateStatus }
}