import { keepPreviousData, useQuery } from '@tanstack/vue-query'
import type { Ref } from 'vue'

import { client } from '@/api/client'
import type { Sale, SalePage } from '@/api/types'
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

async function get<T>(url: string, params: object): Promise<T> {
  const { data } = await client.get<T>(url, { params, timeout: TIMEOUT_MS })
  return data
}

export interface SaleQuery {
  from?: string
  to?: string
  batchId?: string
  /** Part of the buyer's name, in any case */
  buyer?: string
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

/** Where the farm app opens this harvest's form, to correct it there. */
export function farmHarvestLink(id: string): string {
  const farm = import.meta.env.VITE_FARM_APP_URL || 'http://localhost:3000'
  return `${farm}/harvest?edit=${encodeURIComponent(id)}`
}
