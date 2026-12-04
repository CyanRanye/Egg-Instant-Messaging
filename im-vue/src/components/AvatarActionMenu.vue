<template>
  <div
    v-if="visible"
    class="aam-menu"
    :style="menuStyle"
    @click.stop
  >
    <button class="aam-item" @click="$emit('view-profile')">
      <i class="fas fa-address-card"></i> 查看资料
    </button>
    <button class="aam-item" @click="$emit('start-secret-chat')">
      <i class="fas fa-lock"></i> 发起密聊
    </button>
  </div>
</template>

<script setup>
defineProps({
  visible: { type: Boolean, default: false },
  menuStyle: { type: Object, default: () => ({}) }
})
defineEmits(['view-profile', 'start-secret-chat'])
</script>

<style scoped>
.aam-menu {
  position: fixed;
  z-index: 12000;
  min-width: 140px;
  background: #fff;
  border: 1px solid #e8e8e8;
  border-radius: 10px;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.14);
  padding: 6px;
}
.aam-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  border: none;
  background: transparent;
  padding: 9px 12px;
  border-radius: 6px;
  font-size: 13px;
  color: #333;
  cursor: pointer;
  text-align: left;
}
.aam-item:hover { background: #f2f5fb; color: #2f6fed; }
.aam-item i { width: 16px; text-align: center; }
</style>
