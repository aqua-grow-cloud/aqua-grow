import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'

import { pageOf } from '@/test/expenses'
import { fakeFinance, type Handler, NO_ANSWER } from '@/test/fakeFinance'
import { find, mountPage, routerAt } from '@/test/mountPage'
import OverviewPage from './OverviewPage.vue'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(count: Handler, todos: Handler = () => ({ body: [] })) {
  finance = fakeFinance({
    'GET /api/expenses/summary': () => ({ body: { spent: 59500, settled: 19500, due: 40000, upcoming: 0 } }),
    'GET /api/expenses': count,
    'GET /api/to-do': todos,
  })
  wrapper = await mountPage(OverviewPage, [await routerAt('/')])
}

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
})

describe('OverviewPage', () => {
  it('shows the month and links to what is waiting, whatever its month', async () => {
    await open(({ params }) => ({ body: pageOf([], params.needsReview ? 12 : params.status === 'UNPAID' ? 1 : 0) }))

    expect(document.body.textContent).toContain('₹59,500')
    expect(finance.to('GET', '/api/expenses').every(({ params }) => params.from === undefined)).toBe(true)
    expect(find('a[href="/expenses?needsReview=true"]')!.textContent).toContain('12 copied expenses need a type')
    expect(find('a[href="/expenses?status=UNPAID"]')!.textContent).toContain('1 unpaid expense')
    expect(find('a[href="/expenses?status=PART_PAID"]')).toBeNull()
  })

  it('says so when nothing is waiting', async () => {
    await open(() => ({ body: pageOf([]) }))
    expect(document.body.textContent).toContain('Nothing is waiting')
  })

  it('does not say nothing is waiting when it could not find out', async () => {
    await open(() => NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })

  it('links each thing to do to the page that does it', async () => {
    await open(() => ({ body: pageOf([]) }), () => ({ body: [
      { kind: 'LEASE_ENDING', leaseId: 'l1', ponds: ['Pond 1', 'Pond 2'], endsOn: '2026-12-31' },
      { kind: 'BILL_MISSING', companyId: 'c1', companyName: 'Sample Services', month: '2026-12' },
      { kind: 'PAY_NOT_CONFIRMED', month: '2026-11', workers: 1 },
      { kind: 'PAY_NOT_CONFIRMED', month: '2026-12', workers: 2 },
    ] }))

    expect(find('a[href="/leases/new?renew=l1"]')!.textContent).toContain('Lease for Pond 1, Pond 2 ends 31 Dec 2026')
    expect(find('a[href="/service-companies/bills/new?company=c1&month=2026-12"]')!.textContent)
      .toContain('Bill from Sample Services for December 2026 is not entered')
    expect(find('a[href="/pay/run?month=2026-11"]')!.textContent).toContain('1 worker is not paid for November 2026')
    expect(find('a[href="/pay/run?month=2026-12"]')!.textContent).toContain('2 workers are not paid for December 2026')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })

  it('does not say nothing is waiting when only the list could not be loaded', async () => {
    await open(() => ({ body: pageOf([]) }), () => NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })
})
