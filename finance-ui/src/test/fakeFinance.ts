import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'

import { client, farmClient } from '@/api/client'

export interface SentRequest {
  method: string
  url: string
  params: Record<string, unknown>
  headers: Record<string, unknown>
  /** The body as sent: JSON text, or undefined. */
  body: string | undefined
  /** The file of a form upload. */
  file: File | undefined
  /** How long the browser waits for the answer, in milliseconds */
  timeout: number | undefined
}

/** What a route answers: a body, a refusal with the service's error shape, or no answer at all. */
export type Answer = { status?: number; body?: unknown; network?: 'down' }

export type Handler = (request: SentRequest) => Answer | Promise<Answer>

/**
 * Stands in for the finance service and the farm's api at the HTTP level: the screens' real API code runs, and each
 * request it sends is recorded. Routes are 'METHOD /path'; an unrouted request fails with a 404.
 */
export function fakeFinance(routes: Record<string, Handler>) {
  const sent: SentRequest[] = []
  const originals = [client.defaults.adapter, farmClient.defaults.adapter]

  const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
    const file = config.data instanceof FormData ? config.data.get('file') : null
    const request: SentRequest = {
      method: (config.method ?? 'get').toUpperCase(),
      url: config.url ?? '',
      params: (config.params ?? {}) as Record<string, unknown>,
      headers: { ...config.headers.toJSON() },
      body: typeof config.data === 'string' ? config.data : undefined,
      file: file instanceof File ? file : undefined,
      timeout: config.timeout,
    }
    sent.push(request)
    const handler = routes[`${request.method} ${request.url}`]
    const answer = handler ? await handler(request) : { status: 404, body: { message: `No route ${request.url}` } }
    if (answer.network === 'down') {
      throw new AxiosError('Network Error', 'ERR_NETWORK', config, {})
    }
    const status = answer.status ?? 200
    const response = { data: answer.body, status, statusText: '', headers: {}, config }
    if (status >= 400) {
      throw new AxiosError(`Request failed with status ${status}`, 'ERR_BAD_REQUEST', config, {}, response)
    }
    return response
  }
  client.defaults.adapter = adapter
  farmClient.defaults.adapter = adapter

  return {
    sent,
    /** Requests sent with this method to this path. */
    to(method: string, url: string) {
      return sent.filter((request) => request.method === method && request.url === url)
    },
    restore() {
      client.defaults.adapter = originals[0]
      farmClient.defaults.adapter = originals[1]
    },
  }
}

/** A refusal as the service words it. */
export function refusal(message: string, status = 400): Answer {
  return { status, body: { message, type: 'BUSINESS_ERROR' } }
}

/** The service did not answer: whether it acted is unknown. */
export const NO_ANSWER: Answer = { network: 'down' }
