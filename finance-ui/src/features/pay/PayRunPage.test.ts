import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { PayMonthLine } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { choose, click, deferred, find, inputIn, last, mountPage, newQueryClient, routerAt, typeIn } from '@/test/mountPage'
import { monthLine, payslip } from '@/test/pay'
import PayPage from './PayPage.vue'
import PayRunPage from './PayRunPage.vue'

const RAVI = monthLine('w1', 'Ravi', { advanceBalance: 15000 })
const SITA = monthLine('w2', 'Sita', { monthlySalary: 30000 })
const PAID = monthLine('w3', 'Mohan', { covered: true })
const BILLED = monthLine('a', 'Asha', { companyId: 'c1', companyName: 'Sample Services', covered: true })
const NOT_BILLED = monthLine('b', 'Bala', { companyId: 'c1', companyName: 'Sample Services' })

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(lines: PayMonthLine[] = [RAVI], routes: Record<string, Handler> = {}, path = '/pay/run',
  queryClient = newQueryClient()) {
  finance?.restore()
  finance = fakeFinance({
    'GET /api/pay-runs': () => ({ body: lines }),
    'GET /api/employees': () => ({ body: [] }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: '818a' }] }),
    ...routes,
  })
  const router = await routerAt(path)
  wrapper = await mountPage(PayRunPage, [router], queryClient)
  return router
}

