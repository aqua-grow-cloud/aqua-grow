import axios, { type AxiosInstance, type AxiosRequestConfig, isAxiosError } from 'axios'

import { keycloak } from '@/plugins/keycloak'
import type { ErrorResponse } from './types'

/** After this a call counts as unanswered. */
const TIMEOUT_MS = 30_000
/** For whole files, which take longer. */
export const FILE_TIMEOUT_MS = 120_000

/** The finance service. */
export const client = withLogin(axios.create({
  baseURL: import.meta.env.VITE_FINANCE_URL || 'http://localhost:8093',
  timeout: TIMEOUT_MS,
}))

/** The farm's own api. Finance only reads it, for the names of batches. */
export const farmClient = withLogin(axios.create({
  baseURL: import.meta.env.VITE_FARM_API_URL || 'http://localhost:8080',
  timeout: TIMEOUT_MS,
}))

/** Sends the user's login with every call. */
function withLogin(instance: AxiosInstance): AxiosInstance {
  instance.interceptors.request.use(async (config) => {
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

  instance.interceptors.response.use(undefined, async (error: unknown) => {
    // One retry after a forced refresh, as in frontend/; a second 401 goes to the login page
    if (isAxiosError(error) && error.response?.status === 401 && error.config) {
      const config = error.config as AxiosRequestConfig & { _retried?: boolean }
      if (!config._retried) {
        config._retried = true
        try {
          await keycloak.updateToken(-1)
          return instance(config)
        } catch {
          keycloak.login()
        }
      }
    }
    return Promise.reject(error)
  })
  return instance
}

/**
 * Sends a write that takes an Idempotency-Key. The body is JSON text made once by the caller, so a retry sends the
 * same bytes the service hashed the first time.
 */
export async function sendKeyed<T>(
  method: 'post' | 'put', url: string, key: string, body: string | null, timeout = TIMEOUT_MS,
): Promise<T> {
  const { data } = await client.request<T>({
    method,
    timeout,
    url,
    data: body ?? undefined,
    headers: { 'Idempotency-Key': key, ...(body === null ? {} : { 'Content-Type': 'application/json' }) },
    // Axios would parse and re-serialise; the text is sent as it is
    transformRequest: [(text: unknown) => text],
  })
  return data
}

/** The message to show for a failed call: the service's own reason when it gave one. */
export function errorMessage(error: unknown): string {
  if (isAxiosError<ErrorResponse>(error)) {
    const message = error.response?.data?.message
    if (typeof message === 'string' && message.trim()) {
      return message
    }
    if (!error.response) {
      return 'Finance could not be reached. Try again.'
    }
    if (error.response.status === 403) {
      return "You don't have access to finance."
    }
  }
  return 'An unexpected error occurred. Please try again.'
}

/**
 * Whether the service may have carried out a write that failed: no answer, or a server error. Refusals (4xx) are
 * certain not to have happened, and the service does not keep their keys.
 */
export function isUnknownOutcome(error: unknown): boolean {
  if (!isAxiosError(error)) {
    return true
  }
  return !error.response || error.response.status >= 500
}

/**
 * Whether a refused retry leaves open, or even confirms, that an earlier try with the same key was carried out.
 * 401, 403, 408, 413 and 429 can come before the service looks at the key. 422 says that the key is already used, so
 * an earlier try was recorded. The other refusals (400, 404, 409) count as proof that none was: past the check of the
 * body's fields, a request only runs when no earlier one with its key was recorded. For sales a 404 is not that proof:
 * a payment recorded before its harvest went also answers 404, and To do shows it.
 */
export function mayFollowRecordedTry(error: unknown): boolean {
  return isAxiosError(error) && [401, 403, 408, 413, 422, 429].includes(error.response?.status ?? 0)
}
