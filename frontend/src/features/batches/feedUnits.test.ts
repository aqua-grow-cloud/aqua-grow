import { describe, it, expect } from 'vitest'
import { bagsText, fromKg, toKg } from './feedUnits'

describe('feedUnits', () => {
  it('turns bags into kg and back without losing any', () => {
    expect(toKg(7, 'bags')).toBe(280)
    expect(toKg(12.5, 'kg')).toBe(12.5)
    for (const kg of [210, 33.333, 0.001, 199.999]) {
      expect(toKg(fromKg(kg, 'bags'), 'bags')).toBe(kg)
    }
  })

  it.each([[40, '1 bag'], [200, '5 bags'], [220, '5.5 bags'], [210, '5.3 bags']])('shows %d kg as %s', (kg, text) => {
    expect(bagsText(kg)).toBe(text)
  })
})
