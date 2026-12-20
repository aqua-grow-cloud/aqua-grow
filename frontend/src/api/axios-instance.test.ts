import { describe, it, expect, beforeEach } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import type { InternalAxiosRequestConfig } from 'axios'
import { AXIOS_INSTANCE } from './axios-instance'
import { useAquaStore } from '../stores/useAquaStore'

const failing = (seen: number[]) => async (config: InternalAxiosRequestConfig) => {
  seen.push(useAquaStore().activeRequests)
  throw Object.assign(new Error('Request failed'), { config, response: { status: 500, data: {} } })
}

describe('background requests', () => {
  beforeEach(() => setActivePinia(createPinia()))

  it('neither block the screen nor report their failure', async () => {
    const seen: number[] = []
    await expect(AXIOS_INSTANCE.get('/x', { background: true, adapter: failing(seen) })).rejects.toThrow()
    expect(seen).toEqual([0])
    expect(useAquaStore().globalMessage).toBeNull()
  })

  it('leave other requests as they were', async () => {
    const seen: number[] = []
    await expect(AXIOS_INSTANCE.get('/x', { adapter: failing(seen) })).rejects.toThrow()
    expect(seen).toEqual([1])
    expect(useAquaStore().globalMessage).toBe('Request failed')
  })
})
