import { keepPreviousData, useQuery } from '@tanstack/vue-query'
import type { Ref } from 'vue'

import type { Sale, SalePage } from '@/api/types'
import { get, type Period } from '@/features/expenses/api/expensesApi'

const BASE = '/api/sales'

/** Under this key is everything worked out from sales, so that one refresh reaches it all. */
export const ALL_SALES = ['sales'] as const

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
  })
}

/** Every sale of the period. The service takes its days only, not a batch. */
export function useSaleEntries(period: Ref<Period>, enabled?: Ref<boolean>) {
  return useQuery({
    queryKey: [...ALL_SALES, 'entries', period],
    queryFn: () => get<Sale[]>(`${BASE}/entries`, { from: period.value.from, to: period.value.to }),
    enabled,
  })
}

/** Where the farm app opens this harvest's form, to correct it there. */
export function farmHarvestLink(id: string): string {
  const farm = import.meta.env.VITE_FARM_APP_URL || 'http://localhost:3000'
  return `${farm}/harvest?edit=${encodeURIComponent(id)}`
}
