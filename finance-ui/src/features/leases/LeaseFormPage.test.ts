import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Lease, LeaseRequest } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { detailOf, expense, pageOf } from '@/test/expenses'
import { type Answer, fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { lease } from '@/test/leases'
import { choose, click, deferred, find, inputIn, last, mountPage, routerAt, typeIn } from '@/test/mountPage'
import LeaseFormPage from './LeaseFormPage.vue'

const COPIED = expense('old', {
  type: 'LEASE', source: 'IMPORT', amount: 1184700, date: '2026-12-20', description: 'Pond lease',
})

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(routes: Record<string, Handler> = {}, path = '/leases/new') {
  finance = fakeFinance({
    'GET /api/ponds': () => ({ body: [{ id: 'p1', name: 'Pond 1' }, { id: 'p2', name: 'Pond 2' }] }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: '818a' }] }),
    'GET /api/expenses': () => ({ body: pageOf([]) }),
    ...routes,
  })
  const router = await routerAt(path)
  wrapper = await mountPage(LeaseFormPage, [router])
  return router
}

const saved = (warnings: string[] = [], made: Lease = lease('l1')) => (): Answer => ({ body: { lease: made, warnings } })

const type = (label: string, value: string) => typeIn('[data-test="lease"]', label, value)
const value = (label: string) => inputIn('[data-test="lease"]', label).value
const row = (index: number) => `[data-test="instalment-${index}"]`
const confirm = () => find('[data-test="confirm"]') as HTMLButtonElement

async function instalment(index: number, date: string, amount: string) {
  await typeIn(row(index), 'Due on', date)
  await typeIn(row(index), 'Amount', amount)
}

/** Everything but the second instalment. */
async function fill() {
  await type('Owner', ' K. Rao ')
  await choose(wrapper, 'Ponds', ['p1', 'p2'])
  await type('Acres', '10.77')
  await type('Rate per acre, yearly', '1,10,000')
  await type('Start', '2027-01-01')
  await type('End', '2027-12-31')
  await instalment(0, '2027-01-01', '5,92,350')
}

async function fillAll() {
  await fill()
  await click('[data-test="add-instalment"]')
  await instalment(1, '2027-07-01', '592350')
}

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
})

