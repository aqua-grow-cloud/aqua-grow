import { describe, expect, it } from 'vitest'

import { lastDayOf, parseRupees, rupees } from './format'

describe('rupees', () => {
  it('groups the Indian way and shows paise only when there are any', () => {
    expect(rupees(592350)).toBe('₹5,92,350')
    expect(rupees(59500.5)).toBe('₹59,500.50')
    expect(rupees(0)).toBe('₹0')
    expect(rupees(-7000)).toBe('-₹7,000')
  })
})

describe('parseRupees', () => {
  it.each([
    ['5,92,350', 592350], ['592,350', 592350], ['₹592350.50', 592350.5], [' ₹ 5,92,350 ', 592350], ['₹\u00a0100', 100],
    ['0', 0], ['-7000', -7000],
  ])('reads %s', (text, amount) => {
    expect(parseRupees(text)).toBe(amount)
  })

  it.each(['1.005', '5,92,350.555', '5,92', '1,2345', 'abc', '', '1e3', '--1', '1.', '10 lakh'])(
    'refuses %s rather than guess', (text) => {
      expect(parseRupees(text)).toBeNull()
    })

  it('reads back what rupees writes', () => {
    for (const amount of [0, 1, 999, 1000, 99999, 100000, 1184700, 123456789.01, -592350.5]) {
      expect(parseRupees(rupees(amount))).toBe(amount)
    }
  })
})

describe('lastDayOf', () => {
  it('knows short months and leap years', () => {
    expect(lastDayOf('2026-02')).toBe('2026-02-28')
    expect(lastDayOf('2028-02')).toBe('2028-02-29')
    expect(lastDayOf('2026-12')).toBe('2026-12-31')
  })
})
