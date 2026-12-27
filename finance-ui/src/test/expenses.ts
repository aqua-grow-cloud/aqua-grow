import type { Expense, ExpenseDetail, ExpensePage } from '@/api/types'

/** A paid feed expense that someone typed in, unless told otherwise. */
export function expense(id: string, partial: Partial<Expense> = {}): Expense {
  const amount = partial.amount ?? 59500
  const settled = partial.settled ?? amount
  return {
    id, date: '2026-12-03', type: 'FEED', detail: null, amount, settled, due: amount - settled,
    status: settled === amount ? 'PAID' : settled === 0 ? 'UNPAID' : 'PART_PAID',
    description: null, payee: null, batchId: null, batchName: null, source: 'ENTERED', sourceId: null,
    needsReview: false, legacyMacro: null, legacyCategory: null, legacySubType: null,
    createdAt: '2026-12-03T06:00:00Z', createdBy: 'ravi', ...partial,
  }
}

export function pageOf(items: Expense[], total = items.length): ExpensePage {
  return { items, total, page: 0, size: 50 }
}

export function detailOf(item: Expense, partial: Partial<ExpenseDetail> = {}): ExpenseDetail {
  return { expense: item, payments: [], history: [], ...partial }
}
