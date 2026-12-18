import { describe, it, expect } from 'vitest'
import { buildMonthlyFeed } from './monthlyFeed'
import { FishStockEventType, type FishStockEvent } from '@/api/manual/types'

const harvest = (date: string, fishTypeId: string): FishStockEvent =>
  ({ date, fishTypeId, type: FishStockEventType.HARVEST, quantityDelta: -10, batchId: 'b', pondId: 'p' })

describe('buildMonthlyFeed', () => {
  it('pivots months by feed type, oldest first, keeping years apart', () => {
    const pivot = buildMonthlyFeed([
      { date: '2027-01-02', feedType: 'Grower', amount: 5 },
      { date: '2026-01-03', feedType: 'Starter', amount: 0.1 },
      { date: '2026-01-20', feedType: 'Starter', amount: 0.2 },
      { date: '2026-01-21', feedType: 'Grower', amount: 4 },
    ], [], {})
    expect(pivot.feedTypes).toEqual(['Grower', 'Starter'])
    expect(pivot.rows.map(r => r.month)).toEqual(['January 2026', 'January 2027'])
    expect(pivot.rows[0]).toMatchObject({ byType: { Grower: 4, Starter: 0.3 }, total: 4.3, feedings: 3 })
    expect(pivot.totals).toMatchObject({ byType: { Grower: 9, Starter: 0.3 }, total: 9.3, feedings: 4 })
  })

  it('notes each harvested fish type once on its month, even with no feeding that month', () => {
    const pivot = buildMonthlyFeed(
      [{ date: '2026-11-01', feedType: 'Grower', amount: 1 }],
      [
        harvest('2026-11-05', 't'), harvest('2026-11-25', 't'), harvest('2026-12-02', 'c'),
        { ...harvest('2026-11-06', 'c'), type: FishStockEventType.MORTALITY },
      ],
      { t: 'Tilapia', c: 'Catfish' },
    )
    expect(pivot.rows.map(r => [r.month, r.harvested, r.feedings])).toEqual([
      ['November 2026', ['Tilapia'], 1],
      ['December 2026', ['Catfish'], 0],
    ])
  })

  it('names a missing feed type and is empty without records', () => {
    expect(buildMonthlyFeed([{ date: '2026-01-01', amount: 2 }], [], {}).feedTypes).toEqual(['Unspecified'])
    expect(buildMonthlyFeed([], [], {}).rows).toEqual([])
  })
})
