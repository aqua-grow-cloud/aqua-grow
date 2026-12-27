/** Rupees in lakhs and crores, with paise only when there are any: '₹5,92,350'. */
export function rupees(value: number): string {
  const digits = Math.abs(value).toLocaleString('en-IN', {
    minimumFractionDigits: Number.isInteger(value) ? 0 : 2, maximumFractionDigits: 2,
  })
  return `${value < 0 ? '-' : ''}₹${digits}`
}

/** Adds rupees without the crumbs that adding decimals leaves. */
export function sumRupees(...amounts: number[]): number {
  return amounts.reduce((sum, amount) => sum + Math.round(amount * 100), 0) / 100
}

/** Plain digits, or grouped as 5,92,350 or 592,350; at most two decimals. The service reads files the same way. */
const AMOUNT = /^-?(\d+|\d{1,3}(,\d{2,3})*,\d{3})(\.\d{1,2})?$/

/** The amount someone typed, or null when it is not certain what they meant. Nothing is rounded. */
export function parseRupees(text: string): number | null {
  const digits = text.replace(/[₹\s]/g, '')
  return AMOUNT.test(digits) ? Number(digits.replace(/,/g, '')) : null
}

export function formatDateTime(value: string | null): string {
  if (!value) {
    return '-'
  }
  return new Date(value).toLocaleString('en-GB', {
    day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit',
  })
}

/** A 'YYYY-MM-DD' date as '28 Feb 2027'. */
export function formatDay(date: string): string {
  const [year, month, day] = date.split('-').map(Number) as [number, number, number]
  return new Date(year, month - 1, day).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
}

/** A 'YYYY-MM' month as 'December 2026'. */
export function formatMonth(month: string): string {
  const [year, number] = month.split('-').map(Number) as [number, number]
  return new Date(year, number - 1, 1).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' })
}

/** Today in the browser's calendar, as 'YYYY-MM-DD'. */
export function today(now: Date = new Date()): string {
  return [now.getFullYear(), now.getMonth() + 1, now.getDate()].map((part) => String(part).padStart(2, '0')).join('-')
}

/** The last day of a 'YYYY-MM' month. */
export function lastDayOf(month: string): string {
  const [year, number] = month.split('-').map(Number) as [number, number]
  return `${month}-${String(new Date(year, number, 0).getDate()).padStart(2, '0')}`
}
