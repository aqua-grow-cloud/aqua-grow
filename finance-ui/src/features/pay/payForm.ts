import type { LocationQueryValue } from 'vue-router'

import { formatMonth, parseRupees, rupees, sumRupees, today } from '@/api/format'
import type { Arrangement, Employee, PayMonthLine, PayRunRequest } from '@/api/types'
import { amountError, amountText, notNegativeError } from '../expenses/expenseForm'

/** One worker's pay being typed. An empty bonus or advance is none. */
export interface PayRow {
  chosen: boolean
  base: string
  bonus: string
  recover: string
}

export const payRun = (month: string) => `/pay/run?month=${encodeURIComponent(month)}`

/** From this day on people pay the month that is running, before it the last one. The service's to-do list agrees. */
const MONTH_CLOSES_ON = 25

/** The month that is most likely being paid. */
export function monthToPay(now: Date = new Date()): string {
  const back = now.getDate() < MONTH_CLOSES_ON ? 1 : 0
  return today(new Date(now.getFullYear(), now.getMonth() - back, 1)).slice(0, 7)
}

/** The month a link names, or the one that is most likely meant. */
export function monthFromAddress(value: LocationQueryValue | LocationQueryValue[] | undefined): string {
  return typeof value === 'string' && /^\d{4}-(0[1-9]|1[0-2])$/.test(value) ? value : monthToPay()
}

export const newRow = (line: PayMonthLine): PayRow =>
  ({ chosen: true, base: amountText(line.monthlySalary), bonus: '', recover: '' })

export const sentRow = ({ base, bonus, recover }: PayRunRequest['lines'][number]): PayRow =>
  ({ chosen: true, base: amountText(base), bonus: amountText(bonus), recover: amountText(recover) })

export function toLine(employeeId: string, row: PayRow): PayRunRequest['lines'][number] {
  return {
    employeeId, base: parseRupees(row.base) ?? 0, bonus: parseRupees(row.bonus) ?? 0,
    recover: parseRupees(row.recover) ?? 0,
  }
}

export interface PayRowErrors {
  base: string | null
  bonus: string | null
  recover: string | null
}

/** @param owed what the worker owes the farm */
export function errorsOf(row: PayRow, owed: number): PayRowErrors {
  const { base, bonus, recover } = toLine('', row)
  const cost = sumRupees(base, bonus)
  const errors = { base: notNegativeError(row.base), bonus: notNegativeError(row.bonus), recover: notNegativeError(row.recover) }
  if (!errors.base && !errors.bonus && row.base.trim() && cost === 0) {
    errors.base = amountError('0')
  }
  if (!errors.recover && recover > owed) {
    errors.recover = `The worker owes only ${rupees(owed)}`
  }
  if (!errors.recover && recover > cost) {
    errors.recover = 'This is more than the pay'
  }
  return errors
}

export const isRight = (row: PayRow, owed: number) =>
  row.base.trim() !== '' && Object.values(errorsOf(row, owed)).every((error) => error === null)

const paidBy = ({ companyName }: Arrangement) => companyName ?? 'Paid directly'

/** Who pays the worker this month, and what changes later: 'Paid directly, Sample Services from January 2027'. */
export function arrangementText(employee: Employee): string {
  const month = today().slice(0, 7)
  const begun = employee.arrangements.filter(({ fromMonth }) => fromMonth <= month)
  const later = employee.arrangements.filter(({ fromMonth }) => fromMonth > month)
  const current = begun[begun.length - 1]
  return [
    current ? paidBy(current) : 'Paid directly',
    ...later.map((next) => `${paidBy(next)} from ${formatMonth(next.fromMonth)}`),
  ].join(', ')
}
