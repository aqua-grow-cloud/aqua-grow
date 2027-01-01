import { farmToday } from '@/farmDay'

/** A 'YYYY-MM-DD' date, in the browser's time zone. */
function dayOf(date: string): Date {
  const [year, month, day] = date.split('-').map(Number) as [number, number, number]
  return new Date(year, month - 1, day)
}

/** A 'YYYY-MM-DD' date or a full timestamp as '2 Jan 2027'. */
export function formatDay(value: string): string {
  const date = value.length === 10 ? dayOf(value) : new Date(value)
  return date.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
}

/** Whole days from today on the farm to a 'YYYY-MM-DD' date. */
export function daysUntil(date: string): number {
  // Rounded, as a day is an hour longer or shorter when the clocks change
  return Math.round((dayOf(date).getTime() - dayOf(farmToday()).getTime()) / 86_400_000)
}
