import { describe, expect, it } from 'vitest'

import { lease } from '@/test/leases'
import { emptyLease, renewalOf, suggestedTotal } from './leaseForm'

const form = (acres: string, rate: string, start = '2027-01-01', end = '2027-12-31') =>
  ({ ...emptyLease(), acres, rate, start, end })

describe('suggestedTotal', () => {
  it.each([
    ['10.77', '1,10,000', '2027-01-01', '2027-12-31', 1184700],
    // A yearly rate, for two years
    ['10.77', '1,10,000', '2027-01-01', '2028-12-31', 2369400],
    ['10', '1000', '2027-04-01', '2028-03-31', 10000],
    // Not whole years: one year's rent, for the person to change
    ['10', '1000', '2027-01-01', '2027-06-30', 10000],
    ['10', '1000', '', '', 10000],
    // A year typed with a fifth digit
    ['10', '1000', '2027-01-01', '20271-12-31', 10000],
    ['0.333', '100.01', '2027-01-01', '2027-12-31', 33.3],
  ])('is %s acres at %s from %s to %s: %d', (acres, rate, start, end, total) => {
    expect(suggestedTotal(form(acres, rate, start, end))).toBe(total)
  })

  it.each([['', '1000'], ['10', ''], ['x', '1000'], ['0', '1000'], ['1.2345', '1000']])(
    'is nothing for %s acres at %s', (acres, rate) => {
      expect(suggestedTotal(form(acres, rate))).toBeNull()
    })
})

describe('renewalOf', () => {
  it.each([
    ['2027-01-01', '2027-12-31', '2028-01-01', '2028-12-31'],
    // It must not overlap the lease it follows
    ['2025-01-01', '2026-12-31', '2027-01-01', '2028-12-31'],
    ['2027-03-01', '2028-02-29', '2028-03-01', '2029-02-28'],
  ])('moves %s to %s on by whole years', (start, end, newStart, newEnd) => {
    expect(renewalOf(lease('l1', { start, end }))).toMatchObject({
      owner: 'K. Rao', acres: '10.77', rate: '1,10,000', start: newStart, end: newEnd,
      ponds: [{ id: 'p1', name: 'Pond 1' }, { id: 'p2', name: 'Pond 2' }],
    })
  })
})
