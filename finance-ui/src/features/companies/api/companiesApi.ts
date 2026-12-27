import { useQuery } from '@tanstack/vue-query'

import { sendKeyed } from '@/api/client'
import type { ServiceBill, ServiceCompany } from '@/api/types'
import { ALL, get } from '../../expenses/api/expensesApi'

const COMPANIES = '/api/service-companies'
const BILLS = '/api/service-bills'

/** The form that enters bills, under which its unanswered write is kept */
export const CONFIRM = 'service-bills.confirm'

export const addCompany = (key: string, body: string) => sendKeyed<ServiceCompany>('post', COMPANIES, key, body)

export const changeCompany = (id: string) => (key: string, body: string) =>
  sendKeyed<ServiceCompany>('put', `${COMPANIES}/${encodeURIComponent(id)}`, key, body)

export const confirmBill = (key: string, body: string) => sendKeyed<ServiceBill>('post', BILLS, key, body)

export const correctBill = (id: string) => (key: string, body: string) =>
  sendKeyed<ServiceBill>('post', `${BILLS}/${encodeURIComponent(id)}/correct`, key, body)

export const cancelBill = (id: string) => (key: string, body: string) =>
  sendKeyed<ServiceBill>('post', `${BILLS}/${encodeURIComponent(id)}/cancel`, key, body)

// What a bill costs and what is paid comes from its expense, so these queries are refreshed with those

export function useCompanies() {
  return useQuery({ queryKey: [...ALL, 'companies'], queryFn: () => get<ServiceCompany[]>(COMPANIES) })
}

/** The latest month first, also cancelled ones. */
export function useBills() {
  return useQuery({ queryKey: [...ALL, 'bills'], queryFn: () => get<ServiceBill[]>(BILLS) })
}
