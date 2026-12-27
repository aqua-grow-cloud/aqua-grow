import { readonly, ref } from 'vue'

import { isUnknownOutcome, mayFollowRecordedTry } from '@/api/client'
import { keycloak } from '@/plugins/keycloak'

const PREFIX = 'warehouse-ui.write.'

interface Write {
  scope: string
  /** Where the write is kept: the login, the form's namespace and the scope */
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

/** The start of the names of one form's writes. Only the same login of the same farm sees them. */
function namesOf(namespace: string): string {
  const { tenant_id: farm = '', sub = '' } = (keycloak.tokenParsed ?? {}) as { tenant_id?: string; sub?: string }
  return `${PREFIX}${farm}:${sub}|${namespace}|`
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

function keep(write: Write, body: string) {
  sessionStorage.setItem(write.name, JSON.stringify({ key: write.key, body }))
}

/** Removes a write that is settled, unless a newer one has taken its place. */
function forget(write: Write) {
  if (read(write.name)?.key === write.key) {
    sessionStorage.removeItem(write.name)
  }
}

/** This login's writes of a form that are out or whose outcome is not known. */
export function unansweredWrites(namespace: string): { scope: string; body: unknown }[] {
  const start = namesOf(namespace)
  return Object.keys(sessionStorage).filter((name) => name.startsWith(start)).flatMap((name) => {
    const stored = read(name)
    return stored ? [{ scope: name.slice(start.length), body: JSON.parse(stored.body) as unknown }] : []
  })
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
 * form says now, so the warehouse answers with the first result instead of refusing a changed body. A write is kept
 * in session storage from the moment it is sent, under its login, namespace and scope (the item, or the one "new"
 * form), so closing the dialog, leaving the screen or reloading the page, even while it is out, brings it back with
 * its key and body: it cannot be made twice. It is forgotten once it succeeds, once it is refused (the warehouse
 * keeps no key for a refusal, so the corrected form may go under the same key), and on sign-out. A refused retry
 * that does not rule out the first try, such as one with an expired login, does not count as a refusal.
 */
export function useIdempotentWrite(namespace: string) {
  let current: Write = { scope: '', name: '', key: '', frozenBody: null }
  const key = ref('')
  const pending = ref(false)
  const frozen = ref(false)

  /** Opens the dialog for a scope: its frozen write if it has one, else a new key. */
  function begin(scope = '') {
    const name = `${namesOf(namespace)}${scope}`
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
    const isRetry = write.frozenBody !== null
    const text = write.frozenBody ?? JSON.stringify(body)
    keep(write, text)
    pending.value = true
    try {
      const result = await request(write.key, text)
      write.frozenBody = null
      forget(write)
      // Done: the next send in this scope is a new write
      write.key = ''
      return result
    } catch (error) {
      if (isUnknownOutcome(error) || (isRetry && mayFollowRecordedTry(error))) {
        write.frozenBody = text
      } else {
        write.frozenBody = null
        forget(write)
      }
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
