import { describe, it, expect } from 'vitest'
import { useActionKey } from './useActionKey'

const refused = { response: { status: 400, data: { message: 'Daily maximum exceeded' } } }
const lost = new Error('Network Error')
const gatewayDown = { response: { status: 502, data: {} } }
const warehouseDown = {
  response: { status: 400, data: { message: 'The feed warehouse cannot be reached. Try again in a few minutes.' } },
}

async function attempt(send: ReturnType<typeof useActionKey>['send'], body: unknown, outcome?: unknown) {
  let used = ''
  await send(body, async (key) => {
    used = key
    if (outcome) throw outcome
  }).catch(() => undefined)
  return used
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

  it.each([['a lost answer', lost], ['a gateway error', gatewayDown], ['an unreachable warehouse', warehouseDown]])(
    'keeps the key after %s', async (_, outcome) => {
      const { send } = useActionKey()
      const first = await attempt(send, { amount: 40 }, outcome)
      expect(await attempt(send, { amount: 40 })).toBe(first)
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
