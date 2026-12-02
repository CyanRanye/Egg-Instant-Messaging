/** 安装包管理接口 */
import { request } from '@/api/request.js'

export function getClientPackages(channel) {
  const params = new URLSearchParams()
  if (channel) params.set('channel', channel)
  const query = params.toString()
  return request.get(`/admin/client-packages${query ? `?${query}` : ''}`)
}

export function uploadClientPackage(formData) {
  return request.upload('/admin/client-packages/upload', formData)
}

export function removeClientPackage(id) {
  return request.post('/admin/client-packages/delete', { id })
}
