<script setup>
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-vue-next'
import { dismissToast, toastState } from '@/utils/toast'
</script>

<template>
  <div class="toast-stack" aria-live="polite" aria-atomic="true">
    <div
      v-for="item in toastState.items"
      :key="item.id"
      class="toast-item"
      :class="`toast-${item.type}`"
      role="status"
    >
      <CheckCircle2 v-if="item.type === 'success'" :size="16" class="toast-icon" />
      <AlertCircle v-else-if="item.type === 'error'" :size="16" class="toast-icon" />
      <Info v-else :size="16" class="toast-icon" />
      <span class="toast-message">{{ item.message }}</span>
      <button type="button" class="toast-close" aria-label="关闭提示" @click="dismissToast(item.id)">
        <X :size="14" />
      </button>
    </div>
  </div>
</template>

<style scoped>
.toast-stack {
  position: fixed;
  top: 16px;
  right: 16px;
  z-index: 9999;
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: min(360px, calc(100vw - 32px));
  pointer-events: none;
}

.toast-item {
  pointer-events: auto;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 11px 12px;
  background: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-lg);
  font-size: 0.8125rem;
  color: var(--text-primary);
}

.toast-icon {
  flex-shrink: 0;
  margin-top: 2px;
}

.toast-success .toast-icon {
  color: var(--success-text);
}

.toast-error {
  border-color: #fecaca;
}

.toast-error .toast-icon {
  color: var(--danger-text);
}

.toast-info .toast-icon {
  color: var(--accent);
}

.toast-message {
  flex: 1;
  word-break: break-word;
}

.toast-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
}

.toast-close:hover {
  background: var(--bg-subtle);
  color: var(--text-primary);
}
</style>