describe('a new lease', () => {
  it('suggests 11,84,700 for 10.77 acres at 1,10,000, and leaves an edited total alone', async () => {
    await open()
    await type('Acres', '10.77')
    await type('Rate per acre, yearly', '1,10,000')
    expect(value('Total')).toBe('11,84,700')

    await type('Total', '11,80,000')
    await type('Acres', '11')
    expect(value('Total')).toBe('11,80,000')
  })

  it('cannot be confirmed until the instalments add up to the total', async () => {
    await open({ 'POST /api/leases': saved() })
    await fill()
    expect(document.body.textContent).toContain('Instalments must add up to the total')
    expect(confirm().disabled).toBe(true)

    await click('[data-test="add-instalment"]')
    await instalment(1, '2027-07-01', '592350')

    expect(document.body.textContent).toContain('Instalments ₹11,84,700 of ₹11,84,700')
    expect(document.body.textContent).not.toContain('must add up')
    expect(confirm().disabled).toBe(false)
  })

  it('sends the lease and opens it', async () => {
    const router = await open({ 'POST /api/leases': saved() })
    await fillAll()
    await choose(wrapper, 'Belongs to', { id: 'b1', name: '818a' })
    await click('[data-test="confirm"]')

    expect(JSON.parse(last(finance.to('POST', '/api/leases')).body!)).toEqual({
      owner: 'K. Rao', ponds: [{ id: 'p1', name: 'Pond 1' }, { id: 'p2', name: 'Pond 2' }], acres: 10.77,
      ratePerAcre: 110000, total: 1184700, start: '2027-01-01', end: '2027-12-31',
      instalments: [
        { dueDate: '2027-01-01', amount: 592350, batchId: null, batchName: null },
        { dueDate: '2027-07-01', amount: 592350, batchId: 'b1', batchName: '818a' },
      ],
      replacesExpenseId: null,
    })
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/leases/l1'))
  })

  it('shows what looks wrong after saving, until the lease is opened', async () => {
    const router = await open({ 'POST /api/leases': saved(['Pond 1 is also leased from S. Naidu']) })
    await fillAll()
    await click('[data-test="confirm"]')

    expect(document.body.textContent).toContain('Pond 1 is also leased from S. Naidu')
    expect(router.currentRoute.value.path).toBe('/leases/new')
    expect(confirm()).toBeNull()
    expect(find('[data-test="open-lease"]')!.getAttribute('href')).toBe('/leases/l1')
  })

  it.each([
    ['Owner', ' '], ['Acres', '0'], ['Acres', '1.2345'], ['Rate per acre, yearly', 'x'], ['Total', '0'],
    ['Start', ''], ['End', '2026-12-31'],
  ])('cannot be confirmed with %s "%s"', async (label, text) => {
    await open()
    await fillAll()
    await type('Total', '1184700')
    expect(confirm().disabled).toBe(false)

    await type(label, text)
    expect(confirm().disabled).toBe(true)
  })

  it('may be one sum without a rate', async () => {
    await open()
    await fillAll()
    await type('Total', '1184700')
    await type('Rate per acre, yearly', '')

    expect(confirm().disabled).toBe(false)
  })

  it('says what is still missing, and what cannot be changed afterwards', async () => {
    await open()
    await fillAll()
    expect(document.body.textContent).not.toContain('Still needed')
    expect(document.body.textContent).toContain('cannot be changed after confirming')

    await type('Owner', '')
    await typeIn(row(1), 'Due on', '')
    expect(document.body.textContent).toContain('Still needed: owner, due date of instalment 2')
  })

  it('tells about a warning that comes after leaving the page, and stays where the person went', async () => {
    const answer = deferred<Answer>()
    const router = await open({ 'POST /api/leases': () => answer.promise })
    await fillAll()
    await click('[data-test="confirm"]')
    const notify = useNotifyStore()
    await router.push('/leases')
    const push = vi.spyOn(router, 'push')
    wrapper.unmount()

    answer.resolve(saved(['Pond 1 is also leased from S. Naidu'])())
    await flushPromises()
    expect(notify.message).toContain('Pond 1 is also leased from S. Naidu')
    expect(push).not.toHaveBeenCalled()
  })

  it('takes an instalment off again', async () => {
    await open()
    await fillAll()
    await click('[data-test="remove-1"]')

    expect(find(row(1))).toBeNull()
    expect(find('[data-test="remove-0"]')).toBeNull()
    expect(confirm().disabled).toBe(true)
  })

  it('says so when the ponds cannot be loaded', async () => {
    await open({ 'GET /api/ponds': () => NO_ANSWER })
    expect(document.body.textContent).toContain('Ponds could not be loaded')
  })
})

describe('a copied lease expense', () => {
  it('can be replaced', async () => {
    await open({
      'POST /api/leases': saved(),
      'GET /api/expenses': () => ({ body: pageOf([COPIED]) }),
    })
    expect(last(finance.to('GET', '/api/expenses')).params).toMatchObject({ type: 'LEASE', source: 'IMPORT' })
    await fillAll()
    await choose(wrapper, 'Replaces a copied expense', 'old')
    await click('[data-test="confirm"]')

    expect(JSON.parse(last(finance.to('POST', '/api/leases')).body!).replacesExpenseId).toBe('old')
  })

  it('puts its batch on the instalments, also on one added later', async () => {
    await open({
      'POST /api/leases': saved(),
      'GET /api/expenses': () => ({ body: pageOf([{ ...COPIED, batchId: 'b1', batchName: '818a' }]) }),
    })
    await fill()
    await choose(wrapper, 'Replaces a copied expense', 'old')
    const select = wrapper.findAllComponents({ name: 'VSelect' })
      .find((item) => item.props('label') === 'Replaces a copied expense')!
    expect(select.props('items')[0].title).toContain('818a')
    await click('[data-test="add-instalment"]')
    await instalment(1, '2027-07-01', '592350')
    await click('[data-test="confirm"]')

    const sent = JSON.parse(last(finance.to('POST', '/api/leases')).body!) as LeaseRequest
    expect(sent.instalments.map(({ batchId }) => batchId)).toEqual(['b1', 'b1'])
  })

  it('is still shown on an unanswered lease, though it is no longer in the list', async () => {
    let items = [COPIED]
    const router = await open({
      'POST /api/leases': () => NO_ANSWER,
      'GET /api/expenses': () => ({ body: pageOf(items) }),
      'GET /api/expenses/old': () => ({ body: detailOf({ ...COPIED, status: 'CANCELLED' }) }),
    })
    await fillAll()
    await choose(wrapper, 'Replaces a copied expense', 'old')
    await click('[data-test="confirm"]')
    wrapper.unmount()

    items = []
    wrapper = await mountPage(LeaseFormPage, [router])
    expect(find('[data-test="lease"]')!.textContent).toContain('Replaces a copied expense')
    expect(find('[data-test="lease"]')!.textContent).toContain('₹11,84,700, 20 Dec 2026, Pond lease')
  })

  it('is looked for before saying anything about it', async () => {
    const answer = deferred<Answer>()
    await open({ 'GET /api/expenses': () => answer.promise })
    expect(document.body.textContent).toContain('Looking for lease expenses copied from the farm app')

    answer.resolve({ body: pageOf([]) })
    await flushPromises()
    expect(document.body.textContent).not.toContain('Looking for')
  })

  it('is not mentioned when there is none, but is when they could not be loaded', async () => {
    await open()
    expect(document.body.textContent).not.toContain('Replaces a copied expense')
    wrapper.unmount()
    finance.restore()

    await open({ 'GET /api/expenses': () => NO_ANSWER })
    expect(document.body.textContent).toContain('Copied lease expenses could not be loaded')
  })
})

