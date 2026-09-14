import { ref } from 'vue'

/**
 * APP 端群聊跨层共享状态
 * ------------------------------------------------------------
 * 用途：AppMain 底部 Tab 栏「群聊」红点显示未读总数。
 * 原则：与 privateStatus.js 保持一致，保持无依赖、够用即可。
 */

/** 群聊未读消息总数 */
const totalUnread = ref(0)

function syncGroupUnread(n) {
  totalUnread.value = Number(n) || 0
}

/** 退出登录时清零，避免把上个账号的未读数带到下个账号 */
function resetGroupStatus() {
  totalUnread.value = 0
}

export { totalUnread, syncGroupUnread, resetGroupStatus }