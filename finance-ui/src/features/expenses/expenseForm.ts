import type { LocationQuery } from 'vue-router'

import { parseRupees, today } from '@/api/format'
import { EXPENSE_TYPES, type Expense, type ExpenseRequest, type ExpenseType } from '@/api/types'

/** A batch as an expense names it: without an id when it came from a file. */
export interface BatchChoice {
  id: string | null
  name: string
}

/** An expense being typed. */
export interface ExpenseForm {
  date: string
  type: ExpenseType | null
  detail: string
  amount: string
  description: string
  payee: string
  /** Null for the whole farm */
  batch: BatchChoice | null
}

/** An amount as a field shows it: '5,92,350'. */
export function amountText(amount: number): string {
  return amount.toLocaleString('en-IN', { minimumFractionDigits: Number.isInteger(amount) ? 0 : 2 })
}

export function emptyForm(): ExpenseForm {
  return { date: today(), type: null, detail: '', amount: '', description: '', payee: '', batch: null }
}

export function toForm(expense: Expense | ExpenseRequest): ExpenseForm {
  return {
    date: expense.date,
    type: expense.type,
    detail: expense.detail ?? '',
    amount: amountText(expense.amount),
    description: expense.description ?? '',
    payee: expense.payee ?? '',
    batch: expense.batchName === null ? null : { id: expense.batchId, name: expense.batchName },
  }
}

export function toRequest(form: ExpenseForm): ExpenseRequest {
  const text = (value: string) => value.trim() || null
  return {
    date: form.date,
    type: form.type!,
    detail: text(form.detail),
    amount: parseRupees(form.amount)!,
    description: text(form.description),
    payee: text(form.payee),
    batchId: form.batch?.id ?? null,
    batchName: form.batch?.name ?? null,
  }
}

export function isExpenseType(value: unknown): value is ExpenseType {
  return typeof value === 'string' && Object.keys(EXPENSE_TYPES).includes(value)
}

/** The form that a link to /expenses/new fills in. What makes no sense is left for the person to enter. */
export function formFromAddress(query: LocationQuery): ExpenseForm {
  const text = (name: string) => (typeof query[name] === 'string' ? query[name] : '')
  const batchName = text('batchName') || text('batchId')
  return {
    ...emptyForm(),
    date: /^\d{4}-\d{2}-\d{2}$/.test(text('date')) ? text('date') : today(),
    type: isExpenseType(query.type) ? query.type : null,
    detail: text('detail'),
    amount: text('amount'),
    description: text('description'),
    batch: batchName ? { id: text('batchId') || null, name: batchName } : null,
  }
}

/** What is wrong with a typed amount, or null. Nothing is said about an empty field. */
export function amountError(text: string, mayBeNegative = false): string | null {
  if (!text.trim()) {
    return null
  }
  const amount = parseRupees(text)
  if (amount === null) {
    return 'Write it as 5,92,350 or 592350.50, with at most two decimals'
  }
  return amount <= 0 && !mayBeNegative ? 'The amount must be more than zero' : null
}

/** The same for an amount that may be zero. */
export function notNegativeError(text: string): string | null {
  const amount = parseRupees(text)
  if (amount === null) {
    return amountError(text)
  }
  return amount < 0 ? 'The amount cannot be less than zero' : null
}

export function isComplete(form: ExpenseForm, mayBeNegative = false): boolean {
  return form.date !== '' && form.type !== null && form.amount.trim() !== ''
    && amountError(form.amount, mayBeNegative) === null
}

/** The labels a copied expense had in the farm app. */
export function oldLabels(expense: Expense): string {
  return [expense.legacyMacro, expense.legacyCategory, expense.legacySubType].filter(Boolean).join(' / ')
}

/** The page of the lease, pay run or bill that made an expense, or null when a person entered it. */
export function madeBy(expense: Expense): string | null {
  switch (expense.source) {
    case 'LEASE': return '/leases'
    case 'SALARY':
    case 'ADVANCE': return '/pay'
    case 'SERVICE_BILL': return '/service-companies'
    default: return null
  }
}
