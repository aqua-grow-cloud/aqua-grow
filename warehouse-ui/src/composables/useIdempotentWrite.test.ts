import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it, vi } from 'vitest'

import { useIdempotentWrite } from './useIdempotentWrite'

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
    const write = useIdempotentWrite()
    write.begin()
    const request = vi.fn().mockResolvedValue('done')

    await expect(write.send({ feedType: 'Grower', deltaKg: 80 }, request)).resolves.toBe('done')

    expect(write.key.value).toMatch(/^[0-9a-f-]{36}$/)
    expect(request).toHaveBeenCalledWith(write.key.value, '{"feedType":"Grower","deltaKg":80}')
  })

  it('resends the same key and the same bytes after a failure whose outcome is unknown, whatever the form says now',
    async () => {
      const write = useIdempotentWrite()
      write.begin()
      const request = vi.fn().mockRejectedValueOnce(networkFailure()).mockResolvedValueOnce('done')

      await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
      expect(write.frozen.value).toBe(true)
      await write.send({ deltaKg: 81 }, request)

      expect(request.mock.calls[1]).toEqual(request.mock.calls[0])
      expect(write.frozen.value).toBe(false)
    })

  it('treats a server error as unknown too', async () => {
    const write = useIdempotentWrite()
    write.begin()
    const request = vi.fn().mockRejectedValueOnce(refusal(503)).mockResolvedValueOnce('done')

    await expect(write.send({ deltaKg: 80 }, request)).rejects.toThrow()
    await write.send({ deltaKg: 81 }, request)

    expect(request.mock.calls[1]![1]).toBe('{"deltaKg":80}')
  })

  it('lets a corrected form be sent under the same key after a refusal, which the warehouse does not keep',
    async () => {
      const write = useIdempotentWrite()
      write.begin()
      const request = vi.fn().mockRejectedValueOnce(refusal(400)).mockResolvedValueOnce('done')

      await expect(write.send({ deltaKg: 0 }, request)).rejects.toThrow()
      expect(write.frozen.value).toBe(false)
      await write.send({ deltaKg: 5 }, request)

      expect(request.mock.calls[1]).toEqual([request.mock.calls[0]![0], '{"deltaKg":5}'])
    })

  it('makes a new key each time a dialog opens', () => {
    const write = useIdempotentWrite()
    write.begin()
    const first = write.key.value
    write.begin()
    expect(write.key.value).not.toBe(first)
  })

  it('sends one request for a double click', async () => {
    const write = useIdempotentWrite()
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
})
