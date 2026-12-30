import type { Sale, SalePage } from '@/api/types'

/** A harvest of batch b1, sold to a named buyer, unless told otherwise. */
export function sale(id: string, partial: Partial<Sale> = {}): Sale {
  return {
    id, date: '2026-12-12', buyer: 'Blue Delta Traders', batchId: 'b1', pondId: 'p1', weightKg: 1200, amount: 300000,
    ...partial,
  }
}

export function salesPage(items: Sale[], sold: number, total = items.length): SalePage {
  return { items, total, page: 0, size: 50, totals: { sold } }
}
