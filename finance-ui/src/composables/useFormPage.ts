import { onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'

import { errorMessage } from '@/api/client'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { useRefreshExpenses } from '../features/expenses/api/expensesApi'
import type { useIdempotentWrite } from './useIdempotentWrite'

/**
 * Sends a form that fills a page, then moves on to another. Someone who left before the answer came is told, not moved.
 *
 * @param done said once it is recorded
 * @param next where to go then
 */
export function useFormPage(write: ReturnType<typeof useIdempotentWrite>, done: string, next: string) {
  const router = useRouter()
  const notifyStore = useNotifyStore()
  const refresh = useRefreshExpenses()

  let left = false
  onBeforeUnmount(() => { left = true })

  return async function submit(body: () => unknown, request: (key: string, body: string) => Promise<unknown>) {
    try {
      // Nothing comes back for a click while the request is out
      if (await write.send(write.frozen.value ? null : body(), request) === undefined) {
        return
      }
      void refresh()
      notifyStore.notify(done)
      if (!left) {
        await router.push(next)
      }
    } catch (failure) {
      notifyStore.notify(errorMessage(failure), 'error')
    }
  }
}
