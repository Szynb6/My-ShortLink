<script setup>
import { ref, watch } from 'vue'
import { X } from 'lucide-vue-next'

const props = defineProps({
  open: {
    type: Boolean,
    default: false
  },
  title: {
    type: String,
    required: true
  },
  width: {
    type: String,
    default: '520px'
  }
})

const emit = defineEmits(['close'])
const dialogRef = ref(null)

watch(
  () => props.open,
  (isOpen) => {
    const el = dialogRef.value
    if (!el) return
    if (isOpen && !el.open) {
      el.showModal()
    } else if (!isOpen && el.open) {
      el.close()
    }
  },
  { flush: 'post' }
)

function onBackdropClick(event) {
  if (event.target === dialogRef.value) {
    emit('close')
  }
}

function onCancel(event) {
  event.preventDefault()
  emit('close')
}
</script>

<template>
  <dialog
    ref="dialogRef"
    class="app-dialog"
    :style="{ '--dialog-width': width }"
    @click="onBackdropClick"
    @cancel="onCancel"
  >
    <div class="app-dialog-inner">
      <header class="app-dialog-header">
        <h2 class="app-dialog-title">{{ title }}</h2>
        <button type="button" class="btn btn-ghost btn-icon" aria-label="关闭弹窗" @click="emit('close')">
          <X :size="16" />
        </button>
      </header>
      <div class="app-dialog-body">
        <slot />
      </div>
      <footer v-if="$slots.footer" class="app-dialog-footer">
        <slot name="footer" />
      </footer>
    </div>
  </dialog>
</template>

<style scoped>
.app-dialog {
  width: min(var(--dialog-width, 520px), calc(100vw - 32px));
  max-height: calc(100vh - 40px);
  margin: auto;
  padding: 0;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  color: var(--text-primary);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
}

.app-dialog::backdrop {
  background: rgba(17, 24, 39, 0.36);
}

.app-dialog-inner {
  display: flex;
  flex-direction: column;
  max-height: calc(100vh - 40px);
}

.app-dialog-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 18px;
  border-bottom: 1px solid var(--border-subtle);
}

.app-dialog-title {
  margin: 0;
  font-size: 1rem;
  font-weight: 600;
}

.app-dialog-body {
  padding: 18px;
  overflow-y: auto;
}

.app-dialog-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  padding: 12px 18px;
  border-top: 1px solid var(--border-subtle);
  background: var(--bg-canvas);
}
</style>
