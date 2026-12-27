import { parseRupees } from '@/api/format'
import type { InstalmentRequest, Lease, LeaseRequest, Pond } from '@/api/types'
import { amountError, amountText, type BatchChoice } from '../expenses/expenseForm'

export interface InstalmentForm {
  dueDate: string
  amount: string
  /** Null for the whole farm */
  batch: BatchChoice | null
}

/** A lease being typed. */
export interface LeaseForm {
  owner: string
  ponds: Pond[]
  acres: string
  /** Empty if one sum was agreed */
  rate: string
  /** Null while it is the suggested one */
  total: string | null
  start: string
  end: string
  instalments: InstalmentForm[]
  replacesExpenseId: string | null
}

export const emptyInstalment = (batch: BatchChoice | null = null): InstalmentForm => ({ dueDate: '', amount: '', batch })

export function emptyLease(): LeaseForm {
  return {
    owner: '', ponds: [], acres: '', rate: '', total: null, start: '', end: '', instalments: [emptyInstalment()],
    replacesExpenseId: null,
  }
}

const rateText = (rate: number | null) => (rate === null ? '' : amountText(rate))

export const toBatch = ({ batchId, batchName }: { batchId: string | null; batchName: string | null }): BatchChoice | null =>
  (batchName === null ? null : { id: batchId, name: batchName })

export function toInstalmentForm(instalment: InstalmentRequest): InstalmentForm {
  return { dueDate: instalment.dueDate, amount: amountText(instalment.amount), batch: toBatch(instalment) }
}

export function toInstalmentRequest(form: InstalmentForm): InstalmentRequest {
  return {
    dueDate: form.dueDate,
    amount: parseRupees(form.amount)!,
    batchId: form.batch?.id ?? null,
    batchName: form.batch?.name ?? null,
  }
}

/** The form that made a request. */
export function toForm(request: LeaseRequest): LeaseForm {
  return {
    ...request,
    acres: String(request.acres),
    rate: rateText(request.ratePerAcre),
    total: amountText(request.total),
    instalments: request.instalments.map(toInstalmentForm),
  }
}

export function toRequest(form: LeaseForm): LeaseRequest {
  return {
    owner: form.owner.trim(),
    ponds: form.ponds,
    acres: parseAcres(form.acres)!,
    ratePerAcre: parseRupees(form.rate),
    total: totalOf(form)!,
    start: form.start,
    end: form.end,
    instalments: form.instalments.map(toInstalmentRequest),
    replacesExpenseId: form.replacesExpenseId,
  }
}

// --- Dates, as 'YYYY-MM-DD' ---

const isDay = (text: string) => /^\d{4}-\d{2}-\d{2}$/.test(text)

const isoDay = (date: Date) => date.toISOString().slice(0, 10)

/** The same day in a later year; 29 February becomes the 28th. */
function plusYears(day: string, years: number): string {
  const moved = new Date(`${day}T00:00:00Z`)
  const month = moved.getUTCMonth()
  moved.setUTCFullYear(moved.getUTCFullYear() + years)
  if (moved.getUTCMonth() !== month) {
    moved.setUTCDate(0)
  }
  return isoDay(moved)
}

function dayAfter(day: string): string {
  const next = new Date(`${day}T00:00:00Z`)
  next.setUTCDate(next.getUTCDate() + 1)
  return isoDay(next)
}

/** How many years a lease runs, or null if it is not a whole number of them. */
function wholeYears(start: string, end: string): number | null {
  // A date field also gives years of five digits
  if (!isDay(start) || !isDay(end)) {
    return null
  }
  const next = dayAfter(end)
  const years = Number(next.slice(0, 4)) - Number(start.slice(0, 4))
  return years > 0 && plusYears(start, years) === next ? years : null
}

/** The same lease again, starting after this one ends: a year later, or more for a longer one. */
export function renewalOf(lease: Lease): LeaseForm {
  let years = 1
  while (plusYears(lease.start, years) <= lease.end) {
    years += 1
  }
  return {
    ...emptyLease(),
    owner: lease.owner,
    ponds: lease.ponds,
    acres: String(lease.acres),
    rate: rateText(lease.ratePerAcre),
    start: plusYears(lease.start, years),
    end: plusYears(lease.end, years),
  }
}

// --- Checks ---

const ACRES = /^\d+(\.\d{1,3})?$/

function parseAcres(text: string): number | null {
  const trimmed = text.trim()
  return ACRES.test(trimmed) && Number(trimmed) > 0 ? Number(trimmed) : null
}

/** What is wrong with the typed acres, or null. Nothing is said about an empty field. */
export function acresError(text: string): string | null {
  return text.trim() && parseAcres(text) === null ? 'Write it as 10.77, with at most three decimals' : null
}

/** What the rate comes to for the lease: for each year, or for one if it is not whole years. */
export function suggestion(form: LeaseForm): { total: number; years: number } | null {
  const acres = parseAcres(form.acres)
  const rate = parseRupees(form.rate)
  if (acres === null || rate === null || rate <= 0) {
    return null
  }
  const years = wholeYears(form.start, form.end) ?? 1
  return { total: Math.round(acres * rate * years * 100) / 100, years }
}

export const suggestedTotal = (form: LeaseForm): number | null => suggestion(form)?.total ?? null

/** The total as typed, or as suggested while nobody typed one. */
export function totalOf(form: LeaseForm): number | null {
  return form.total === null ? suggestedTotal(form) : parseRupees(form.total)
}

/** What the instalments add up to; one not understood counts as nothing. */
export function sumOf(instalments: InstalmentForm[]): number {
  return instalments.reduce((sum, { amount }) => sum + Math.round((parseRupees(amount) ?? 0) * 100), 0) / 100
}

export const addsUp = (form: LeaseForm) => totalOf(form) === sumOf(form.instalments)

const isAmount = (text: string) => text.trim() !== '' && amountError(text) === null

/** What still has to be entered or put right, in words. The sum of the instalments is told apart from these. */
export function missing(form: LeaseForm): string[] {
  const total = totalOf(form)
  return [
    form.owner.trim() === '' && 'owner',
    form.ponds.length === 0 && 'ponds',
    parseAcres(form.acres) === null && 'acres',
    amountError(form.rate) !== null && 'rate',
    !isDay(form.start) && 'start',
    (!isDay(form.end) || form.end < form.start) && 'end',
    (total === null || total <= 0) && 'total',
    ...form.instalments.flatMap(({ dueDate, amount }, index) => [
      !isDay(dueDate) && `due date of instalment ${index + 1}`,
      !isAmount(amount) && `amount of instalment ${index + 1}`,
    ]),
  ].filter((part): part is string => part !== false)
}

export const isComplete = (form: LeaseForm) => missing(form).length === 0 && addsUp(form)

// --- Words and addresses ---

export const pondNames = (lease: Lease) => lease.ponds.map(({ name }) => name).join(', ')

export const renewalForm = (leaseId: string) => `/leases/new?renew=${encodeURIComponent(leaseId)}`

const RENEWAL = 'renew:'

/** Tells the form of one renewal, or of a new lease, from the others. */
export const scopeOf = (renewedId: string | null) => (renewedId === null ? 'new' : `${RENEWAL}${renewedId}`)

/** The address of the form with this scope. */
export const formOf = (scope: string) =>
  (scope.startsWith(RENEWAL) ? renewalForm(scope.slice(RENEWAL.length)) : '/leases/new')
