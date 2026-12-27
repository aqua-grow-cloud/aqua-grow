import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { PayMonthLine } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { choose, click, deferred, find, inputIn, last, mountPage, newQueryClient, routerAt, typeIn } from '@/test/mountPage'
import { monthLine, serviceBill } from '@/test/pay'
import BillFormPage from './BillFormPage.vue'

const of = (companyId: string, companyName: string, partial: Partial<PayMonthLine> = {}) =>
  ({ companyId, companyName, ...partial })
const ASHA = monthLine('a', 'Asha', of('c1', 'Sample Services', { monthlySalary: 25000 }))
const BALA = monthLine('b', 'Bala', of('c1', 'Sample Services', { monthlySalary: 35000 }))
const BILLED = monthLine('d', 'Devi', of('c1', 'Sample Services', { covered: true }))
const OTHER = monthLine('o', 'Omar', of('c2', 'Other Services'))
const DIRECT = monthLine('w1', 'Ravi')
const NEW = '/service-companies/bills/new'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(path = `${NEW}?company=c1&month=2026-12`, routes: Record<string, Handler> = {},
  lines: PayMonthLine[] = [ASHA, BALA, BILLED, OTHER, DIRECT], queryClient = newQueryClient()) {
  finance?.restore()
  finance = fakeFinance({
    'GET /api/pay-runs': () => ({ body: lines }),
    'GET /api/service-companies': () => ({ body: [
      { id: 'c1', name: 'Sample Services', phone: null }, { id: 'c2', name: 'Other Services', phone: null },
    ] }),
    'GET /api/service-bills': () => ({ body: [serviceBill('k1')] }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: '818a' }] }),
    ...routes,
  })
  const router = await routerAt(path)
  wrapper = await mountPage(BillFormPage, [router], queryClient)
  return router
}

const row = (id: string) => `[data-test="worker-${id}"]`
const type = (label: string, value: string) => typeIn('[data-test="bill"]', label, value)
const total = () => find('[data-test="total"]')!.textContent
const confirm = () => find('[data-test="confirm"]') as HTMLButtonElement
const sent = (url = '/api/service-bills') => JSON.parse(last(finance.to('POST', url)).body!) as unknown
const recorded = (): Answer => ({ body: serviceBill('k1') })

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('a new bill', () => {
  it("lists only that company's workers and adds up to 65,000 with the fee", async () => {
    const router = await open(undefined, { 'POST /api/service-bills': recorded })
    expect(find(row('o'))).toBeNull()
    expect(find(row('w1'))).toBeNull()
    expect(inputIn(row('a'), 'Amount').value).toBe('25,000')
    await type('Company fee', '5,000')
    expect(total()).toContain('₹65,000')

    await type('Paid now', '20,000')
    expect(confirm().disabled).toBe(true)
    await choose(wrapper, 'Method', 'UPI')
    expect(find('[data-test="still-due"]')!.textContent).toContain('₹45,000')
    await click('[data-test="confirm"]')

    expect(sent()).toEqual({
      companyId: 'c1', month: '2026-12',
      lines: [{ employeeId: 'a', amount: 25000 }, { employeeId: 'b', amount: 35000 }],
      fee: 5000, batchId: null, batchName: null, paid: { date: '2026-12-27', method: 'UPI', amount: 20000 },
    })
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/service-companies'))
  })

  it('shows who is billed already, without a way to choose them', async () => {
    await open()
    expect(find(row('d'))!.textContent).toContain('Already billed')
    expect(find(`${row('d')} input`)).toBeNull()
  })

  it('leaves out a worker who was away, and pays nothing unless told', async () => {
    await open(undefined, { 'POST /api/service-bills': recorded })
    await click(`${row('b')} input[type="checkbox"]`)
    expect(total()).toContain('₹25,000')
    await click('[data-test="confirm"]')
    expect(sent()).toMatchObject({ lines: [{ employeeId: 'a', amount: 25000 }], fee: null, paid: null })
  })

  it('waits for a company, and lists the workers of the one that is chosen', async () => {
    await open(NEW)
    expect(find(row('a'))).toBeNull()
    expect(confirm().disabled).toBe(true)
    await choose(wrapper, 'Service company', 'c2')
    expect(find(row('o'))).not.toBeNull()
    expect(find(row('a'))).toBeNull()
  })

  it('says so when the company had no workers that month', async () => {
    await open(undefined, {}, [DIRECT])
    expect(document.body.textContent).toContain('Nobody was paid through this company in December 2026')
    expect(find('a[href="/pay"]')).not.toBeNull()
  })

  it.each([
    ['Company fee', '-1', 'cannot be less than zero'], ['Company fee', '1.234', 'Write it as'],
    ['Paid now', '60,001', 'more than the bill'],
  ])('refuses %s of %s', async (label, value, message) => {
    await open()
    await choose(wrapper, 'Method', 'CASH')
    await type(label, value)
    expect(document.body.textContent).toContain(message)
    expect(confirm().disabled).toBe(true)
  })

  it('refuses a worker without an amount', async () => {
    await open()
    await typeIn(row('a'), 'Amount', '')
    expect(confirm().disabled).toBe(true)
  })

  it('retries an unanswered bill with the same bytes, though its workers look billed by now', async () => {
    await open(undefined, { 'POST /api/service-bills': () => NO_ANSWER })
    await type('Company fee', '5000')
    await click('[data-test="confirm"]')
    const first = last(finance.to('POST', '/api/service-bills'))
    wrapper.unmount()

    await open(NEW, { 'POST /api/service-bills': recorded },
      [{ ...ASHA, covered: true }, { ...BALA, covered: true }, BILLED])
    expect(find(row('a'))!.textContent).toContain('Asha')
    expect(total()).toContain('₹65,000')
    expect(confirm().textContent).toContain('Retry')
    await click('[data-test="confirm"]')
    const again = last(finance.to('POST', '/api/service-bills'))
    expect(again.body).toBe(first.body)
    expect(again.headers['Idempotency-Key']).toBe(first.headers['Idempotency-Key'])
  })

  it('takes over a salary that was corrected', async () => {
    const queryClient = newQueryClient()
    await open(undefined, {}, undefined, queryClient)
    wrapper.unmount()
    await open(undefined, {}, [{ ...ASHA, monthlySalary: 26000 }, BALA], queryClient)
    expect(inputIn(row('a'), 'Amount').value).toBe('26,000')
  })

  it('keeps showing what was sent when the answer is lost, though its workers look billed by now', async () => {
    const queryClient = newQueryClient()
    let lines = [ASHA, BALA]
    await open(undefined, { 'GET /api/pay-runs': () => ({ body: lines }), 'POST /api/service-bills': () => NO_ANSWER },
      [], queryClient)
    await click('[data-test="confirm"]')
    lines = lines.map((line) => ({ ...line, covered: true }))
    await queryClient.invalidateQueries()
    await flushPromises()
    expect(total()).toContain('₹60,000')
    expect(find(row('a'))!.textContent).not.toContain('Already billed')
  })

  it('says why the service refuses, and keeps what was typed', async () => {
    await open(undefined, { 'POST /api/service-bills': () => refusal('Asha is already paid for December 2026') })
    await type('Company fee', '5000')
    await click('[data-test="confirm"]')
    expect(useNotifyStore().message).toContain('already paid')
    expect(inputIn('[data-test="bill"]', 'Company fee').value).toBe('5000')
  })

  it('does not move someone who left before the answer came', async () => {
    const answer = deferred<Answer>()
    const router = await open(undefined, { 'POST /api/service-bills': () => answer.promise })
    await click('[data-test="confirm"]')
    wrapper.unmount()
    const push = vi.spyOn(router, 'push')
    answer.resolve(recorded())
    await flushPromises()
    expect(push).not.toHaveBeenCalled()
    expect(useNotifyStore().message).toContain('recorded')
  })
})

