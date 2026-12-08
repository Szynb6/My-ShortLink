import { reactive } from 'vue'

let seed = 1

export const toastState = reactive({
  items: []
})

export function pushToast(message, type = 'info', duration = 3500) {
  const id = seed++
  toastState.items.push({ id, message, type })
  if (duration > 0) {
    setTimeout(() => dismissToast(id), duration)
  }
  return id
}

export function dismissToast(id) {
  const index = toastState.items.findIndex((item) => item.id === id)
  if (index !== -1) {
    toastState.items.splice(index, 1)
  }
}

export const toast = {
  success: (msg) => pushToast(msg, 'success'),
  error: (msg) => pushToast(msg, 'error', 4800),
  info: (msg) => pushToast(msg, 'info')
}
