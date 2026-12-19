import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'

import { client } from '@/api/client'

export interface SentRequest {
  method: string
  url: string
  params: Record<string, unknown>
  headers: Record<string, unknown>
  /** The body as sent: JSON text, or undefined. */
  body: string | undefined
}

/** What a route answers: a body, a refusal with the warehouse's error shape, or no answer at all. */
export type Answer = { status?: number; body?: unknown; network?: 'down' }

type Handler = (request: SentRequest) => Answer | Promise<Answer>

/**
 * Stands in for the warehouse service at the HTTP level: the screens' real API code runs, and each request it sends
 * is recorded. Routes are 'METHOD /path'; an unrouted request fails the test with a 404.
 */
export function fakeWarehouse(routes: Record<string, Handler>) {
  const sent: SentRequest[] = []
  const original = client.defaults.adapter

  const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
    const request: SentRequest = {
      method: (config.method ?? 'get').toUpperCase(),
      url: config.url ?? '',
      params: (config.params ?? {}) as Record<string, unknown>,
      headers: { ...config.headers.toJSON() },
      body: typeof config.data === 'string' ? config.data : undefined,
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

  return {
    sent,
    /** Requests sent with this method to this path. */
    to(method: string, url: string) {
      return sent.filter((request) => request.method === method && request.url === url)
    },
    restore() {
      client.defaults.adapter = original
    },
  }
}

/** A refusal as the warehouse words it. */
export function refusal(message: string, status = 400): Answer {
  return { status, body: { message, type: 'BUSINESS_ERROR' } }
}

/** The warehouse did not answer: whether it acted is unknown. */
export const NO_ANSWER: Answer = { network: 'down' }
