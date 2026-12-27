import type { VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { Lease } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { detailOf } from '@/test/expenses'
import { fakeFinance, type Handler, refusal } from '@/test/fakeFinance'
import { instalment, lease } from '@/test/leases'
import { choose, click, dialogInput, find, last, mountPage, routerAt, typeInto } from '@/test/mountPage'
import LeaseDetailPage from './LeaseDetailPage.vue'

// 1 February 2027: January is partly paid, July is to come
const JANUARY = instalment('i1', '2027-01-01', { settled: 200000, status: 'PART_PAID' })
const RUNNING = lease('l1', {
  status: 'RUNNING', settled: 200000, due: 984700, instalments: [JANUARY, instalment('i2', '2027-07-01')],
})

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(item: Lease = RUNNING, routes: Record<string, Handler> = {}) {
  finance = fakeFinance({
    'GET /api/leases/l1': () => ({ body: item }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: '818a' }] }),
    ...routes,
  })
  wrapper = await mountPage(LeaseDetailPage, [await routerAt('/leases/l1')])
}

const row = (id: string) => find(`[data-test="row-${id}"]`)!.textContent!
const card = (label: string) => find(`[data-test="card-${label}"]`)!.textContent!
const body = (url: string) => JSON.parse(last(finance.to('POST', url)).body!) as unknown

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2027-02-01T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('LeaseDetailPage', () => {
  it('tells what is due now from what is still to come', async () => {
    await open()

    expect(document.body.textContent).toContain('K. Rao, Pond 1, Pond 2')
    expect(card('Total')).toContain('₹11,84,700')
    expect(card('Paid')).toContain('₹2,00,000')
    expect(card('Due')).toContain('₹3,92,350')
    expect(card('Upcoming')).toContain('₹5,92,350')
    expect(row('i1')).toContain('₹3,92,350 due')
    expect(row('i2')).toContain('Upcoming')
  })

  it('records a payment for an instalment and shows the new figures', async () => {
    await open(RUNNING, { 'POST /api/expenses/e-i1/payments': () => ({ body: detailOf(JANUARY.expense) }) })
    await click('[data-test="pay-i1"]')
    expect(dialogInput('Amount').value).toBe('3,92,350')
    await choose(wrapper, 'Method', 'BANK')
    await click('[data-test="save"]')

    expect(body('/api/expenses/e-i1/payments')).toEqual({ date: '2027-02-01', method: 'BANK', amount: 392350 })
    expect(finance.to('GET', '/api/leases/l1')).toHaveLength(2)
  })

  it('ends early with a date and a reason', async () => {
    await open(RUNNING, { 'POST /api/leases/l1/end': () => ({ body: RUNNING }) })
    await click('[data-test="end-early"]')
    expect((find('[data-test="save"]') as HTMLButtonElement).disabled).toBe(true)
    await typeInto('Last day', '2027-03-31')
    await typeInto('Reason', ' Sold ')
    await click('[data-test="save"]')

    expect(body('/api/leases/l1/end')).toEqual({ end: '2027-03-31', reason: 'Sold' })
    expect(find('[data-test="save"]')).toBeNull()
  })

  it.each(['2026-12-31', '2027-12-31', '2028-01-01', ''])('does not end on %s', async (end) => {
    await open()
    await click('[data-test="end-early"]')
    await typeInto('Reason', 'Sold')
    await typeInto('Last day', end)
    expect((find('[data-test="save"]') as HTMLButtonElement).disabled).toBe(true)
  })

  it('shows why the service refuses to end it', async () => {
    await open(RUNNING, { 'POST /api/leases/l1/end': () => refusal('The instalment due on 2027-07-01 is partly paid.') })
    await click('[data-test="end-early"]')
    await typeInto('Last day', '2027-03-31')
    await typeInto('Reason', 'Sold')
    await click('[data-test="save"]')

    expect(dialogInput('Reason').value).toBe('Sold')
    expect(useNotifyStore().message).toContain('partly paid')
  })

  it.each([['6,00,000', 600000], ['0', 0]])('corrects an instalment to %s', async (text, amount) => {
    await open(lease('l1'), { 'POST /api/lease-instalments/i2/correct': () => ({ body: RUNNING }) })
    await click('[data-test="correct-i2"]')
    expect(dialogInput('Amount').value).toBe('5,92,350')
    await typeInto('Amount', text)
    await typeInto('Reason', 'Agreed')
    await click('[data-test="save"]')

    expect(body('/api/lease-instalments/i2/correct')).toEqual({
      expenseId: 'e-i2',
      instalment: { dueDate: '2027-07-01', amount, batchId: null, batchName: null }, reason: 'Agreed',
    })
  })

  it('does not correct an instalment below what is paid', async () => {
    await open()
    await click('[data-test="correct-i1"]')
    await typeInto('Reason', 'x')
    await typeInto('Amount', '1,99,999')

    expect(document.body.textContent).toContain('₹2,00,000 is already paid')
    expect((find('[data-test="save"]') as HTMLButtonElement).disabled).toBe(true)
  })

  it('shows an ended lease with its reason, without actions on what was cancelled', async () => {
    await open(lease('l1', {
      status: 'ENDED', end: '2027-01-31', endReason: 'Sold', endedBy: 'sita', total: 592350,
      instalments: [JANUARY, instalment('i2', '2027-07-01', { status: 'CANCELLED', due: 0 })],
    }))

    expect(document.body.textContent).toContain('Ended early by sita: Sold')
    expect(find('[data-test="end-early"]')).toBeNull()
    expect(find('[data-test="pay-i2"]')).toBeNull()
    expect(find('[data-test="correct-i2"]')).toBeNull()
    expect(find('[data-test="pay-i1"]')).not.toBeNull()
    expect(card('Upcoming')).toContain('₹0')
  })

  it('marks an instalment due outside the lease, such as in a mistyped year', async () => {
    await open(lease('l1', { instalments: [instalment('i1', '2027-01-01'), instalment('i2', '2072-07-01')] }))

    expect(row('i1')).not.toContain('Outside')
    expect(row('i2')).toContain("Outside the lease's dates")
  })

  it('takes a payment back from the details', async () => {
    const payment = {
      id: 'pay1', date: '2027-01-05', method: 'UPI' as const, amount: 200000, reversed: false, reversalOf: null,
      reason: null, createdAt: '2027-01-05T06:00:00Z', createdBy: 'ravi',
    }
    await open(RUNNING, {
      'GET /api/expenses/e-i1': () => ({ body: detailOf(JANUARY.expense, { payments: [payment] }) }),
      'POST /api/payments/pay1/reverse': () => ({ body: detailOf(JANUARY.expense) }),
    })
    await click('[data-test="details-i1"]')
    await click('[data-test="reverse-pay1"]')
    await typeInto('Reason', 'Bounced')
    await click('[data-test="save"]')

    expect(body('/api/payments/pay1/reverse')).toEqual({ reason: 'Bounced' })
  })

  it('shows cards instead of a wide table on a phone', async () => {
    const width = window.innerWidth
    window.innerWidth = 375
    try {
      await open()
      expect(find('table')).toBeNull()
      expect(row('i1')).toContain('₹5,92,350')
      expect(find('[data-test="pay-i1"]')).not.toBeNull()
    } finally {
      window.innerWidth = width
    }
  })

  it('says why it could not load', async () => {
    await open(RUNNING, { 'GET /api/leases/l1': () => refusal('Not found', 404) })
    expect(document.body.textContent).toContain('Not found')
  })
})
