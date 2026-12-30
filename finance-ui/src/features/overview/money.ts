import { sumRupees } from '@/api/format'
import type { Batch, Expense, Sale } from '@/api/types'

export interface MonthMoney { month: string; sold: number; spent: number; net: number }
export interface BatchMoney { batchId: string | null; name: string; sold: number; spent: number; net: number }

function money(sales: Sale[], expenses: Expense[]) {
  const sold = sumRupees(...sales.map((sale) => sale.amount))
  const spent = sumRupees(...expenses.map((expense) => expense.amount))
  return { sold, spent, net: sumRupees(sold, -spent) }
}

/** What was sold and spent in each 'YYYY-MM' month, by the date each amount belongs to. */
export function moneyByMonth(sales: Sale[], expenses: Expense[], months: string[]): MonthMoney[] {
  return months.map((month) => ({
    month,
    ...money(
      sales.filter((sale) => sale.date?.startsWith(month)),
      expenses.filter((expense) => expense.date.startsWith(month)),
    ),
  }))
}

/**
 * What each batch cost and sold for, the busiest first. What has no batch, or one the farm no longer has, is one row,
 * so the rows add up to everything.
 */
export function moneyByBatch(sales: Sale[], expenses: Expense[], batches: Batch[]): BatchMoney[] {
  const names = new Map(batches.map((batch) => [batch.id, batch.name]))
  const known = (batchId: string | null) => (batchId !== null && names.has(batchId) ? batchId : null)
  const ids = new Set([...sales, ...expenses].map((entry) => known(entry.batchId)))
  return [...ids]
    .map((batchId) => ({
      batchId,
      name: batchId === null ? 'No batch' : names.get(batchId)!,
      ...money(
        sales.filter((sale) => known(sale.batchId) === batchId),
        expenses.filter((expense) => known(expense.batchId) === batchId),
      ),
    }))
    .filter((row) => row.sold !== 0 || row.spent !== 0)
    .sort((a, b) => (b.sold + b.spent) - (a.sold + a.spent))
}
