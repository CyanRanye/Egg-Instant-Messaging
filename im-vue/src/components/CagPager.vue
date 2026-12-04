<template>
  <div class="cagp-pagination">
    <button
      class="cagp-pager-btn"
      :disabled="page <= 1 || loading"
      @click="emit('change', page - 1)"
      title="上一页"
    >
      <i class="fas fa-chevron-left"></i>
    </button>
    <span class="cagp-pager-info">{{ displayInfo }}</span>
    <button
      class="cagp-pager-btn"
      :disabled="loading || (totalPages > 0 ? page >= totalPages : !hasNext)"
      @click="emit('change', page + 1)"
      title="下一页"
    >
      <i class="fas fa-chevron-right"></i>
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 通用分页器。
 * totalPages 已知（后端返回了总数）时按 totalPages 判断末页；
 * 未知（如推荐用户只有「是否还有下一页」）时传 0 并用 hasNext 控制。
 */
const props = defineProps({
  page: { type: Number, required: true },
  totalPages: { type: Number, default: 0 },
  hasNext: { type: Boolean, default: true },
  loading: { type: Boolean, default: false },
  info: { type: String, default: '' }
})

const emit = defineEmits(['change'])

const displayInfo = computed(() => {
  if (props.info) return props.info
  return props.totalPages > 0
    ? `${props.page} / ${props.totalPages}`
    : `第 ${props.page} 页`
})
</script>

<style scoped>
.cagp-pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding-top: 14px;
  margin-top: 6px;
  border-top: 1px solid #f1f3f4;
}

.cagp-pager-btn {
  width: 30px;
  height: 30px;
  border: 1px solid #e8eaed;
  border-radius: 6px;
  background: #fff;
  color: #5f6368;
  cursor: pointer;
  font-size: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.18s ease;
}

.cagp-pager-btn:hover:not(:disabled) {
  border-color: #1a73e8;
  color: #1a73e8;
  background: #e8f0fe;
}

.cagp-pager-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.cagp-pager-info {
  font-size: 13px;
  color: #5f6368;
  min-width: 56px;
  text-align: center;
}
</style>
