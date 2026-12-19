import type { UsageRow } from '@/api/types'

export interface BatchRow {
  batchId: string
  name: string
  byMonth: number[]
  total: number
}

export interface CompanyRow {
  companyId: string
  name: string
  byMonth: number[]
  total: number
  batches: BatchRow[]
}

export interface UsagePivot {
  companies: CompanyRow[]
  totals: number[]
  grandTotal: number
}

/** Weights are numeric(14,3) kg: sums are rounded to the gram so float noise never shows. */
function kg(value: number): number {
  return Math.round(value * 1000) / 1000
}

function sum(values: number[]): number {
  return kg(values.reduce((total, value) => total + value, 0))
}

function byName<T extends { name: string }>(a: T, b: T): number {
  return a.name.localeCompare(b.name)
}

/**
 * Companies down, months across: each company's net kg per month, its batches nested under it, and the totals.
 * Months without usage are 0; rows for months not in {@code months} are left out; feed types are added up.
 */
export function pivotUsage(rows: UsageRow[], months: string[]): UsagePivot {
  const column = new Map(months.map((month, index) => [month, index]))
  const companies = new Map<string, { name: string; batches: Map<string, BatchRow> }>()

  for (const usage of rows) {
    const index = column.get(usage.month)
    if (index === undefined) {
      continue
    }
    let company = companies.get(usage.companyId)
    if (!company) {
      company = { name: usage.companyName || usage.companyId, batches: new Map() }
      companies.set(usage.companyId, company)
    }
    let batch = company.batches.get(usage.batchId)
    if (!batch) {
      batch = { batchId: usage.batchId, name: usage.batchName || usage.batchId, byMonth: months.map(() => 0), total: 0 }
      company.batches.set(usage.batchId, batch)
    }
    batch.byMonth[index] = kg(batch.byMonth[index]! + usage.netKg)
  }

  const companyRows: CompanyRow[] = [...companies.entries()].map(([companyId, company]) => {
    const batches = [...company.batches.values()]
      .map((batch) => ({ ...batch, total: sum(batch.byMonth) }))
      .sort(byName)
    const byMonth = months.map((_, index) => sum(batches.map((batch) => batch.byMonth[index]!)))
    return { companyId, name: company.name, byMonth, total: sum(byMonth), batches }
  }).sort(byName)

  const totals = months.map((_, index) => sum(companyRows.map((company) => company.byMonth[index]!)))
  return { companies: companyRows, totals, grandTotal: sum(totals) }
}

/** 'YYYY-MM' months from {@code first} to {@code last}, both included. */
export function monthsBetween(first: string, last: string): string[] {
  const [firstYear, firstMonth] = first.split('-').map(Number) as [number, number]
  const [lastYear, lastMonth] = last.split('-').map(Number) as [number, number]
  const months: string[] = []
  for (let index = firstYear * 12 + firstMonth - 1; index <= lastYear * 12 + lastMonth - 1; index++) {
    const year = Math.floor(index / 12)
    const month = (index % 12) + 1
    months.push(`${year}-${String(month).padStart(2, '0')}`)
  }
  return months
}

/** This month in the browser's calendar, as 'YYYY-MM'. */
export function currentMonth(today: Date = new Date()): string {
  return `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}`
}

/** The month {@code count} months before {@code month}. */
export function monthsBefore(month: string, count: number): string {
  const [year, monthNumber] = month.split('-').map(Number) as [number, number]
  const index = year * 12 + monthNumber - 1 - count
  return `${Math.floor(index / 12)}-${String((index % 12) + 1).padStart(2, '0')}`
}
