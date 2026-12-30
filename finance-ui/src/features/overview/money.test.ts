import { describe, expect, it } from 'vitest'

import { expense } from '@/test/expenses'
import { sale } from '@/test/sales'
import { moneyByBatch, moneyByMonth } from './money'

const batches = [
  { id: 'b1', name: '818a', status: 'Completed' },
  { id: 'b2', name: '819a', status: 'Active' },
  { id: 'b3', name: '820a', status: 'Active' },
]

describe('moneyByMonth', () => {
  it('puts each amount in the month of its date, with 0 for a month without any', () => {
    const rows = moneyByMonth(
      [sale('s1', { date: '2026-10-31', amount: 900 }), sale('s2', { date: '2026-12-01', amount: 100 })],
      [expense('e1', { date: '2026-12-31', amount: 250 })],
      ['2026-10', '2026-11', '2026-12'],
    )

    expect(rows).toEqual([
      { month: '2026-10', sold: 900, spent: 0, net: 900 },
      { month: '2026-11', sold: 0, spent: 0, net: 0 },
      { month: '2026-12', sold: 100, spent: 250, net: -150 },
    ])
  })

  it('leaves out what is dated outside the months, or not at all', () => {
    const rows = moneyByMonth(
      [sale('s1', { date: '2026-11-30' }), sale('s2', { date: null }), sale('s3', { date: '2027-01-01' })],
      [expense('e1', { date: '2025-12-15' })],
      ['2026-12'],
    )

    expect(rows).toEqual([{ month: '2026-12', sold: 0, spent: 0, net: 0 }])
  })

  it('adds in whole paise', () => {
    const [row] = moneyByMonth(
      [sale('s1', { amount: 0.1 }), sale('s2', { amount: 0.2 })],
      [expense('e1', { amount: 0.1 }), expense('e2', { amount: 0.2 })],
      ['2026-12'],
    )

    expect(row).toEqual({ month: '2026-12', sold: 0.3, spent: 0.3, net: 0 })
  })
})

describe('moneyByBatch', () => {
  it('has one row for what has no batch the farm knows, so the rows add up to everything', () => {
    const rows = moneyByBatch(
      [sale('s1', { batchId: 'b1', amount: 1000 }), sale('s2', { batchId: null, amount: 40 }),
        sale('s3', { batchId: 'gone', amount: 2 })],
      [expense('e1', { batchId: null, amount: 300 }), expense('e2', { batchId: null, batchName: '818a', amount: 20 }),
        expense('e3', { batchId: 'gone', batchName: 'Old', amount: 1 })],
      batches,
    )

    expect(rows).toEqual([
      { batchId: 'b1', name: '818a', sold: 1000, spent: 0, net: 1000 },
      { batchId: null, name: 'No batch', sold: 42, spent: 321, net: -279 },
    ])
  })

  it('leaves out batches with neither, and puts the largest sold plus spent first', () => {
    const rows = moneyByBatch(
      [sale('s1', { batchId: 'b1', amount: 500 })],
      [expense('e1', { batchId: 'b2', amount: 300 }), expense('e2', { batchId: 'b1', amount: 100 }),
        expense('e3', { batchId: null, amount: 450 })],
      batches,
    )

    expect(rows.map((row) => row.name)).toEqual(['818a', 'No batch', '819a'])
  })

  it('adds in whole paise', () => {
    const [row] = moneyByBatch(
      [sale('s1', { amount: 0.1 }), sale('s2', { amount: 0.2 })], [expense('e1', { batchId: 'b1', amount: 0.3 })],
      batches,
    )

    expect(row).toEqual({ batchId: 'b1', name: '818a', sold: 0.3, spent: 0.3, net: 0 })
  })
})
