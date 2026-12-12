/**
 * 聊天消息时间格式化
 */

function isSameDay(date1, date2) {
  return date1.getFullYear() === date2.getFullYear() &&
    date1.getMonth() === date2.getMonth() &&
    date1.getDate() === date2.getDate()
}

function isYesterday(date, now) {
  const yesterday = new Date(now)
  yesterday.setDate(yesterday.getDate() - 1)
  return isSameDay(date, yesterday)
}

function formatTime(timeString) {
  if (!timeString) return ''
  const date = new Date(timeString)
  const now = new Date()
  if (isSameDay(now, date)) {
    return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  } else if (isYesterday(date, now)) {
    return `昨天 ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  } else if (now.getFullYear() === date.getFullYear()) {
    return `${date.getMonth() + 1}月${date.getDate()}日 ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  }
  return `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日 ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
}

/**
 * 转成后端 @DateTimeFormat(iso = DATE_TIME) 能解析的本地时间串。
 * withMillis=true 用于毫秒精度的表
 * 游标截到秒会把同一秒内更早的消息整段跳过，翻历史直接漏消息。
 */
function toLocalDateTimeString(date, withMillis = false) {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  const base = `${year}-${month}-${day}T${hours}:${minutes}:${seconds}`
  if (!withMillis) return base
  return `${base}.${String(date.getMilliseconds()).padStart(3, '0')}`
}

function getDateDividerText(date) {
  const now = new Date()
  const msgDate = new Date(date)
  if (isSameDay(now, msgDate)) return '今天'
  if (isYesterday(msgDate, now)) return '昨天'
  if (now.getFullYear() === msgDate.getFullYear()) return `${msgDate.getMonth() + 1}月${msgDate.getDate()}日`
  return `${msgDate.getFullYear()}年${msgDate.getMonth() + 1}月${msgDate.getDate()}日`
}

function shouldInsertDateDivider(messagesList, msgDate) {
  if (messagesList.length === 0) return true
  const lastMsg = messagesList[messagesList.length - 1]
  if (lastMsg.type === 'divider') return false
  if (!lastMsg.timestamp) return false
  return !isSameDay(new Date(lastMsg.timestamp), new Date(msgDate))
}

export { formatTime, isSameDay, isYesterday, toLocalDateTimeString, getDateDividerText, shouldInsertDateDivider }
