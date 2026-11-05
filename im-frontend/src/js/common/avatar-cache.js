import { reactive } from 'vue'
import { api } from './api-client.js'

/**
 * 头像加载器：本地缓存 + 并发上限。
 */
export function createAvatarCache({ concurrency = 3 } = {}) {
  const cache = reactive({})
  const queue = []
  const pending = new Set()
  let running = 0

  function pump() {
    while (running < concurrency && queue.length > 0) {
      const task = queue.shift()
      running++
      load(task).finally(() => {
        running--
        pump()
      })
    }
  }

  async function load({ username, resolve }) {
    try {
      const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
      if (response.ok) {
        const profile = await response.json()
        cache[username] = profile.avatar ? '/uploads/' + profile.avatar : null
      } else {
        cache[username] = null
      }
    } catch (e) {
      console.error('获取头像失败:', e)
      cache[username] = null
    } finally {
      pending.delete(username)
      resolve(cache[username] ?? null)
    }
  }

  function fetchAvatar(username) {
    if (!username) return Promise.resolve(null)
    if (cache[username] !== undefined) return Promise.resolve(cache[username])
    if (pending.has(username)) return Promise.resolve(undefined)
    pending.add(username)
    return new Promise((resolve) => {
      queue.push({ username, resolve })
      pump()
    })
  }

  return { cache, fetchAvatar }
}