describe('a renewal', () => {
  it('fills in the old lease with the dates a year later', async () => {
    await open({ 'GET /api/leases/l1': () => ({ body: lease('l1') }) }, '/leases/new?renew=l1')

    expect(['Owner', 'Acres', 'Rate per acre, yearly', 'Start', 'End', 'Total'].map(value))
      .toEqual(['K. Rao', '10.77', '1,10,000', '2028-01-01', '2028-12-31', '11,84,700'])
    expect(find('[data-test="lease"]')!.textContent).toContain('Pond 1')
    expect(find('[data-test="lease"]')!.textContent).toContain('Pond 2')
  })

  it('says why when the old lease cannot be loaded', async () => {
    await open({ 'GET /api/leases/l1': () => refusal('Not found', 404) }, '/leases/new?renew=l1')

    expect(document.body.textContent).toContain('Not found')
    expect(find('[data-test="lease"]')).toBeNull()
  })
})

describe('no answer', () => {
  it('sends the same lease with the same key again, also after leaving the page', async () => {
    let answer: Answer = NO_ANSWER
    const router = await open({ 'POST /api/leases': () => answer })
    await fillAll()
    await click('[data-test="confirm"]')
    expect(document.body.textContent).toContain('may have been recorded')
    wrapper.unmount()

    answer = { body: { lease: lease('l1'), warnings: [] } }
    wrapper = await mountPage(LeaseFormPage, [router])
    expect(value('Owner')).toBe('K. Rao')
    expect(value('Total')).toBe('11,84,700')
    expect(confirm().textContent).toContain('Retry')
    await click('[data-test="confirm"]')

    const [first, second] = finance.to('POST', '/api/leases')
    expect(second!.body).toBe(first!.body)
    expect(second!.headers['Idempotency-Key']).toBe(first!.headers['Idempotency-Key'])
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/leases/l1'))
  })

  it('does not put an unanswered new lease in place of a renewal', async () => {
    await open({ 'POST /api/leases': () => NO_ANSWER })
    await fillAll()
    await type('Owner', 'S. Naidu')
    await click('[data-test="confirm"]')
    wrapper.unmount()
    finance.restore()

    await open({ 'GET /api/leases/l1': () => ({ body: lease('l1') }) }, '/leases/new?renew=l1')
    expect(value('Owner')).toBe('K. Rao')
    expect(confirm().textContent).toContain('Confirm lease')
  })

  it('keeps the form after a refusal', async () => {
    await open({ 'POST /api/leases': () => refusal('The year 2072 cannot be right') })
    await fillAll()
    await click('[data-test="confirm"]')
    await flushPromises()

    expect(value('Owner')).toBe(' K. Rao ')
    expect(confirm().disabled).toBe(false)
  })
})
