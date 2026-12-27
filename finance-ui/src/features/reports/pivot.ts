import { type Expense, EXPENSE_TYPES } from '@/api/types'

export type GroupBy = 'batch' | 'type'

export interface PivotRow {
  name: string
  byMonth: number[]
  total: number
}

export interface PivotGroup extends PivotRow {
  /** The types within a batch, or the batches within a type */
  parts: PivotRow[]
}

export interface ExpensePivot {
  groups: PivotGroup[]
  totals: number[]
  grandTotal: number
}

/** Adds rupees in whole paise, so no rounding noise builds up. */
function sum(values: number[]): number {
  return values.reduce((total, value) => total + Math.round(value * 100), 0) / 100
}

function batchName(expense: Expense): string {
  if (expense.batchId === null && expense.batchName !== null) {
    // Only the name is known, which may or may not mean the farm's batch of that name
    return `${expense.batchName} (from a file)`
  }
  return expense.batchName ?? 'Whole farm'
}

/** The expenses under each key and name, in the order of the names. */
function split(expenses: Expense[], by: GroupBy): { name: string; expenses: Expense[] }[] {
  const groups = new Map<string, { name: string; expenses: Expense[] }>()
  // Newest first, so a renamed batch goes by its latest name
  for (const expense of expenses) {
    const name = by === 'type' ? EXPENSE_TYPES[expense.type] : batchName(expense)
    const key = by === 'batch' && expense.batchId !== null ? `id:${expense.batchId}` : `name:${name}`
    const group = groups.get(key) ?? { name, expenses: [] }
    group.expenses.push(expense)
    groups.set(key, group)
  }
  return [...groups.values()].sort((a, b) => a.name.localeCompare(b.name))
}

function row(name: string, expenses: Expense[], months: string[]): PivotRow {
  const byMonth = months.map((month) => sum(
    expenses.filter((expense) => expense.date.startsWith(month)).map((expense) => expense.amount)))
  return { name, byMonth, total: sum(byMonth) }
}

/** Batches or types down, months across, with the other of the two nested. Every total is the sum of its entries. */
export function pivotExpenses(expenses: Expense[], months: string[], by: GroupBy): ExpensePivot {
  const shown = expenses
    .filter((expense) => months.includes(expense.date.slice(0, 7)))
    .sort((a, b) => b.date.localeCompare(a.date))
  const groups = split(shown, by).map((group) => ({
    ...row(group.name, group.expenses, months),
    parts: split(group.expenses, by === 'batch' ? 'type' : 'batch')
      .map((part) => row(part.name, part.expenses, months)),
  }))
  const { byMonth, total } = row('Total', shown, months)
  return { groups, totals: byMonth, grandTotal: total }
}

/** 'YYYY-MM' months from {@code first} to {@code last}, both included. */
export function monthsBetween(first: string, last: string): string[] {
  const months: string[] = []
  for (let month = first; month <= last; month = monthsAfter(month, 1)) {
    months.push(month)
  }
  return months
}

/** The month {@code count} months after {@code month}, or before it when negative. */
export function monthsAfter(month: string, count: number): string {
  const [year, number] = month.split('-').map(Number) as [number, number]
  const index = year * 12 + number - 1 + count
  return `${Math.floor(index / 12)}-${String((index % 12) + 1).padStart(2, '0')}`
}
