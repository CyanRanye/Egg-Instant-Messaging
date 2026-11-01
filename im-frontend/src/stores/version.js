import { defineStore } from 'pinia'

export const useVersionStore = defineStore('version', () => {
  const version = '6.26.11.01' // 当前版本号
  const buildNumber = '261101' // 构建号
  const updateDate = '2026-11-01' // 更新日期
  const fileSize = '80.2 MB'  // 文件大小
  const fullVersion = `v${version}` // 完整版本号

  return {
    version,
    buildNumber,
    updateDate,
    fileSize,
    fullVersion
  }
})