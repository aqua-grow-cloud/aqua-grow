import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'

import type { ServiceBill } from '@/api/types'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { click, dialogInput, find, last, mountPage, routerAt, typeInto } from '@/test/mountPage'
import { serviceBill } from '@/test/pay'
import { CONFIRM, confirmBill } from './api/companiesApi'
import CompaniesPage from './CompaniesPage.vue'

const COMPANY = { id: 'c1', name: 'Sample Services', phone: '98480' }

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(bills: ServiceBill[] = [serviceBill('k1')], routes: Record<string, Handler> = {}) {
  finance = fakeFinance({
    'GET /api/service-companies': () => ({ body: [COMPANY] }),
    'GET /api/service-bills': () => ({ body: bills }),
    ...routes,
  })
  wrapper = await mountPage(CompaniesPage, [await routerAt('/service-companies')])
}

const body = (method: string, url: string) => JSON.parse(last(finance.to(method, url)).body!) as unknown

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
})

describe('CompaniesPage', () => {
  it('shows each bill with its workers, fee and what is due', async () => {
    await open()
    const bill = find('[data-test="bill-k1"]')!.textContent!
    expect(bill).toContain('Sample Services')
    expect(bill).toContain('December 2026')
    expect(bill).toContain('Asha ₹25,000, Bala ₹35,000, fee ₹5,000')
    expect(bill).toContain('₹65,000')
    expect(bill).toContain('Unpaid')
    expect(find('[data-test="correct-k1"]')!.getAttribute('href')).toBe('/service-companies/bills/k1/correct')
  })

  it('pays a bill', async () => {
    await open(undefined, { 'POST /api/expenses/e-k1/payments': () => ({ body: {} }) })
    await click('[data-test="pay-k1"]')
    expect(dialogInput('Amount').value).toBe('65,000')
  })

  it('cancels a bill with a reason, but not one that is partly paid', async () => {
    const paid = serviceBill('k2')
    paid.expense = { ...paid.expense, settled: 1000, due: 64000, status: 'PART_PAID' }
    await open([serviceBill('k1'), paid], { 'POST /api/service-bills/k1/cancel': () => ({ body: serviceBill('k1') }) })
    expect((find('[data-test="cancel-k2"]') as HTMLButtonElement).disabled).toBe(true)
    await click('[data-test="cancel-k1"]')
    await typeInto('Reason', 'Entered twice')
    await click('[data-test="save"]')
    expect(body('POST', '/api/service-bills/k1/cancel')).toEqual({ reason: 'Entered twice' })
  })

  it('offers nothing on a cancelled bill but its details', async () => {
    const bill = serviceBill('k1')
    bill.expense = { ...bill.expense, status: 'CANCELLED', due: 0 }
    await open([bill])
    for (const action of ['pay', 'correct', 'cancel']) {
      expect(find(`[data-test="${action}-k1"]`)).toBeNull()
    }
    expect(find('[data-test="details-k1"]')).not.toBeNull()
  })

  it('adds a company and changes one', async () => {
    await open([], {
      'POST /api/service-companies': () => ({ body: COMPANY }), 'PUT /api/service-companies/c1': () => ({ body: COMPANY }),
    })
    expect(document.body.textContent).toContain('No bills yet')
    await click('[data-test="add-company"]')
    await typeInto('Name', ' New Co ')
    await click('[data-test="save"]')
    expect(body('POST', '/api/service-companies')).toEqual({ name: 'New Co', phone: null })
    await click('[data-test="edit-c1"]')
    expect(dialogInput('Phone').value).toBe('98480')
    await typeInto('Phone', '')
    await click('[data-test="save"]')
    expect(body('PUT', '/api/service-companies/c1')).toEqual({ name: 'Sample Services', phone: null })
  })

  it('offers to finish a bill that was not answered', async () => {
    const write = useIdempotentWrite(CONFIRM)
    write.begin()
    finance = fakeFinance({ 'POST /api/service-bills': () => NO_ANSWER })
    await write.send({ companyId: 'c1', month: '2026-12', lines: [] }, confirmBill).catch(() => undefined)
    finance.restore()
    await open([])

    expect(find('[data-test="unanswered"]')!.textContent).toContain('December 2026')
    expect(find('[data-test="unanswered"] a')!.getAttribute('href')).toBe('/service-companies/bills/new')
  })

  it('says why it could not load', async () => {
    await open([], { 'GET /api/service-bills': () => refusal('Main account only', 403) })
    expect(document.body.textContent).toContain('Main account only')
  })
})
