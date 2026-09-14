import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useUserStore = defineStore('user', () => {
  const username = ref('')
  const avatarUrl = ref('')
  const avatarLetter = ref('')
  const onlineCount = ref(0)
  const preloaded = ref(false)

  const defaultAvatar = computed(() => {
    return 'data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZD0iTTEyIDJDNi40NzcgMiAyIDYuNDc3IDIgMTJzNC40NzcgMTAgMTAgMTAtNC40NzcgMTAtMTBTMTcuNTIzIDIgMTIgMnptMCAyYzQuNDE4IDAgOCAzLjU4MiA4IDhzLTMuNTgyIDgtOCA4LTgtMy41ODItOC04IDMuNTgyLTggOC04eiIgZmlsbD0iIzQyOTllMSIvPjxwYXRoIGQ9Ik0xMiA1Yy0xLjY1MyAwLTMgMS4zNDctMyAzczEuMzQ3IDMgMyAzIDMtMS4zNDcgMy0zLTEuMzQ3LTMtMy0zem0wIDdjLTIuMjA5IDAtNCAxLjc5MS00IDRoOGMwLTEuNjU3LTEuNzkxLTMtMy0zeiIgZmlsbD0iIzQyOTllMSIvPjwvc3ZnPg=='
  })

  function setUserInfo(name, avatar, letter) {
    username.value = name || ''
    avatarUrl.value = avatar || ''
    avatarLetter.value = letter || ''
  }

  function setAvatar(url) {
    avatarUrl.value = url || ''
  }

  function setOnlineCount(count) {
    onlineCount.value = count
  }

  function setPreloaded(value) {
    preloaded.value = value
  }

  return {
    username,
    avatarUrl,
    avatarLetter,
    onlineCount,
    preloaded,
    defaultAvatar,
    setUserInfo,
    setAvatar,
    setOnlineCount,
    setPreloaded
  }
})