describe('correcting a bill', () => {
  const CORRECT = '/service-companies/bills/k1/correct'
  const NOW = [{ ...ASHA, covered: true }, { ...BALA, covered: true }, BILLED,
    monthLine('e', 'Esha', of('c1', 'Sample Services'))]

  it('starts from the bill, lets others join, and sends the whole bill with a reason', async () => {
    await open(CORRECT, { 'POST /api/service-bills/k1/correct': recorded }, NOW)
    expect(total()).toContain('₹65,000')
    expect((find(`${row('e')} input[type="checkbox"]`) as HTMLInputElement).checked).toBe(false)
    expect(find('[data-test="paid-now"]')).toBeNull()
    await click(`${row('b')} input[type="checkbox"]`)
    expect(confirm().disabled).toBe(true)
    await type('Reason', ' Bala was away ')
    await click('[data-test="confirm"]')

    expect(sent('/api/service-bills/k1/correct')).toEqual({
      expenseId: 'e-k1', reason: 'Bala was away',
      bill: {
        companyId: 'c1', month: '2026-12', lines: [{ employeeId: 'a', amount: 25000 }], fee: 5000,
        batchId: null, batchName: null, paid: null,
      },
    })
  })

  it('does not go below what is paid', async () => {
    const paid = serviceBill('k1')
    paid.expense = { ...paid.expense, settled: 60000, due: 5000, status: 'PART_PAID' }
    await open(CORRECT, { 'GET /api/service-bills': () => ({ body: [paid] }) }, NOW)
    await type('Reason', 'x')
    await type('Company fee', '0')
    expect(confirm().disabled).toBe(false)
    await typeIn(row('a'), 'Amount', '24,999')
    expect(document.body.textContent).toContain('₹60,000 is already paid')
    expect(confirm().disabled).toBe(true)
  })

  it('says so when the bill is gone or cancelled', async () => {
    await open(CORRECT, { 'GET /api/service-bills': () => ({ body: [] }) }, NOW)
    expect(document.body.textContent).toContain('This bill was not found')
    expect(find('[data-test="bill"]')).toBeNull()
  })
})
