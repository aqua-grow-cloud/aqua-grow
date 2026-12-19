/** kg to the gram, without trailing zeros. */
export function formatKg(value: number | null | undefined): string {
  if (value === null || value === undefined) {
    return '-'
  }
  return value.toLocaleString(undefined, { maximumFractionDigits: 3 })
}

export function formatMoney(value: number | null | undefined): string {
  if (value === null || value === undefined) {
    return '-'
  }
  return value.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '-'
  }
  const date = new Date(value)
  return `${date.toLocaleDateString()} ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
}

/** A number typed into a field, or null when it is empty or not a number. */
export function parseNumber(value: string | number | null | undefined): number | null {
  if (value === null || value === undefined || value === '') {
    return null
  }
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}

/** An enum value as words: 'PENDING' as 'Pending'. */
export function sentenceCase(value: string): string {
  const words = value.toLowerCase().replace(/_/g, ' ')
  return words.charAt(0).toUpperCase() + words.slice(1)
}
