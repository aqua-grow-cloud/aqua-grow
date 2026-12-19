import { readonly, ref } from 'vue'

import { isUnknownOutcome } from '@/api/client'

const PREFIX = 'warehouse-ui.write.'

interface Write {
  scope: string
  /** Where a frozen write is kept: the form's namespace and the scope */
  name: string
  key: string
  /** The JSON text sent, kept while the warehouse may have acted on it */
  frozenBody: string | null
}

/** A stored entry is only ever {key, body}: no login, no feed token. */
interface StoredWrite {
  key: string
  body: string
}

function read(name: string): StoredWrite | null {
  try {
    const raw = sessionStorage.getItem(name)
    if (raw === null) {
      return null
    }
    const entry: unknown = JSON.parse(raw)
    if (typeof entry === 'object' && entry !== null && 'key' in entry && 'body' in entry
      && typeof entry.key === 'string' && entry.key && typeof entry.body === 'string') {
      JSON.parse(entry.body)
      return { key: entry.key, body: entry.body }
    }
  } catch {
    // A corrupt entry is no write at all
  }
  sessionStorage.removeItem(name)
  return null
}

function keep(write: Write) {
  if (write.frozenBody === null) {
    sessionStorage.removeItem(write.name)
  } else {
    sessionStorage.setItem(write.name, JSON.stringify({ key: write.key, body: write.frozenBody }))
  }
}

/** Forgets every frozen write, as on sign-out. */
export function clearFrozenWrites() {
  for (const name of Object.keys(sessionStorage)) {
    if (name.startsWith(PREFIX)) {
      sessionStorage.removeItem(name)
    }
  }
}

/**
 * A write that takes an Idempotency-Key, from one dialog of the form {@code namespace}. {@link begin} makes the key
 * when the dialog opens, so every click and retry in it repeats that key; a click while a request is out sends
 * nothing.
 *
 * After a failure whose outcome is unknown the body is frozen: the next send repeats the exact bytes, whatever the
 * form says now, so the warehouse answers with the first result instead of refusing a changed body. A frozen write
 * is kept in session storage under its namespace and scope (the item, or the one "new" form), so closing the
 * dialog, leaving the screen or reloading the page brings it back with its key and body: it cannot be made twice.
 * It is forgotten once it succeeds, once it is refused (the warehouse keeps no key for a refusal, so the corrected
 * form may go under the same key), and on sign-out.
 */
export function useIdempotentWrite(namespace: string) {
  let current: Write = { scope: '', name: '', key: '', frozenBody: null }
  const key = ref('')
  const pending = ref(false)
  const frozen = ref(false)

  /** Opens the dialog for a scope: its frozen write if it has one, else a new key. */
  function begin(scope = '') {
    const name = `${PREFIX}${namespace}.${scope}`
    const stored = read(name)
    current = stored
      ? { scope, name, key: stored.key, frozenBody: stored.body }
      : { scope, name, key: crypto.randomUUID(), frozenBody: null }
    key.value = current.key
    frozen.value = current.frozenBody !== null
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
      begin(current.scope)
    }
    const write = current
    const text = write.frozenBody ?? JSON.stringify(body)
    pending.value = true
    try {
      const result = await request(write.key, text)
      write.frozenBody = null
      keep(write)
      // Done: the next send in this scope is a new write
      write.key = ''
      return result
    } catch (error) {
      write.frozenBody = isUnknownOutcome(error) ? text : null
      keep(write)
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
