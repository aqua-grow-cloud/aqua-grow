import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { Advance, Employee } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { detailOf } from '@/test/expenses'
import { fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { choose, click, dialogInput, find, last, mountPage, newQueryClient, routerAt, typeInto } from '@/test/mountPage'
import { employee, payslip } from '@/test/pay'
import EmployeePage from './EmployeePage.vue'
import PayPage from './PayPage.vue'

const RAVI = employee('w1', 'Ravi', { advanceBalance: 15000, version: 3 })
const ASHA = employee('a', 'Asha', {
  arrangements: [{ fromMonth: '2026-10', companyId: 'c1', companyName: 'Sample Services' }],
})
const GIVEN: Advance = {
  id: 'g1', kind: 'GIVEN', amount: 15000, date: '2026-12-01', method: 'CASH', preSwitchover: false, reason: null,
  takenBack: false, reversal: false, createdAt: '2026-12-01T06:00:00Z', createdBy: 'ravi',
}

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

const common = (people: Employee[]): Record<string, Handler> => ({
  'GET /api/employees': () => ({ body: people }),
  'GET /api/service-companies': () => ({ body: [{ id: 'c1', name: 'Sample Services', phone: null }] }),
})

async function openList(people: Employee[], routes: Record<string, Handler> = {}) {
  finance = fakeFinance({ ...common(people), ...routes })
  wrapper = await mountPage(PayPage, [await routerAt('/pay')])
}

async function openWorker(person: Employee, routes: Record<string, Handler> = {}, queryClient = newQueryClient()) {
  finance = fakeFinance({
    ...common([person]),
    [`GET /api/employees/${person.id}/advances`]: () => ({ body: [GIVEN] }),
    'GET /api/payslips': () => ({ body: [payslip('s1')] }),
    ...routes,
  })
  wrapper = await mountPage(EmployeePage, [await routerAt(`/pay/employees/${person.id}`)], queryClient)
}

const row = (id: string) => find(`[data-test="row-${id}"]`)?.textContent
const save = () => find('[data-test="save"]') as HTMLButtonElement
const body = (method: string, url: string) => JSON.parse(last(finance.to(method, url)).body!) as unknown

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('PayPage', () => {
  it('shows each worker with who pays them and what they owe', async () => {
    await openList([RAVI, ASHA])
    expect(row('w1')).toContain('₹40,000')
    expect(row('w1')).toContain('Paid directly')
    expect(row('w1')).toContain('₹15,000 advance')
    expect(row('a')).toContain('Sample Services')
    expect(row('a')).not.toContain('₹0')
  })

  it('tells of a change that is still to come', async () => {
    await openList([employee('a', 'Asha', {
      arrangements: [{ fromMonth: '2027-01', companyId: 'c1', companyName: 'Sample Services' }],
    })])
    expect(row('a')).toContain('Paid directly')
    expect(row('a')).toContain('Sample Services from January 2027')
  })

  it('hides who has left, unless they still owe something', async () => {
    await openList([
      employee('x', 'Left', { leftOn: '2026-11-30' }), employee('y', 'Owes', { leftOn: '2026-11-30', advanceBalance: 1 }),
      employee('z', 'Leaving', { leftOn: '2026-12-31' }),
    ])
    expect(row('x')).toBeUndefined()
    expect(row('y')).toContain('Left 30 Nov 2026')
    expect(row('z')).toContain('Leaves 31 Dec 2026')
    await click('[data-test="show-left"] input')
    expect(row('x')).toContain('Left')
  })

  it('adds a worker who is paid through a company', async () => {
    await openList([], { 'POST /api/employees': () => ({ body: ASHA }) })
    expect(document.body.textContent).toContain('No employees yet')
    await click('[data-test="add-employee"]')
    await typeInto('Name', ' Asha ')
    expect(save().disabled).toBe(true)
    await typeInto('Monthly salary', '25,000')
    await choose(wrapper, 'Paid through', 'c1')
    await click('[data-test="save"]')

    expect(body('POST', '/api/employees')).toEqual({
      name: 'Asha', role: null, monthlySalary: 25000, joinedOn: null, leftOn: null, whatsappNumber: null,
      companyId: 'c1', version: null,
    })
    expect(save()).toBeNull()
  })

  it('gives an advance from the list', async () => {
    await openList([RAVI], { 'POST /api/employees/w1/advances': () => ({ body: RAVI }) })
    await click('[data-test="advance-w1"]')
    await typeInto('Amount', '5,000')
    expect(save().disabled).toBe(true)
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')

    expect(body('POST', '/api/employees/w1/advances')).toEqual({ date: '2026-12-27', method: 'CASH', amount: 5000 })
    expect(finance.to('GET', '/api/employees')).toHaveLength(2)
  })

  it('brings an unanswered advance back for the same worker only', async () => {
    await openList([RAVI, ASHA], { 'POST /api/employees/w1/advances': () => NO_ANSWER })
    await click('[data-test="advance-w1"]')
    await typeInto('Amount', '5000')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')
    await click('[data-test="dismiss"]')
    await click('[data-test="advance-a"]')
    expect(dialogInput('Amount').value).toBe('')
    await click('[data-test="dismiss"]')
    await click('[data-test="advance-w1"]')
    expect(dialogInput('Amount').value).toBe('5,000')
    expect(save().textContent).toContain('Retry')
  })
})

describe('EmployeePage', () => {
  it('shows the advances and the pay slips', async () => {
    await openWorker(RAVI)
    expect(document.body.textContent).toContain('₹15,000')
    expect(find('[data-test="entry-g1"]')!.textContent).toContain('Given')
    const slip = find('[data-test="slip-s1"]')!.textContent!
    expect(slip).toContain('December 2026')
    expect(slip).toContain('₹42,000')
    expect(slip).toContain('₹5,000 kept back')
    expect(last(finance.to('GET', '/api/payslips')).params).toEqual({ employeeId: 'w1' })
  })

  it('changes a worker with the version that was looked at', async () => {
    await openWorker(RAVI, { 'PUT /api/employees/w1': () => ({ body: RAVI }) })
    await click('[data-test="edit"]')
    expect(dialogInput('Monthly salary').value).toBe('40,000')
    await typeInto('Last day of work', '2026-12-31')
    await click('[data-test="save"]')
    expect(body('PUT', '/api/employees/w1')).toMatchObject({ name: 'Ravi', leftOn: '2026-12-31', version: 3 })
  })

  it("does not pass off someone else's newer version as the one that was looked at", async () => {
    const queryClient = newQueryClient()
    let now = RAVI
    await openWorker(RAVI, {
      'GET /api/employees': () => ({ body: [now] }), 'PUT /api/employees/w1': () => refusal('Changed meanwhile'),
    }, queryClient)
    await click('[data-test="edit"]')
    now = { ...RAVI, monthlySalary: 45000, version: 4 }
    await queryClient.invalidateQueries()
    await flushPromises()
    await typeInto('WhatsApp number', '98480')
    await click('[data-test="save"]')
    expect(body('PUT', '/api/employees/w1')).toMatchObject({ monthlySalary: 40000, version: 3 })
  })

  it('refuses a last day before the first', async () => {
    await openWorker(employee('w1', 'Ravi', { joinedOn: '2026-12-10' }))
    await click('[data-test="edit"]')
    await typeInto('Last day of work', '2026-12-09')
    expect(save().disabled).toBe(true)
  })

  it('moves a worker to a company from a month on, and back', async () => {
    await openWorker(ASHA, { 'POST /api/employees/a/arrangement': () => ({ body: ASHA }) })
    await click('[data-test="arrange"]')
    await choose(wrapper, 'From', '2027-01')
    await choose(wrapper, 'Paid through', null)
    await click('[data-test="save"]')
    expect(body('POST', '/api/employees/a/arrangement')).toEqual({ fromMonth: '2027-01', companyId: null })
  })

  it('writes off no more than is owed', async () => {
    await openWorker(RAVI, { 'POST /api/employees/w1/write-off': () => ({ body: RAVI }) })
    await click('[data-test="write-off"]')
    expect(dialogInput('Amount').value).toBe('15,000')
    await typeInto('Reason', ' Left ')
    await typeInto('Amount', '15,001')
    expect(save().disabled).toBe(true)
    await typeInto('Amount', '10,000')
    await click('[data-test="save"]')
    expect(body('POST', '/api/employees/w1/write-off')).toEqual({ amount: 10000, reason: 'Left' })
  })

  it('offers no write-off when nothing is owed', async () => {
    await openWorker(ASHA)
    expect(find('[data-test="write-off"]')).toBeNull()
  })

  it('takes back a mistyped advance, but not what a pay slip kept back or what is taken back', async () => {
    await openWorker(RAVI, {
      'GET /api/employees/w1/advances': () => ({ body: [
        GIVEN, { ...GIVEN, id: 'r1', kind: 'RECOVERED', amount: -5000 }, { ...GIVEN, id: 'g2', takenBack: true },
        { ...GIVEN, id: 'g3', reversal: true, amount: -15000 },
      ] }),
      'POST /api/advances/g1/reverse': () => ({ body: RAVI }),
    })
    for (const id of ['r1', 'g2', 'g3']) {
      expect(find(`[data-test="take-back-${id}"]`)).toBeNull()
    }
    await click('[data-test="take-back-g1"]')
    await typeInto('Reason', 'Typing mistake')
    await click('[data-test="save"]')
    expect(body('POST', '/api/advances/g1/reverse')).toEqual({ reason: 'Typing mistake' })
  })

  it('pays a slip that is still owed, and cancels one', async () => {
    const slip = payslip('s1')
    await openWorker(RAVI, {
      'POST /api/expenses/e-s1/payments': () => ({ body: detailOf(slip.expense!) }),
      'POST /api/payslips/s1/cancel': () => ({ body: slip }),
    })
    await click('[data-test="pay-s1"]')
    expect(dialogInput('Amount').value).toBe('37,000')
    await click('[data-test="dismiss"]')
    await click('[data-test="cancel-s1"]')
    await typeInto('Reason', 'Wrong month')
    await click('[data-test="save"]')
    expect(body('POST', '/api/payslips/s1/cancel')).toEqual({ reason: 'Wrong month' })
    expect(useNotifyStore().message).toContain('cancelled')
  })

  it('only shows a slip copied from the farm app, whose cost is among the expenses', async () => {
    await openWorker(RAVI, {
      'GET /api/payslips': () => ({
        body: [payslip('s1', { expense: null }), payslip('s2', { expense: null, coversMonth: false })],
      }),
      'POST /api/payslips/s1/cancel': () => ({ body: payslip('s1', { expense: null, coversMonth: false }) }),
    })
    expect(find('[data-test="slip-s1"]')!.textContent).toContain('₹42,000')
    expect(find('[data-test="slip-s1"]')!.textContent).toContain('Copied from the farm app')
    expect(find('[data-test="slip-s2"]')!.textContent).toContain('Cancelled')
    for (const button of ['pay-s1', 'details-s1', 'cancel-s2']) {
      expect(find(`[data-test="${button}"]`)).toBeNull()
    }
    await click('[data-test="cancel-s1"]')
    expect(document.body.textContent).toContain('Its cost stays among the expenses')
    await typeInto('Reason', 'Was for November')
    await click('[data-test="save"]')
    expect(body('POST', '/api/payslips/s1/cancel')).toEqual({ reason: 'Was for November' })
  })

  it('offers nothing on a cancelled slip but its details', async () => {
    const slip = payslip('s1')
    slip.expense = { ...slip.expense!, status: 'CANCELLED', due: 0 }
    slip.coversMonth = false
    await openWorker(RAVI, { 'GET /api/payslips': () => ({ body: [slip] }) })
    expect(find('[data-test="pay-s1"]')).toBeNull()
    expect(find('[data-test="cancel-s1"]')).toBeNull()
    expect(find('[data-test="details-s1"]')).not.toBeNull()
  })

  it('says so when the worker is not there, or could not be loaded', async () => {
    await openWorker(RAVI, { 'GET /api/employees': () => ({ body: [] }) })
    expect(document.body.textContent).toContain('This employee was not found')
    wrapper.unmount()
    finance.restore()
    await openWorker(RAVI, { 'GET /api/employees': () => refusal('Main account only', 403) })
    expect(document.body.textContent).toContain('Main account only')
  })
})
