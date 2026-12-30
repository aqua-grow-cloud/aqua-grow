import type { Sale, SaleDetail, SalePage, SalePayment, SaleStatus } from '@/api/types'

/** A harvest of batch b1, sold to a named buyer and not paid for, unless told otherwise. */
export function sale(id: string, partial: Partial<Sale> = {}): Sale {
  const amount = partial.amount ?? 300000
  const paid = partial.paid ?? 0
  const status: SaleStatus = paid === amount ? 'PAID' : paid > amount ? 'OVERPAID' : paid === 0 ? 'UNPAID' : 'PART_PAID'
  return {
    id, date: '2026-12-12', buyer: 'Blue Delta Traders', batchId: 'b1', pondId: 'p1', weightKg: 1200, amount, paid,
    due: amount - paid, status, ...partial,
  }
}

export function salesPage(items: Sale[], sold: number, total = items.length, paid = 0, owed = sold - paid): SalePage {
  return { items, total, page: 0, size: 50, totals: { sold, paid, owed } }
}

/** Cash for harvest h1, standing, unless told otherwise. */
export function salePayment(id: string, partial: Partial<SalePayment> = {}): SalePayment {
  return {
    id, harvestId: 'h1', date: '2026-12-14', method: 'CASH', amount: 500, reversed: false, reversalOf: null,
    reason: null, createdAt: '2026-12-14T06:00:00Z', createdBy: 'ravi', ...partial,
  }
}

export function saleDetail(item: Sale, payments: SalePayment[] = []): SaleDetail {
  return { sale: item, payments }
}
