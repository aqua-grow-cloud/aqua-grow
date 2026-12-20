import { v4 as uuid } from 'uuid'

interface Failure {
  response?: { status?: number; data?: { code?: string } }
}

/** Whether the request may still take effect, or have done so, so that the same request must be sent again. */
function isUnsettled(error: unknown): boolean {
  const response = (error as Failure).response
  return !response?.status || response.status >= 500 || response.data?.code === 'RETRYABLE'
}

interface Action {
  key: string
  /** Sends under this key that have not ended yet. */
  running: number
  /** One of its sends was done or refused for good. */
  answered: boolean
}

/**
 * The Idempotency-Key of one kind of user action. Submitting the same body again while it is in flight, or after it
 * got no final answer, is the same action and keeps its key. The key is freed once it has a final answer, done or
 * refused, and no send of it is still running. An unanswered key is also dropped when another body is sent.
 */
export function useActionKey() {
  const actions = new Map<string, Action>()

  async function send<T>(body: unknown, request: (idempotencyKey: string) => Promise<T>): Promise<T> {
    const json = JSON.stringify(body)
    for (const [other, action] of actions) {
      if (other !== json && action.running === 0) actions.delete(other)
    }
    const action = actions.get(json) ?? { key: uuid(), running: 0, answered: false }
    actions.set(json, action)
    action.running++
    try {
      const result = await request(action.key)
      action.answered = true
      return result
    } catch (error) {
      if (!isUnsettled(error)) action.answered = true
      throw error
    } finally {
      action.running--
      if (action.running === 0 && action.answered) actions.delete(json)
    }
  }

  return { send }
}