const row = (id: string) => `[data-test="worker-${id}"]`
const text = (selector: string) => find(selector)!.textContent!.replace(/\s+/g, ' ')
const confirm = () => find('[data-test="confirm"]') as HTMLButtonElement
const type = (id: string, label: string, value: string) => typeIn(row(id), label, value)
const sent = () => JSON.parse(last(finance.to('POST', '/api/pay-runs')).body!) as unknown
const recorded = (): Answer => ({ body: { payslips: [payslip('s1')] } })

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('PayRunPage', () => {
  it('hands over 37,000 of 40,000 and 2,000 bonus when 5,000 of the advance is kept back', async () => {
    const router = await open([RAVI], { 'POST /api/pay-runs': recorded })
    expect(inputIn(row('w1'), 'Base').value).toBe('40,000')
    expect(text(row('w1'))).toContain('₹15,000 advance')
    await type('w1', 'Bonus', '2,000')
    await type('w1', 'Advance back', '5000')

    expect(text('[data-test="hand-over-w1"]')).toContain('₹37,000')
    expect(text('[data-test="card-Farm expense"]')).toContain('₹42,000')
    expect(text('[data-test="card-Cash to hand over"]')).toContain('₹37,000')
    expect(text('[data-test="card-Advance left"]')).toContain('₹10,000')

    await choose(wrapper, 'Paid by', 'BANK')
    await click('[data-test="confirm"]')
    expect(sent()).toEqual({
      month: '2026-12', lines: [{ employeeId: 'w1', base: 40000, bonus: 2000, recover: 5000 }],
      batchId: null, batchName: null, paid: { date: '2026-12-27', method: 'BANK' },
    })
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/pay'))
  })

  it('leaves out whoever is not chosen, and pays nothing yet unless told how', async () => {
    await open([RAVI, SITA], { 'POST /api/pay-runs': recorded })
    await click(`${row('w1')} input[type="checkbox"]`)
    expect(text('[data-test="card-Farm expense"]')).toContain('₹30,000')
    await click('[data-test="confirm"]')

    expect(sent()).toMatchObject({ lines: [{ employeeId: 'w2', base: 30000, bonus: 0, recover: 0 }], paid: null })
  })

  it('shows who is billed or paid already, without a way to choose them', async () => {
    await open([RAVI, PAID, BILLED, NOT_BILLED])

    expect(find(row('a'))).toBeNull()
    expect(text('[data-test="other-a"]')).toContain('Asha, through Sample ServicesAlready billed')
    expect(text('[data-test="other-b"]')).toContain('Bill not entered')
    expect(find(row('w3'))).toBeNull()
    expect(text('[data-test="other-w3"]')).toContain('MohanAlready paid')
    expect(find('[data-test="other-a"] input')).toBeNull()
  })

  it.each([
    ['Advance back', '15,001', 'owes only ₹15,000'],
    ['Advance back', '-1', 'cannot be less than zero'],
    ['Base', '0', 'must be more than zero'],
    ['Base', '4,00', 'Write it as'],
    ['Bonus', '1.234', 'Write it as'],
  ])('refuses %s of %s', async (label, value, message) => {
    await open()
    await type('w1', label, value)
    expect(text(row('w1'))).toContain(message)
    expect(confirm().disabled).toBe(true)
  })

  it('does not keep back more than the pay', async () => {
    await open([monthLine('w1', 'Ravi', { advanceBalance: 90000 })])
    await type('w1', 'Advance back', '40,000.01')
    expect(text(row('w1'))).toContain('more than the pay')
    expect(confirm().disabled).toBe(true)
  })

  it('needs a base, but no worker at all cannot be confirmed either', async () => {
    await open()
    await type('w1', 'Base', '')
    expect(confirm().disabled).toBe(true)
    await click(`${row('w1')} input[type="checkbox"]`)
    expect(confirm().disabled).toBe(true)
  })

  it.each([['2026-12-24T10:00:00', '2026-11'], ['2026-12-25T10:00:00', '2026-12'], ['2027-01-03T10:00:00', '2026-12']])(
    'starts on %s with %s', async (now, month) => {
      vi.setSystemTime(new Date(now))
      await open()
      expect(last(finance.to('GET', '/api/pay-runs')).params).toEqual({ month })
    })

  it('opens the month of the link, and another one that is chosen', async () => {
    await open([RAVI], {}, '/pay/run?month=2026-10')
    expect(last(finance.to('GET', '/api/pay-runs')).params).toEqual({ month: '2026-10' })
    await choose(wrapper, 'Month', '2026-09')
    expect(last(finance.to('GET', '/api/pay-runs')).params).toEqual({ month: '2026-09' })
  })

  it('retries an unanswered run with the same bytes after coming back, though the workers look paid', async () => {
    await open([RAVI, SITA], { 'POST /api/pay-runs': () => NO_ANSWER })
    await type('w1', 'Bonus', '2000')
    await click(`${row('w2')} input[type="checkbox"]`)
    await click('[data-test="confirm"]')
    const first = last(finance.to('POST', '/api/pay-runs'))
    wrapper.unmount()

    finance.restore()
    finance = fakeFinance({ 'GET /api/employees': () => ({ body: [] }) })
    wrapper = await mountPage(PayPage, [await routerAt('/pay')])
    expect(find('[data-test="unanswered-0"]')!.textContent).toContain('December 2026')
    expect(find('[data-test="unanswered-0"] a')!.getAttribute('href')).toBe('/pay/run?month=2026-12')
    wrapper.unmount()

    await open([{ ...RAVI, covered: true }, SITA], { 'POST /api/pay-runs': recorded }, '/pay/run?month=2026-12')
    expect(inputIn(row('w1'), 'Bonus').value).toBe('2,000')
    expect(find(row('w2'))).toBeNull()
    expect(confirm().textContent).toContain('Retry')
    await click('[data-test="confirm"]')
    const again = last(finance.to('POST', '/api/pay-runs'))
    expect(again.body).toBe(first.body)
    expect(again.headers['Idempotency-Key']).toBe(first.headers['Idempotency-Key'])
  })

  it('takes over a salary that was corrected, but leaves alone what was typed', async () => {
    const queryClient = newQueryClient()
    await open([RAVI, SITA], {}, '/pay/run', queryClient)
    wrapper.unmount()

    const corrected = [{ ...RAVI, monthlySalary: 45000 }, SITA]
    await open(corrected, {}, '/pay/run', queryClient)
    expect(inputIn(row('w1'), 'Base').value).toBe('45,000')

    await type('w1', 'Bonus', '2000')
    await type('w2', 'Base', '29000')
    finance.restore()
    finance = fakeFinance({
      'GET /api/pay-runs': () => ({ body: [{ ...RAVI, monthlySalary: 46000 }, { ...SITA, monthlySalary: 31000 }] }),
    })
    await queryClient.invalidateQueries()
    await flushPromises()
    expect(inputIn(row('w1'), 'Base').value).toBe('46,000')
    expect(inputIn(row('w1'), 'Bonus').value).toBe('2000')
    expect(inputIn(row('w2'), 'Base').value).toBe('29000')
  })

  it('keeps showing what was sent when the answer is lost, whoever looks paid by now', async () => {
    const queryClient = newQueryClient()
    let lines = [RAVI, SITA]
    await open([], { 'GET /api/pay-runs': () => ({ body: lines }), 'POST /api/pay-runs': () => NO_ANSWER },
      '/pay/run', queryClient)
    await click(`${row('w2')} input[type="checkbox"]`)
    await click('[data-test="confirm"]')
    expect(confirm().textContent).toContain('Retry')
    expect(text('[data-test="card-Farm expense"]')).toContain('₹40,000')

    lines = [{ ...RAVI, covered: true }, SITA]
    await queryClient.invalidateQueries()
    await flushPromises()
    expect(find(row('w1'))).not.toBeNull()
    expect(text('[data-test="card-Farm expense"]')).toContain('₹40,000')
    expect(document.body.textContent).not.toContain('Nobody is left')
  })

  it('says why the service refuses, and keeps what was typed', async () => {
    await open([RAVI], { 'POST /api/pay-runs': () => refusal('Ravi is already paid for December 2026') })
    await type('w1', 'Bonus', '2000')
    await click('[data-test="confirm"]')
    expect(useNotifyStore().message).toContain('already paid')
    expect(inputIn(row('w1'), 'Bonus').value).toBe('2000')
  })

  it('does not move someone who left before the answer came', async () => {
    const answer = deferred<Answer>()
    const router = await open([RAVI], { 'POST /api/pay-runs': () => answer.promise })
    await click('[data-test="confirm"]')
    wrapper.unmount()
    const push = vi.spyOn(router, 'push')
    answer.resolve(recorded())
    await flushPromises()
    expect(push).not.toHaveBeenCalled()
    expect(useNotifyStore().message).toContain('recorded')
  })

  it('says so when nobody is paid directly, and why it could not load', async () => {
    await open([BILLED])
    expect(document.body.textContent).toContain('Nobody is left to pay directly')
    wrapper.unmount()
    await open([], { 'GET /api/pay-runs': () => refusal('Main account only', 403) })
    expect(document.body.textContent).toContain('Main account only')
  })
})
