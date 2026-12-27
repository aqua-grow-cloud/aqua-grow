import { useQuery } from '@tanstack/vue-query'

import { sendKeyed } from '@/api/client'
import type { ConfirmedLease, Lease } from '@/api/types'
import { ALL, get } from '../../expenses/api/expensesApi'

const BASE = '/api/leases'

const path = (id: string, action = '') => `${BASE}/${encodeURIComponent(id)}${action}`

/** The form that enters leases, under which its unanswered writes are kept */
export const CONFIRM = 'leases.confirm'

export const confirmLease = (key: string, body: string) => sendKeyed<ConfirmedLease>('post', BASE, key, body)

export const endLease = (id: string) => (key: string, body: string) =>
  sendKeyed<Lease>('post', path(id, '/end'), key, body)

export const correctInstalment = (id: string) => (key: string, body: string) =>
  sendKeyed<Lease>('post', `/api/lease-instalments/${encodeURIComponent(id)}/correct`, key, body)

// What a lease costs and what is paid comes from its expenses, so its queries are refreshed with theirs

export function useLeases() {
  return useQuery({ queryKey: [...ALL, 'leases'], queryFn: () => get<Lease[]>(BASE) })
}

export function useLease(id: string, enabled = true) {
  return useQuery({ queryKey: [...ALL, 'leases', id], queryFn: () => get<Lease>(path(id)), enabled })
}
