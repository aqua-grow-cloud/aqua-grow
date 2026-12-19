import { readonly, ref } from 'vue'

import { isUnknownOutcome } from '@/api/client'

/**
 * A write that takes an Idempotency-Key, from one dialog. {@link begin} makes the key when the dialog opens, so
 * every click and retry in it repeats that key; a click while a request is out sends nothing.
 *
 * After a failure whose outcome is unknown the body is frozen: the next send repeats the exact bytes, whatever the
 * form says now, so the warehouse answers with the first result instead of refusing a changed body. After a refusal
 * the form may be corrected and sent again under the same key, which the warehouse did not keep.
 */
export function useIdempotentWrite() {
  const key = ref('')
  const pending = ref(false)
  const frozen = ref(false)
  let frozenBody: string | null = null

  function begin() {
    key.value = crypto.randomUUID()
    frozenBody = null
    frozen.value = false
  }

  async function send<T>(body: unknown, request: (key: string, body: string) => Promise<T>): Promise<T | undefined> {
    if (pending.value) {
      return undefined
    }
    if (!key.value) {
      begin()
    }
    const text = frozenBody ?? JSON.stringify(body)
    pending.value = true
    try {
      const result = await request(key.value, text)
      frozenBody = null
      frozen.value = false
      return result
    } catch (error) {
      frozenBody = isUnknownOutcome(error) ? text : null
      frozen.value = frozenBody !== null
      throw error
    } finally {
      pending.value = false
    }
  }

  return { key: readonly(key), pending: readonly(pending), frozen: readonly(frozen), begin, send }
}
