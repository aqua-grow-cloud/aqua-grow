import { readonly, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { useNotifyStore } from '@/stores/useNotifyStore'

interface ApiActionOptions {
  /** Shown when the action succeeds; nothing is shown without it. */
  successMessage?: string
}

/**
 * Runs an API action, showing the warehouse's refusal message when it fails. A call while one is out sends nothing,
 * so a double click on a button is one request.
 *
 * @returns execute: the action's result, or undefined when it failed or was not sent
 */
export function useApiAction<T, Args extends unknown[] = []>(
  action: (...args: Args) => Promise<T>,
  options: ApiActionOptions = {},
) {
  const notifyStore = useNotifyStore()
  const pending = ref(false)
  const error = ref<string | null>(null)

  async function execute(...args: Args): Promise<T | undefined> {
    if (pending.value) {
      return undefined
    }
    pending.value = true
    error.value = null
    try {
      const result = await action(...args)
      if (options.successMessage) {
        notifyStore.notify(options.successMessage, 'success')
      }
      return result
    } catch (failure) {
      error.value = errorMessage(failure)
      notifyStore.notify(error.value, 'error')
      return undefined
    } finally {
      pending.value = false
    }
  }

  return { execute, pending: readonly(pending), error: readonly(error) }
}
