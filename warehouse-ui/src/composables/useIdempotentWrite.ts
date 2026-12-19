import { readonly, ref } from 'vue'

import { isUnknownOutcome } from '@/api/client'

interface Write {
  key: string
  /** The JSON text sent, kept while the warehouse may have acted on it */
  frozenBody: string | null
}

/**
 * A write that takes an Idempotency-Key, from one dialog. {@link begin} makes the key when the dialog opens, so
 * every click and retry in it repeats that key; a click while a request is out sends nothing.
 *
 * After a failure whose outcome is unknown the body is frozen: the next send repeats the exact bytes, whatever the
 * form says now, so the warehouse answers with the first result instead of refusing a changed body. A frozen write
 * outlives its dialog: opening the dialog again for the same scope (the same item, or the one "new" form) brings it
 * back with its key and body, so closing and reopening cannot make it twice. After a refusal the form may be
 * corrected and sent again under the same key, which the warehouse did not keep.
 */
export function useIdempotentWrite() {
  const writes = new Map<string, Write>()
  let current: Write = { key: '', frozenBody: null }
  const key = ref('')
  const pending = ref(false)
  const frozen = ref(false)

  function show() {
    key.value = current.key
    frozen.value = current.frozenBody !== null
  }

  /** Opens the dialog for a scope: its frozen write if it has one, else a new key. */
  function begin(scope = '') {
    const kept = writes.get(scope)
    if (kept && kept.frozenBody !== null) {
      current = kept
    } else {
      current = { key: crypto.randomUUID(), frozenBody: null }
      writes.set(scope, current)
    }
    show()
  }

  /** The request a frozen write will repeat, for the form to show; null when nothing is frozen. */
  function frozenRequest(): unknown {
    return current.frozenBody === null ? null : JSON.parse(current.frozenBody)
  }

  async function send<T>(body: unknown, request: (key: string, body: string) => Promise<T>): Promise<T | undefined> {
    if (pending.value) {
      return undefined
    }
    if (!current.key) {
      begin()
    }
    const write = current
    const text = write.frozenBody ?? JSON.stringify(body)
    pending.value = true
    try {
      const result = await request(write.key, text)
      write.frozenBody = null
      // Done: the next opening of this scope is a new write
      write.key = ''
      for (const [scope, kept] of writes) {
        if (kept === write) {
          writes.delete(scope)
        }
      }
      return result
    } catch (error) {
      write.frozenBody = isUnknownOutcome(error) ? text : null
      throw error
    } finally {
      pending.value = false
      if (write === current) {
        frozen.value = write.frozenBody !== null
      }
    }
  }

  return { key: readonly(key), pending: readonly(pending), frozen: readonly(frozen), begin, frozenRequest, send }
}
