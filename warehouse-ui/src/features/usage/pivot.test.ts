import { describe, expect, it } from 'vitest'

import type { UsageRow } from '@/api/types'
import { monthsBetween, pivotUsage } from './pivot'

function row(partial: Partial<UsageRow> & Pick<UsageRow, 'companyId' | 'batchId' | 'month' | 'netKg'>): UsageRow {
  return {
    companyName: `Company ${partial.companyId}`,
    batchName: `Batch ${partial.batchId}`,
    feedType: 'Grower 3mm',
    ...partial,
  }
}

const MONTHS = ['2026-10', '2026-11', '2026-12']

describe('pivotUsage', () => {
  it('fills months without usage with 0 and totals correctly', () => {
    const result = pivotUsage([
      row({ companyId: 'a', batchId: 'a1', month: '2026-10', netKg: 120 }),
      row({ companyId: 'a', batchId: 'a1', month: '2026-12', netKg: 40.5 }),
      row({ companyId: 'b', batchId: 'b1', month: '2026-11', netKg: 80 }),
    ], MONTHS)

    expect(result.companies.map((c) => c.companyId)).toEqual(['a', 'b'])
    expect(result.companies[0]!.byMonth).toEqual([120, 0, 40.5])
    expect(result.companies[0]!.total).toBe(160.5)
    expect(result.companies[1]!.byMonth).toEqual([0, 80, 0])
    expect(result.totals).toEqual([120, 80, 40.5])
    expect(result.grandTotal).toBe(240.5)
  })

  it('nests batches under their company, each with its own months', () => {
    const result = pivotUsage([
      row({ companyId: 'a', batchId: 'a1', month: '2026-10', netKg: 10 }),
      row({ companyId: 'a', batchId: 'a2', month: '2026-11', netKg: 20 }),
      row({ companyId: 'b', batchId: 'b1', month: '2026-11', netKg: 5 }),
    ], MONTHS)

    const a = result.companies.find((c) => c.companyId === 'a')!
    expect(a.batches.map((b) => b.batchId)).toEqual(['a1', 'a2'])
    expect(a.batches[0]).toMatchObject({ name: 'Batch a1', byMonth: [10, 0, 0], total: 10 })
    expect(a.batches[1]).toMatchObject({ name: 'Batch a2', byMonth: [0, 20, 0], total: 20 })
    expect(a.byMonth).toEqual([10, 20, 0])
    expect(result.companies.find((c) => c.companyId === 'b')!.batches.map((b) => b.batchId)).toEqual(['b1'])
  })

  it('adds up the feed types of one batch and month', () => {
    const result = pivotUsage([
      row({ companyId: 'a', batchId: 'a1', month: '2026-10', netKg: 0.1, feedType: 'Starter' }),
      row({ companyId: 'a', batchId: 'a1', month: '2026-10', netKg: 0.2, feedType: 'Grower' }),
    ], MONTHS)

    // Not 0.30000000000000004: kg are kept to the gram
    expect(result.companies[0]!.batches[0]!.byMonth[0]).toBe(0.3)
    expect(result.grandTotal).toBe(0.3)
  })

  it('leaves out months that are not shown, and keeps net returns negative', () => {
    const result = pivotUsage([
      row({ companyId: 'a', batchId: 'a1', month: '2026-09', netKg: 999 }),
      row({ companyId: 'a', batchId: 'a1', month: '2026-11', netKg: -15 }),
    ], MONTHS)

    expect(result.companies[0]!.byMonth).toEqual([0, -15, 0])
    expect(result.grandTotal).toBe(-15)
  })

  it('sorts companies by name and falls back to ids when names are missing', () => {
    const result = pivotUsage([
      row({ companyId: 'z', companyName: 'Alpha Farms', batchId: 'z1', batchName: null, month: '2026-10', netKg: 1 }),
      row({ companyId: 'y', companyName: null, batchId: 'y1', month: '2026-10', netKg: 1 }),
    ], MONTHS)

    expect(result.companies.map((c) => c.name)).toEqual(['Alpha Farms', 'y'])
    expect(result.companies[0]!.batches[0]!.name).toBe('z1')
  })

  it('gives empty totals for no rows', () => {
    expect(pivotUsage([], MONTHS)).toEqual({ companies: [], totals: [0, 0, 0], grandTotal: 0 })
  })
})

describe('monthsBetween', () => {
  it('lists every month, both ends included, across a year end', () => {
    expect(monthsBetween('2026-11', '2027-02')).toEqual(['2026-11', '2026-12', '2027-01', '2027-02'])
  })

  it('is empty when the first month is after the last', () => {
    expect(monthsBetween('2027-01', '2026-12')).toEqual([])
  })
})
