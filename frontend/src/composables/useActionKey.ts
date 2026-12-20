import { v4 as uuid } from 'uuid'

/** How the api starts its answer when the warehouse did not answer it. */
const WAREHOUSE_SILENT = 'The feed warehouse cannot be reached'

interface Failure {
  response?: { status?: number; data?: { message?: string } }
}

/** Whether the request may still have taken effect, so that the same request must be sent again. */
function isUnanswered(error: unknown): boolean {
  const response = (error as Failure).response
  return !response?.status || response.status >= 500 || !!response.data?.message?.startsWith(WAREHOUSE_SILENT)
}

/**
 * The Idempotency-Key of one kind of user action. Submitting the same body again while it is in flight, or after it
 * got no answer, is the same action and keeps its key. Anything answered, done or refused, frees the key.
 */
export function useActionKey() {
  let pending: { body: string; key: string } | null = null

  function forget(key: string) {
    if (pending?.key === key) pending = null
  }

  async function send<T>(body: unknown, request: (idempotencyKey: string) => Promise<T>): Promise<T> {
    const json = JSON.stringify(body)
    if (pending?.body !== json) pending = { body: json, key: uuid() }
    const { key } = pending
    try {
      const result = await request(key)
      forget(key)
      return result
    } catch (error) {
      if (!isUnanswered(error)) forget(key)
      throw error
    }
  }

  return { send }
}
