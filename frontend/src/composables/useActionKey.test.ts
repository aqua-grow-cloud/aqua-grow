import { describe, it, expect } from 'vitest'
import { useActionKey } from './useActionKey'

const refused = { response: { status: 400, data: { message: 'Daily maximum exceeded' } } }
const lost = new Error('Network Error')
const gatewayDown = { response: { status: 502, data: {} } }
const retryable = { response: { status: 400, data: { code: 'RETRYABLE', message: 'Still being changed' } } }

async function attempt(send: ReturnType<typeof useActionKey>['send'], body: unknown, outcome?: unknown) {
  let used = ''
  await send(body, async (key) => {
    used = key
    if (outcome) throw outcome
  }).catch(() => undefined)
  return used
}

function deferred() {
  let resolve: () => void = () => {}
  let reject: (error: unknown) => void = () => {}
  const promise = new Promise<void>((yes, no) => { resolve = yes; reject = no })
  return { promise, settle: (error?: unknown) => (error ? reject(error) : resolve()) }
}

describe('useActionKey', () => {
  it('gives every new action its own key', async () => {
    const { send } = useActionKey()
    const first = await attempt(send, { amount: 40 })
    const second = await attempt(send, { amount: 40 })
    expect(first).toBeTruthy()
    expect(second).not.toBe(first)
  })

  it('shares one key between submits of the same body still in flight', async () => {
    const { send } = useActionKey()
    const keys: string[] = []
    let release: () => void = () => {}
    const answer = new Promise<void>((resolve) => { release = resolve })
    const request = async (key: string) => { keys.push(key); await answer }
    const both = Promise.all([send({ amount: 40 }, request), send({ amount: 40 }, request)])
    release()
    await both
    expect(keys[1]).toBe(keys[0])
  })

  it.each([['a lost answer', lost], ['a gateway error', gatewayDown], ['an answer the api marks retryable', retryable]])(
    'keeps the key after %s', async (_, outcome) => {
      const { send } = useActionKey()
      const first = await attempt(send, { amount: 40 }, outcome)
      expect(await attempt(send, { amount: 40 })).toBe(first)
    })

  it.each([
    ['refusal then lost answer', refused, lost],
    ['lost answer then refusal', lost, refused],
    ['refusal then success', refused, undefined],
    ['success then refusal', undefined, refused],
  ])('holds the key while another send of it is running (%s)', async (_, first, second) => {
    const { send } = useActionKey()
    const calls = [deferred(), deferred()]
    const keys: string[] = []
    const request = (key: string) => calls[keys.push(key) - 1]?.promise ?? Promise.resolve()
    const one = send({ amount: 40 }, request).catch(() => undefined)
    const two = send({ amount: 40 }, request).catch(() => undefined)
    calls[0]!.settle(first)
    await one
    // the second is still running: this submit is the same action
    expect(await attempt(send, { amount: 40 }, lost)).toBe(keys[0])
    calls[1]!.settle(second)
    await two
  })

  it('frees the key once no send is running and one of them was answered for good', async () => {
    const { send } = useActionKey()
    const calls = [deferred(), deferred()]
    let n = 0
    const keys: string[] = []
    const request = (key: string) => { keys.push(key); return calls[n++]!.promise }
    const one = send({ amount: 40 }, request).catch(() => undefined)
    const two = send({ amount: 40 }, request).catch(() => undefined)
    calls[1]!.settle()
    await two
    calls[0]!.settle(refused)
    await one
    expect(await attempt(send, { amount: 40 })).not.toBe(keys[0])
  })

  it('keeps a running key when another body is sent in between', async () => {
    const { send } = useActionKey()
    const running = deferred()
    let first = ''
    const one = send({ amount: 40 }, (key) => { first = key; return running.promise })
    await attempt(send, { amount: 80 })
    expect(await attempt(send, { amount: 40 }, lost)).toBe(first)
    running.settle()
    await one
  })

  it('drops an unanswered key once the form has moved on', async () => {
    const { send } = useActionKey()
    const first = await attempt(send, { amount: 40 }, lost)
    await attempt(send, { amount: 80 })
    expect(await attempt(send, { amount: 40 })).not.toBe(first)
  })

  it('takes a new key after a refusal', async () => {
    const { send } = useActionKey()
    const first = await attempt(send, { amount: 40 }, refused)
    expect(await attempt(send, { amount: 40 })).not.toBe(first)
  })

  it('takes a new key when the body changes', async () => {
    const { send } = useActionKey()
    const first = await attempt(send, { amount: 40 }, lost)
    expect(await attempt(send, { amount: 80 })).not.toBe(first)
  })
})
