import { AxiosError, AxiosHeaders, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, describe, expect, it } from 'vitest'

import { client, errorMessage, sendKeyed } from './client'

const originalAdapter = client.defaults.adapter

afterEach(() => {
  client.defaults.adapter = originalAdapter
})

function failure(status: number | null, data?: unknown): AxiosError {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('failed', 'ERR', config, {}, status === null ? undefined : {
    status, statusText: '', headers: {}, config, data,
  })
}

describe('sendKeyed', () => {
  it('sends the key, the login and the body text unchanged', async () => {
    let seen: InternalAxiosRequestConfig | undefined
    client.defaults.adapter = async (config) => {
      seen = config
      return { data: { ok: true }, status: 200, statusText: 'OK', headers: {}, config }
    }

    await sendKeyed('post', '/api/operator/stock/adjustments', 'key-1', '{"deltaKg":80.0}')

    expect(seen?.headers['Idempotency-Key']).toBe('key-1')
    expect(seen?.headers.Authorization).toBe('Bearer mock-token')
    expect(seen?.headers['Content-Type']).toBe('application/json')
    expect(seen?.data).toBe('{"deltaKg":80.0}')
  })

  it('sends no body when there is none', async () => {
    let seen: InternalAxiosRequestConfig | undefined
    client.defaults.adapter = async (config) => {
      seen = config
      return { data: {}, status: 200, statusText: 'OK', headers: {}, config }
    }

    await sendKeyed('put', '/api/operator/orders/o1/receive', 'key-2', null)

    expect(seen?.headers['Idempotency-Key']).toBe('key-2')
    expect(seen?.data).toBeUndefined()
  })
})

describe('errorMessage', () => {
  it("shows the warehouse's own refusal", () => {
    expect(errorMessage(failure(400, { message: 'Only 40 kg of Grower 3mm can be reserved', type: 'BUSINESS_ERROR' })))
      .toBe('Only 40 kg of Grower 3mm can be reserved')
  })

  it('says when the warehouse could not be reached', () => {
    expect(errorMessage(failure(null))).toBe('The warehouse could not be reached. Try again.')
  })

  it('says when access is refused without a reason', () => {
    expect(errorMessage(failure(403))).toBe("You don't have access to the warehouse.")
  })
})

it('gives up on a call that hangs, so the person can close the form and retry', () => {
  expect(client.defaults.timeout).toBeGreaterThan(0)
})
