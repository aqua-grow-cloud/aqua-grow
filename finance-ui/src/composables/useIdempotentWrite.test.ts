import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it, vi } from 'vitest'

import { keycloak } from '@/plugins/keycloak'
import { clearFrozenWrites, unansweredWrites, useIdempotentWrite } from './useIdempotentWrite'

function refusal(status: number): AxiosError {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('refused', 'ERR_BAD_REQUEST', config, null, {
    status, statusText: '', headers: {}, config, data: { message: 'No', type: 'BUSINESS_ERROR' },
  })
}

function networkFailure(): AxiosError {
  return new AxiosError('Network Error', 'ERR_NETWORK', { headers: new AxiosHeaders() }, {})
}

describe('useIdempotentWrite', () => {
  it('makes a key when the dialog opens and sends it with the body as JSON text', async () => {
    const write = useIdempotentWrite('test')
    write.begin()
    const request = vi.fn().mockResolvedValue('done')

    await expect(write.send({ feedType: 'Grower', deltaKg: 80 }, request)).resolves.toBe('done')

    expect(write.key.value).toMatch(/^[0-9a-f-]{36}$/)
    expect(request).toHaveBeenCalledWith(write.key.value, '{"feedType":"Grower","deltaKg":80}')
  })

  it('resends the same key and the same bytes after a failure whose outcome is unknown, whatever the form says now',
    async () => {
      const write = useIdempotentWrite('test')
      write.begin()
      const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockResolvedValueOnce('done')

      await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
      expect(write.frozen.value).toBe(true)
      await write.send({ deltaKg: 81 }, request)

      expect(request.mock.calls[1]).toEqual(request.mock.calls[0])
      expect(write.frozen.value).toBe(false)
    })

  it('treats a server error as unknown too', async () => {
    const write = useIdempotentWrite('test')
    write.begin()
    const request = vi.fn().mockRejectedValueOnce(refusal(503)).mockResolvedValueOnce('done')

    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
    await write.send({ deltaKg: 81 }, request)

    expect(request.mock.calls[1]![1]).toBe('{"deltaKg":80}')
  })

  it('lets a corrected form be sent under the same key after a refusal, which the service does not keep',
    async () => {
      const write = useIdempotentWrite('test')
      write.begin()
      const request = vi.fn().mockRejectedValueOnce(refusal(400)).mockResolvedValueOnce('done')

      await expect(write.send({ deltaKg: 0 }, request)).rejects.toThrow()
      expect(write.frozen.value).toBe(false)
      await write.send({ deltaKg: 5 }, request)

      expect(request.mock.calls[1]).toEqual([request.mock.calls[0]![0], '{"deltaKg":5}'])
    })

  it('makes a new key each time a dialog opens', () => {
    const write = useIdempotentWrite('test')
    write.begin()
    const first = write.key.value
    write.begin()
    expect(write.key.value).not.toBe(first)
  })

  it('sends one request for a double click', async () => {
    const write = useIdempotentWrite('test')
    write.begin()
    let finish: (value: string) => void = () => {}
    const request = vi.fn(() => new Promise<string>((resolve) => { finish = resolve }))

    const first = write.send({ deltaKg: 80 }, request)
    const second = write.send({ deltaKg: 80 }, request)
    finish('done')

    await expect(first).resolves.toBe('done')
    await expect(second).resolves.toBeUndefined()
    expect(request).toHaveBeenCalledTimes(1)
  })

  it('keeps a frozen write when its dialog is closed and opened again, so Retry cannot make it twice', async () => {
    const write = useIdempotentWrite('test')
    write.begin('item-a')
    const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockResolvedValueOnce('done')
    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()

    write.begin('item-a')

    expect(write.frozen.value).toBe(true)
    expect(write.frozenRequest()).toEqual({ deltaKg: 80 })
    await write.send({ deltaKg: 1 }, request)
    expect(request.mock.calls[1]).toEqual(request.mock.calls[0])
  })

  it('keeps each item its own frozen write while another is opened', async () => {
    const write = useIdempotentWrite('test')
    write.begin('item-a')
    const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockResolvedValue('done')
    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
    const keyA = write.key.value

    write.begin('item-b')
    expect(write.frozen.value).toBe(false)
    expect(write.frozenRequest()).toBeNull()
    expect(write.key.value).not.toBe(keyA)
    await write.send({ deltaKg: 5 }, request)

    write.begin('item-a')
    expect(write.frozen.value).toBe(true)
    expect(write.key.value).toBe(keyA)
  })

  it('makes a new key for an item once its write has gone through', async () => {
    const write = useIdempotentWrite('test')
    write.begin('item-a')
    await write.send({ deltaKg: 80 }, vi.fn().mockResolvedValue('done'))
    const first = write.key.value

    write.begin('item-a')

    expect(write.key.value).not.toBe(first)
    expect(write.frozen.value).toBe(false)
  })

  it('keeps a frozen write when the screen is left and opened again', async () => {
    const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockResolvedValueOnce('done')
    const before = useIdempotentWrite('expenses.pay')
    before.begin('item-a')
    await expect(before.send({ deltaKg: 80 }, request)).rejects.toThrow()

    // The page is gone; a new one makes its own instance
    const after = useIdempotentWrite('expenses.pay')
    after.begin('item-a')

    expect(after.frozen.value).toBe(true)
    expect(after.key.value).toBe(before.key.value)
    expect(after.frozenRequest()).toEqual({ deltaKg: 80 })
    await after.send({ deltaKg: 1 }, request)
    expect(request.mock.calls[1]).toEqual(request.mock.calls[0])
  })

  it('keeps a frozen write across a reload, in session storage, with only its key and body', async () => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    await expect(write.send({ deltaKg: 80 }, vi.fn().mockRejectedValue(networkFailure()))).rejects.toThrow()

    const stored = Object.keys(sessionStorage).map((name) => JSON.parse(sessionStorage.getItem(name)!))
    expect(stored).toEqual([{ key: write.key.value, body: '{"deltaKg":80}' }])

    // A reload: nothing in memory, only what the session kept
    vi.resetModules()
    const reloaded = await import('./useIdempotentWrite')
    const again = reloaded.useIdempotentWrite('expenses.pay')
    again.begin('item-a')
    expect(again.key.value).toBe(write.key.value)
    expect(again.frozen.value).toBe(true)
  })

  it('keeps forms apart', async () => {
    const write = useIdempotentWrite('orders.create')
    write.begin('new')
    await expect(write.send({ quantity: 1 }, vi.fn().mockRejectedValue(networkFailure()))).rejects.toThrow()

    const other = useIdempotentWrite('suppliers.create')
    other.begin('new')

    expect(other.frozen.value).toBe(false)
    expect(other.key.value).not.toBe(write.key.value)
  })

  it('forgets the stored write once it succeeds, or is refused', async () => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    const request = vi.fn()
      .mockRejectedValueOnce(networkFailure()).mockResolvedValueOnce('done')
      .mockRejectedValueOnce(networkFailure()).mockRejectedValueOnce(refusal(400))
    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
    await write.send({}, request)
    expect(sessionStorage.length).toBe(0)

    write.begin('item-b')
    await expect(write.send({ deltaKg: 5 }, request)).rejects.toThrow()
    expect(sessionStorage.length).toBe(1)
    await expect(write.send({}, request)).rejects.toThrow()
    expect(sessionStorage.length).toBe(0)
  })

  it('forgets every stored write on sign-out', async () => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    await expect(write.send({ deltaKg: 80 }, vi.fn().mockRejectedValue(networkFailure()))).rejects.toThrow()
    sessionStorage.setItem('unrelated', 'kept')

    clearFrozenWrites()

    expect(Object.keys(sessionStorage)).toEqual(['unrelated'])
    const after = useIdempotentWrite('expenses.pay')
    after.begin('item-a')
    expect(after.frozen.value).toBe(false)
  })

  it('ignores a corrupt stored entry', () => {
    sessionStorage.setItem('finance-ui.write.:|expenses.pay|item-a', '{not json')
    sessionStorage.setItem('finance-ui.write.:|expenses.pay|item-b', JSON.stringify({ key: 1, body: '{}' }))
    sessionStorage.setItem('finance-ui.write.:|expenses.pay|item-c', JSON.stringify({ key: 'k', body: '{oops' }))
    const write = useIdempotentWrite('expenses.pay')

    for (const scope of ['item-a', 'item-b', 'item-c']) {
      write.begin(scope)
      expect(write.frozen.value).toBe(false)
      expect(write.key.value).toMatch(/^[0-9a-f-]{36}$/)
    }
  })

  it('is kept from the moment it is sent, so a reload while it is out cannot make it twice', async () => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    void write.send({ deltaKg: 80 }, () => new Promise(() => {}))

    const reloaded = useIdempotentWrite('expenses.pay')
    reloaded.begin('item-a')

    expect(reloaded.frozen.value).toBe(true)
    expect(reloaded.key.value).toBe(write.key.value)
  })

  it.each([401, 403, 408, 413, 422, 429])('stays frozen when a retry gets a %i, which does not undo the first try',
    async (status) => {
      const write = useIdempotentWrite('expenses.pay')
      write.begin('item-a')
      const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockRejectedValueOnce(refusal(status))
        .mockResolvedValueOnce('done')
      await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
      await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()

      expect(write.frozen.value).toBe(true)
      expect(sessionStorage.length).toBe(1)
      await write.send({ deltaKg: 1 }, request)
      expect(request.mock.calls[2]).toEqual(request.mock.calls[0])
    })

  it('is not frozen by a first try that was refused for its login', async () => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    await expect(write.send({ deltaKg: 80 }, vi.fn().mockRejectedValue(refusal(401)))).rejects.toThrow()

    expect(write.frozen.value).toBe(false)
    expect(sessionStorage.length).toBe(0)
  })

  it.each([400, 404, 409])('is forgotten when a retry gets a %i', async (status) => {
    const write = useIdempotentWrite('expenses.pay')
    write.begin('item-a')
    const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockRejectedValueOnce(refusal(status))
    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()

    expect(write.frozen.value).toBe(false)
    expect(sessionStorage.length).toBe(0)
  })

  describe('when the answer to a write comes after its screen was left and the write finished on a new one', () => {
    /** Sends a write whose answer is still out, and finishes it from a new screen. */
    async function finishedElsewhere() {
      let resolve: (value: string) => void = () => {}
      let reject: (error: Error) => void = () => {}
      const left = useIdempotentWrite('expenses.pay')
      left.begin('item-a')
      const late = left.send({ deltaKg: 80 }, () => new Promise<string>((res, rej) => { resolve = res; reject = rej }))

      const back = useIdempotentWrite('expenses.pay')
      back.begin('item-a')
      await back.send({}, vi.fn().mockResolvedValue('done'))
      back.begin('item-a')
      return { late, back, resolve, reject }
    }

    it.each([
      ['a success', null],
      ['a refusal', refusal(400)],
      ['no answer', networkFailure()],
    ])('leaves a newer write alone: %s', async (_, error) => {
      const { late, back, resolve, reject } = await finishedElsewhere()
      await expect(back.send({ deltaKg: 5 }, vi.fn().mockRejectedValue(networkFailure()))).rejects.toThrow()

      if (error) {
        reject(error)
        await expect(late).rejects.toThrow()
      } else {
        resolve('done')
        await late
      }

      expect(unansweredWrites('expenses.pay')).toEqual([{ scope: 'item-a', body: { deltaKg: 5 } }])
      const stored = Object.keys(sessionStorage).map((name) => JSON.parse(sessionStorage.getItem(name)!))
      expect(stored).toEqual([{ key: back.key.value, body: '{"deltaKg":5}' }])
    })

    it('does not bring the finished write back', async () => {
      const { late, reject } = await finishedElsewhere()

      reject(networkFailure())
      await expect(late).rejects.toThrow()

      expect(unansweredWrites('expenses.pay')).toEqual([])
    })
  })

  it('belongs to one login of one farm', async () => {
    const login = keycloak.tokenParsed
    try {
      keycloak.tokenParsed = { sub: 'a', tenant_id: 'farm-1' }
      const write = useIdempotentWrite('expenses.pay')
      write.begin('item-a')
      await expect(write.send({ deltaKg: 80 }, vi.fn().mockRejectedValue(networkFailure()))).rejects.toThrow()

      for (const other of [{ sub: 'b', tenant_id: 'farm-1' }, { sub: 'a', tenant_id: 'farm-2' }]) {
        keycloak.tokenParsed = other
        write.begin('item-a')
        expect(write.frozen.value).toBe(false)
        expect(unansweredWrites('expenses.pay')).toEqual([])
      }

      keycloak.tokenParsed = { sub: 'a', tenant_id: 'farm-1' }
      expect(unansweredWrites('expenses.pay')).toEqual([{ scope: 'item-a', body: { deltaKg: 80 } }])
      expect(unansweredWrites('expenses')).toEqual([])
    } finally {
      keycloak.tokenParsed = login
    }
  })
})
