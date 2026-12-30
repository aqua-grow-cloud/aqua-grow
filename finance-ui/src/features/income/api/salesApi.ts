import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/vue-query'
import type { Ref } from 'vue'

import { client, sendKeyed } from '@/api/client'
import type { Sale, SaleDetail, SalePage, SalePayment, SaleSummary, SaleTodo, SaleStatus } from '@/api/types'
import type { Period } from '@/features/expenses/api/expensesApi'

const BASE = '/api/sales'

/** Under this key is everything worked out from sales, so that one refresh reaches it all. */
export const ALL_SALES = ['sales'] as const

/**
 * Every sale is read from the farm, which the service gives up on after 30 seconds with words to show. The browser
 * waits longer, so that they arrive, and asks only once more.
 */
const ASKING = { retry: 1 }
const TIMEOUT_MS = 45_000

async function get<T>(url: string, params?: object): Promise<T> {
  const { data } = await client.get<T>(url, { params, timeout: TIMEOUT_MS })
  return data
}

export interface SaleQuery {
  from?: string
  to?: string
  batchId?: string
  /** Part of the buyer's name, in any case */
  buyer?: string
  status?: SaleStatus
  /** Only what is unpaid or part-paid */
  open?: boolean
  page: number
  size: number
}

export function useSales(query: Ref<SaleQuery>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL_SALES, 'list', query],
    queryFn: () => get<SalePage>(BASE, query.value),
    placeholderData: keepPreviousData,
    enabled,
    ...ASKING,
  })
}

/** Every sale of the period. The service takes its days only, not a batch. */
export function useSaleEntries(period: Ref<Period>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL_SALES, 'entries', period],
    queryFn: () => get<Sale[]>(`${BASE}/entries`, { from: period.value.from, to: period.value.to }),
    enabled,
    ...ASKING,
  })
}

const path = (id: string) => `${BASE}/${encodeURIComponent(id)}`

export function useSale(id: string) {
  return useQuery({
    queryKey: [...ALL_SALES, 'detail', id],
    queryFn: () => get<SaleDetail>(path(id)),
    ...ASKING,
  })
}

/** What was sold and received in the period, and what buyers owe for every date. */
export function useSaleSummary(period: Ref<Period>) {
  return useQuery({
    queryKey: [...ALL_SALES, 'summary', period],
    queryFn: () => get<SaleSummary>(`${BASE}/summary`, { from: period.value.from, to: period.value.to }),
    ...ASKING,
  })
}

export function useSaleTodo() {
  return useQuery({ queryKey: [...ALL_SALES, 'to-do'], queryFn: () => get<SaleTodo>(`${BASE}/to-do`), ...ASKING })
}

// Each write's body is JSON text, made once per dialog

/** The namespaces under which unanswered writes are kept */
export const SALE_PAYMENT = 'sales.pay'
export const PAY_IN_FULL = 'sales.payInFull'

export const paySale = (id: string) => (key: string, body: string) =>
  sendKeyed<SaleDetail>('post', `${path(id)}/payments`, key, body, TIMEOUT_MS)

export const payInFull = (key: string, body: string) =>
  sendKeyed<{ paid: number }>('post', `${BASE}/payments`, key, body, TIMEOUT_MS)

export const reverseSalePayment = (id: string) => (key: string, body: string) =>
  sendKeyed<{ payments: SalePayment[] }>('post', `/api/sale-payments/${encodeURIComponent(id)}/reverse`, key, body)

export function useRefreshSales() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: ALL_SALES })
}

/** Where the farm app opens this harvest's form, to correct it there. */
export function farmHarvestLink(id: string): string {
  const farm = import.meta.env.VITE_FARM_APP_URL || 'http://localhost:3000'
  return `${farm}/harvest?edit=${encodeURIComponent(id)}`
}
