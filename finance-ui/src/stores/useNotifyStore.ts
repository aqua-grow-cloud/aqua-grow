import { defineStore } from 'pinia'
import { ref } from 'vue'

export type NotificationType = 'success' | 'error'

/** The one snackbar of the app. */
export const useNotifyStore = defineStore('notify', () => {
  const message = ref<string | null>(null)
  const type = ref<NotificationType>('success')
  const visible = ref(false)

  function notify(text: string, kind: NotificationType = 'success') {
    message.value = text
    type.value = kind
    visible.value = true
  }

  function clear() {
    visible.value = false
  }

  return { message, type, visible, notify, clear }
})
