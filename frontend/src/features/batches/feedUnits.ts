export type FeedUnit = 'kg' | 'bags'

export const KG_PER_BAG = 40

/** The kg, to the gram, as the warehouse stores them. */
export function toKg(amount: number, unit: FeedUnit): number {
  return Number((unit === 'bags' ? amount * KG_PER_BAG : amount).toFixed(3))
}

/** Not rounded, so that toKg gives back the very same kg. */
export function fromKg(kg: number, unit: FeedUnit): number {
  return unit === 'bags' ? kg / KG_PER_BAG : kg
}

/** To read: '1 bag', '5.5 bags'. */
export function bagsText(kg: number): string {
  const bags = Math.round((kg / KG_PER_BAG) * 10) / 10
  return `${bags} ${bags === 1 ? 'bag' : 'bags'}`
}
