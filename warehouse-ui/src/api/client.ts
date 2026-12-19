import axios, { type AxiosRequestConfig, isAxiosError } from 'axios'

import { keycloak } from '@/plugins/keycloak'
import type { ErrorResponse } from './types'

/** The warehouse service. Every call carries the operator's login; nothing here ever handles a feed token. */
export const client = axios.create({
  baseURL: import.meta.env.VITE_WAREHOUSE_URL || 'http://localhost:8092',
})

client.interceptors.request.use(async (config) => {
  if (keycloak.authenticated) {
    try {
      await keycloak.updateToken(70)
    } catch (error) {
      console.error('Failed to refresh token', error)
      keycloak.login()
    }
    if (keycloak.token) {
      config.headers.Authorization = `Bearer ${keycloak.token}`
    }
  }
  return config
})

client.interceptors.response.use(undefined, async (error: unknown) => {
  // One retry after a forced refresh, as in frontend/; a second 401 goes to the login page
  if (isAxiosError(error) && error.response?.status === 401 && error.config) {
    const config = error.config as AxiosRequestConfig & { _retried?: boolean }
    if (!config._retried) {
      config._retried = true
      try {
        await keycloak.updateToken(-1)
        return client(config)
      } catch {
        keycloak.login()
      }
    }
  }
  return Promise.reject(error)
})

/**
 * Sends a write that takes an Idempotency-Key. The body is JSON text made once by the caller, so a retry sends the
 * same bytes the warehouse hashed the first time.
 */
export async function sendKeyed<T>(method: 'post' | 'put', url: string, key: string, body: string | null): Promise<T> {
  const { data } = await client.request<T>({
    method,
    url,
    data: body ?? undefined,
    headers: { 'Idempotency-Key': key, ...(body === null ? {} : { 'Content-Type': 'application/json' }) },
    // Axios would parse and re-serialise; the text is sent as it is
    transformRequest: [(text: unknown) => text],
  })
  return data
}

/** The message to show for a failed call: the warehouse's own reason when it gave one. */
export function errorMessage(error: unknown): string {
  if (isAxiosError<ErrorResponse>(error)) {
    const message = error.response?.data?.message
    if (typeof message === 'string' && message.trim()) {
      return message
    }
    if (!error.response) {
      return 'The warehouse could not be reached. Try again.'
    }
    if (error.response.status === 403) {
      return "You don't have access to the warehouse."
    }
  }
  return 'An unexpected error occurred. Please try again.'
}

/**
 * Whether the warehouse may have carried out a write that failed: no answer, or a server error. Refusals (4xx) are
 * certain not to have happened, and the warehouse does not keep their keys.
 */
export function isUnknownOutcome(error: unknown): boolean {
  if (!isAxiosError(error)) {
    return true
  }
  return !error.response || error.response.status >= 500
}
