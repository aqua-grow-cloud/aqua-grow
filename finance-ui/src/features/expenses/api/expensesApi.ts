import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/vue-query'
import type { Ref } from 'vue'

import { client, FILE_TIMEOUT_MS, sendKeyed } from '@/api/client'
import type {
  Expense, ExpenseDetail, ExpensePage, ExpenseSource, ExpenseStatus, ExpenseSummary, ExpenseType,
  ImportResult,
} from '@/api/types'

const BASE = '/api/expenses'

/** The expenses of these days, and of one batch if given. */
export interface Period {
  from?: string
  to?: string
  batchId?: string
}

export interface ExpenseQuery extends Period {
  type?: ExpenseType
  status?: ExpenseStatus
  needsReview?: boolean
  source?: ExpenseSource
  page: number
  size: number
}

const path = (id: string, action = '') => `${BASE}/${encodeURIComponent(id)}${action}`

export async function get<T>(url: string, params?: object): Promise<T> {
  const { data } = await client.get<T>(url, { params })
  return data
}

// Each write's body is JSON text, made once per dialog

/** The form that enters expenses, under which its unanswered writes are kept */
export const ENTER = 'expenses.enter'

export const enterExpense = (key: string, body: string) => sendKeyed<Expense>('post', BASE, key, body)

export const payExpense = (id: string) => (key: string, body: string) =>
  sendKeyed<ExpenseDetail>('post', path(id, '/payments'), key, body)

export const correctExpense = (id: string) => (key: string, body: string) =>
  sendKeyed<ExpenseDetail>('post', path(id, '/correct'), key, body)

export const cancelExpense = (id: string) => (key: string, body: string) =>
  sendKeyed<ExpenseDetail>('post', path(id, '/cancel'), key, body)

export const reviewExpense = (id: string) => (key: string, body: string) =>
  sendKeyed<ExpenseDetail>('put', path(id, '/review'), key, body)

export const reversePayment = (id: string) => (key: string, body: string) =>
  sendKeyed<ExpenseDetail>('post', `/api/payments/${encodeURIComponent(id)}/reverse`, key, body)

export async function importExpenses(key: string, file: File): Promise<ImportResult> {
  const form = new FormData()
  form.append('file', file)
  const { data } = await client.post<ImportResult>(`${BASE}/import`, form, {
    headers: { 'Idempotency-Key': key },
    timeout: FILE_TIMEOUT_MS,
  })
  return data
}

/** Saves the period's expenses, up to today, as a CSV file. */
export async function downloadExpenses(period: Period, fileName: string): Promise<true> {
  const { data } = await client.get<Blob>(`${BASE}/export`, {
    params: period, responseType: 'blob', timeout: FILE_TIMEOUT_MS,
  })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(data)
  link.download = fileName
  link.click()
  // The browser reads the address after the click
  setTimeout(() => URL.revokeObjectURL(link.href), 60_000)
  return true
}

/** Under this key is everything worked out from expenses, so that one refresh reaches it all. */
export const ALL = ['expenses'] as const

export function useExpenses(query: Ref<ExpenseQuery>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL, 'list', query],
    queryFn: () => get<ExpensePage>(BASE, query.value),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useSummary(period: Ref<Period>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL, 'summary', period],
    queryFn: () => get<ExpenseSummary>(`${BASE}/summary`, period.value),
    enabled,
  })
}

/** Every expense of the period up to today; their amounts add up to the summary's. */
export function useEntries(period: Ref<Period>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL, 'entries', period],
    queryFn: () => get<Expense[]>(`${BASE}/entries`, period.value),
    enabled,
  })
}

export function useExpenseDetail(id: string, enabled = true) {
  return useQuery({ queryKey: [...ALL, 'detail', id], queryFn: () => get<ExpenseDetail>(path(id)), enabled })
}

export function useRefreshExpenses() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: ALL })
}
