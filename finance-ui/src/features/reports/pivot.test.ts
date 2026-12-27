import { describe, expect, it } from 'vitest'

import { expense } from '@/test/expenses'
import { monthsBetween, pivotExpenses } from './pivot'

const MONTHS = ['2026-11', '2026-12']
const ENTRIES = [
  expense('1', { date: '2026-11-30', amount: 0.1, batchId: 'b1', batchName: '818a' }),
  expense('2', { date: '2026-11-01', amount: 0.2, batchId: 'b1', batchName: '818a' }),
  expense('3', { date: '2026-12-31', amount: 42000, type: 'SALARY' }),
  expense('4', { date: '2026-12-01', amount: -7000, type: 'EMPLOYEE_ADVANCE' }),
  expense('5', { date: '2026-12-02', amount: 59500, batchName: '818a', source: 'IMPORT' }),
]
const SUM = 94500.3

describe('pivotExpenses', () => {
  it.each(['batch', 'type'] as const)('by %s: every total equals the sum of the entries', (by) => {
    const pivot = pivotExpenses(ENTRIES, MONTHS, by)
    const add = (values: number[]) => Math.round(values.reduce((a, b) => a + b, 0) * 100) / 100

    expect(pivot.totals).toEqual([0.3, 94500])
    expect(pivot.grandTotal).toBe(SUM)
    expect(add(pivot.groups.map((group) => group.total))).toBe(SUM)
    expect(add(pivot.groups.flatMap((group) => group.parts.map((part) => part.total)))).toBe(SUM)
    for (const group of pivot.groups) {
      expect(add(group.byMonth)).toBe(group.total)
    }
  })

  it('nests types under batches, and keeps a batch known only by name apart from the farm\'s own', () => {
    const { groups } = pivotExpenses(ENTRIES, MONTHS, 'batch')

    expect(groups.map((group) => group.name)).toEqual(['818a', '818a (from a file)', 'Whole farm'])
    expect(groups[2]!.parts.map((part) => [part.name, part.byMonth]))
      .toEqual([['Employee advance', [0, -7000]], ['Salary', [0, 42000]]])
  })

  it('nests batches under types', () => {
    const feed = pivotExpenses(ENTRIES, MONTHS, 'type').groups.find((group) => group.name === 'Feed')!
    expect(feed.byMonth).toEqual([0.3, 59500])
    expect(feed.parts.map((part) => part.total)).toEqual([0.3, 59500])
  })
})

describe('monthsBetween', () => {
  it('lists every month, both ends included, across a year end, and none backwards', () => {
    expect(monthsBetween('2026-11', '2027-02')).toEqual(['2026-11', '2026-12', '2027-01', '2027-02'])
    expect(monthsBetween('2027-01', '2026-12')).toEqual([])
  })
})
