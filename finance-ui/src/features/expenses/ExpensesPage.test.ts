import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { Expense } from '@/api/types'
import { keycloak } from '@/plugins/keycloak'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { detailOf, expense, pageOf } from '@/test/expenses'
import { type Answer, fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { choose, click, dialogInput, find, last, mountPage, routerAt, typeInto } from '@/test/mountPage'
import ExpensesPage from './ExpensesPage.vue'

const BILL = expense('bill', {
  type: 'SERVICE_COMPANY', amount: 65000, settled: 25000, source: 'SERVICE_BILL', date: '2026-12-26',
})
const FEED = expense('feed', { batchId: 'b1', batchName: '818a', description: 'Grower', payee: 'Fish Feed Co' })
const COPIED = expense('old', {
  type: 'OTHER', amount: 700, source: 'IMPORT', needsReview: true,
  legacyMacro: 'tavudu', legacyCategory: 'phonepay', legacySubType: 'pellets',
})

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(items: Expense[], routes: Record<string, Handler> = {}, path = '/expenses') {
  finance = fakeFinance({
    'GET /api/expenses': () => ({ body: pageOf(items) }),
    'GET /api/expenses/summary': () => ({ body: { spent: 166500, settled: 126500, due: 40000, upcoming: 592350 } }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: '818a' }, { id: 'b2', name: '900' }] }),
    ...routes,
  })
  const router = await routerAt(path)
  wrapper = await mountPage(ExpensesPage, [router])
  return router
}

const row = (id: string) => find(`[data-test="row-${id}"]`)!.textContent!

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.restoreAllMocks()
  vi.useRealTimers()
  keycloak.tokenParsed = { realm_access: { roles: ['Manager'] } }
})

describe('the list', () => {
  it('shows this month, its totals, and what is due on a part-paid row with a Pay button', async () => {
    await open([BILL, FEED])

    expect(last(finance.to('GET', '/api/expenses')).params).toMatchObject({ from: '2026-12-01', to: '2026-12-31', page: 0 })
    for (const text of ['Spent', '₹1,66,500', 'Settled', '₹1,26,500', 'Due', '₹40,000', 'Upcoming lease', '₹5,92,350']) {
      expect(document.body.textContent).toContain(text)
    }
    expect(row('bill')).toContain('₹40,000 due')
    expect(find('[data-test="pay-bill"]')).not.toBeNull()
    expect(row('feed')).toContain('Paid')
    expect(find('[data-test="pay-feed"]')).toBeNull()
  })

  it.each([['LEASE', '/leases'], ['SALARY', '/pay'], ['SERVICE_BILL', '/service-companies'], ['ADVANCE', '/pay']] as const)(
    'opens the page that made a %s entry instead of correcting it here', async (source, path) => {
      await open([expense('x', { source })])

      expect(find('[data-test="open-x"]')!.getAttribute('href')).toBe(path)
      expect(find('[data-test="correct-x"]')).toBeNull()
    })

  it('asks the service again, from the first page, when a filter changes', async () => {
    await open([], { 'GET /api/expenses': () => ({ body: pageOf([FEED], 120) }) })
    wrapper.findComponent({ name: 'VPagination' }).vm.$emit('update:modelValue', 3)
    await flushPromises()
    expect(last(finance.to('GET', '/api/expenses')).params.page).toBe(2)

    await choose(wrapper, 'Batch', 'b1')
    await choose(wrapper, 'Status', 'CANCELLED')

    expect(last(finance.to('GET', '/api/expenses')).params)
      .toMatchObject({ batchId: 'b1', status: 'CANCELLED', page: 0, from: '2026-12-01' })
    expect(last(finance.to('GET', '/api/expenses/summary')).params).toMatchObject({ batchId: 'b1' })
  })

  it('lists copied rows waiting for review, of every date, with their three old labels', async () => {
    await open([COPIED], {}, '/expenses?needsReview=true')

    const { params } = last(finance.to('GET', '/api/expenses'))
    expect(params.needsReview).toBe(true)
    expect(params.from).toBeUndefined()
    expect(row('old')).toContain('tavudu / phonepay / pellets')
  })

  it('shows amount, status and Pay without a wide table on a phone', async () => {
    const width = window.innerWidth
    window.innerWidth = 375
    try {
      await open([BILL])

      expect(find('table')).toBeNull()
      for (const text of ['26 Dec 2026', 'Service company', 'Whole farm', '₹65,000', '₹40,000 due']) {
        expect(row('bill')).toContain(text)
      }
      await click('[data-test="pay-bill"]')
      expect(dialogInput('Amount').value).toBe('40,000')
    } finally {
      window.innerWidth = width
    }
  })

  it('says why it could not load, and does not call that an empty list', async () => {
    await open([], { 'GET /api/expenses': () => NO_ANSWER })

    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('No expenses')
  })

  it('still works when the farm app cannot give the batches', async () => {
    await open([FEED], { 'GET /api/batches': () => NO_ANSWER })

    expect(row('feed')).toContain('818a')
    expect(document.body.textContent).toContain('Batches could not be loaded')
  })
})

describe('adding an expense', () => {
  async function fill(amount: string) {
    await click('[data-test="add-expense"]')
    await choose(wrapper, 'Type', 'FEED')
    await typeInto('Amount', amount)
  }

  it('accepts 5,92,350 as people write it', async () => {
    await open([], { 'POST /api/expenses': () => ({ body: FEED }) })
    await fill('5,92,350')
    await choose(wrapper, 'Belongs to', { id: 'b1', name: '818a' })
    await click('[data-test="save"]')

    const [sent] = finance.to('POST', '/api/expenses')
    expect(JSON.parse(sent!.body!)).toEqual({
      date: '2026-12-27', type: 'FEED', detail: null, amount: 592350, description: null, payee: null,
      batchId: 'b1', batchName: '818a',
    })
    expect(sent!.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    expect(find('[data-test="save"]')).toBeNull()
  })

  it.each(['5,92,350.555', '0', '-5', 'abc'])('shows an error by the field for %s and sends nothing', async (amount) => {
    await open([])
    await fill(amount)

    expect(dialogInput('Amount').closest('.v-input')!.querySelector('.v-messages')!.textContent).not.toBe('')
    await click('[data-test="save"]')
    expect(finance.to('POST', '/api/expenses')).toHaveLength(0)
  })

  it('sends the same key and body again after a lost answer, even from a form opened anew', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: FEED }]
    await open([], { 'POST /api/expenses': () => answers.shift()! })
    await fill('100')
    await click('[data-test="save"]')
    expect(find('[data-test="save"]')!.textContent).toContain('Retry')
    await click('[data-test="dismiss"]')

    await click('[data-test="add-expense"]')
    expect(dialogInput('Amount').value).toBe('100')
    await click('[data-test="save"]')

    const sent = finance.to('POST', '/api/expenses')
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('brings back an unanswered expense started from the overview when Add expense is clicked', async () => {
    await open([], { 'POST /api/expenses': () => NO_ANSWER }, '/expenses/new')
    await choose(wrapper, 'Type', 'FEED')
    await typeInto('Amount', '100')
    await click('[data-test="save"]')
    await click('[data-test="dismiss"]')

    await click('[data-test="add-expense"]')

    expect(dialogInput('Amount').value).toBe('100')
    expect(find('[data-test="save"]')!.textContent).toContain('Retry')
  })

  it('looks again after an unanswered form is closed, and offers to finish it until it is answered', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: FEED }]
    await open([], { 'POST /api/expenses': () => answers.shift()! }, '/expenses/new?type=SEED&amount=12000')
    expect(find('[data-test^="unanswered-"]')).toBeNull()
    await click('[data-test="save"]')
    const before = finance.to('GET', '/api/expenses').length
    await click('[data-test="dismiss"]')

    expect(finance.to('GET', '/api/expenses').length).toBeGreaterThan(before)
    expect(find('[data-test="unanswered-0"]')!.textContent).toContain('₹12,000')
    await click('[data-test="unanswered-0"] button')
    expect(dialogInput('Amount').value).toBe('12,000')
    await click('[data-test="save"]')

    const sent = finance.to('POST', '/api/expenses')
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(find('[data-test="unanswered-0"]')).toBeNull()
  })

  it("keeps the form open with the service's reason when it refuses", async () => {
    await open([], { 'POST /api/expenses': () => refusal('The date cannot be after today') })
    await fill('100')
    await click('[data-test="save"]')

    expect(useNotifyStore().message).toBe('The date cannot be after today')
    expect(dialogInput('Amount').value).toBe('100')
  })

  it.each([['LEASE', 'Leases', '/leases'], ['SALARY', 'Employees and pay', '/pay'],
    ['SERVICE_COMPANY', 'Service companies', '/service-companies']])(
    'points %s to the page that normally creates it', async (type, page, path) => {
      await open([])
      await click('[data-test="add-expense"]')
      await choose(wrapper, 'Type', type)

      expect(find('[data-test="type-hint"]')!.textContent).toContain(`Normally created from ${page}`)
      expect(find('[data-test="type-hint"] a')!.getAttribute('href')).toBe(path)
    })

  it('does not point a branch to pay pages it does not have', async () => {
    keycloak.tokenParsed = { realm_access: { roles: ['Manager'] }, parent_tenant_id: 'main' }
    await open([])
    await click('[data-test="add-expense"]')
    await choose(wrapper, 'Type', 'SALARY')

    expect(find('[data-test="type-hint"]')).toBeNull()
  })

  it('opens filled in from the address, and leaves that address when closed', async () => {
    const router = await open([], { 'POST /api/expenses': () => ({ body: FEED }) },
      '/expenses/new?date=2026-12-20&type=SEED&detail=Rohu&amount=12000.50&description=Fingerlings&batchId=b9&batchName=New%20batch')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/expenses')[0]!.body!)).toEqual({
      date: '2026-12-20', type: 'SEED', detail: 'Rohu', amount: 12000.5, description: 'Fingerlings', payee: null,
      batchId: 'b9', batchName: 'New batch',
    })
    // The router needs a few turns to change the address
    await vi.waitFor(() => expect(router.currentRoute.value.fullPath).toBe('/expenses'))
  })

  it('ignores what makes no sense in the address', async () => {
    await open([], {}, '/expenses/new?date=soon&type=GOLD&amount=5,92')

    expect(dialogInput('Date').value).toBe('2026-12-27')
    expect(dialogInput('Amount').value).toBe('5,92')
    expect(find('[data-test="save"]')!.hasAttribute('disabled')).toBe(true)
  })
})

describe('paying', () => {
  it('offers what is due, and sends the payment', async () => {
    await open([BILL], { 'POST /api/expenses/bill/payments': () => ({ body: detailOf(BILL) }) })
    await click('[data-test="pay-bill"]')
    expect(dialogInput('Amount').value).toBe('40,000')
    await choose(wrapper, 'Method', 'BANK')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/expenses/bill/payments')[0]!.body!))
      .toEqual({ date: '2026-12-27', method: 'BANK', amount: 40000 })
  })

  it('refuses more than is due before asking the service', async () => {
    await open([BILL])
    await click('[data-test="pay-bill"]')
    await choose(wrapper, 'Method', 'CASH')
    await typeInto('Amount', '40,001')

    expect(document.body.textContent).toContain('Only ₹40,000 is due')
    expect(find('[data-test="save"]')!.hasAttribute('disabled')).toBe(true)
  })

  it('settles a negative expense with a negative payment', async () => {
    const recovered = expense('neg', { amount: -8000, settled: -7000, source: 'IMPORT' })
    await open([recovered], { 'POST /api/expenses/neg/payments': () => ({ body: detailOf(recovered) }) })
    await click('[data-test="pay-neg"]')
    await choose(wrapper, 'Method', 'OTHER')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/expenses/neg/payments')[0]!.body!).amount).toBe(-1000)
  })
})

describe('correcting', () => {
  it('needs a reason, and sends the whole expense with it', async () => {
    await open([FEED], { 'POST /api/expenses/feed/correct': () => ({ body: detailOf(FEED) }) })
    await click('[data-test="correct-feed"]')
    await typeInto('Amount', '58,000')
    expect(find('[data-test="save"]')!.hasAttribute('disabled')).toBe(true)

    await typeInto('Reason', 'Wrong bill')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/expenses/feed/correct')[0]!.body!)).toEqual({
      reason: 'Wrong bill',
      expense: {
        date: '2026-12-03', type: 'FEED', detail: null, amount: 58000, description: 'Grower', payee: 'Fish Feed Co',
        batchId: 'b1', batchName: '818a',
      },
    })
  })

  it('keeps the batch of an expense whose batch is known only by name, and its negative amount', async () => {
    const old = expense('neg', { amount: -7000, source: 'IMPORT', batchName: 'Old pond' })
    await open([old], { 'POST /api/expenses/neg/correct': () => ({ body: detailOf(old) }) })
    await click('[data-test="correct-neg"]')
    await typeInto('Reason', 'Typo')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/expenses/neg/correct')[0]!.body!).expense)
      .toMatchObject({ amount: -7000, batchId: null, batchName: 'Old pond' })
  })

  it('settles the type of a copied expense', async () => {
    await open([COPIED], { 'PUT /api/expenses/old/review': () => ({ body: detailOf(COPIED) }) })
    await click('[data-test="review-old"]')
    expect(find('.v-dialog')!.textContent).toContain('tavudu / phonepay / pellets')
    await choose(wrapper, 'Type', 'FEED')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('PUT', '/api/expenses/old/review')[0]!.body!)).toEqual({ type: 'FEED', detail: null })
  })
})

describe('the details of an expense', () => {
  const PAYMENT = {
    id: 'p1', date: '2026-12-04', method: 'UPI' as const, amount: 59500, reversed: false, reversalOf: null, reason: null,
    createdAt: '2026-12-04T06:00:00Z', createdBy: 'ravi',
  }
  const DETAIL = detailOf(FEED, {
    payments: [PAYMENT],
    history: [
      { id: 'h1', kind: 'ORIGINAL', date: '2026-12-03', type: 'FEED', amount: 60000, description: null, reason: null, createdAt: '2026-12-03T06:00:00Z', createdBy: 'ravi' },
      { id: 'h2', kind: 'REVERSAL', date: '2026-12-03', type: 'FEED', amount: -60000, description: null, reason: 'Wrong bill', createdAt: '2026-12-05T06:00:00Z', createdBy: 'sita' },
      { id: 'feed', kind: 'REPLACEMENT', date: '2026-12-03', type: 'FEED', amount: 59500, description: null, reason: 'Wrong bill', createdAt: '2026-12-05T06:00:00Z', createdBy: 'sita' },
    ],
  })

  it('show who changed what and why', async () => {
    await open([FEED], { 'GET /api/expenses/feed': () => ({ body: DETAIL }) })
    await click('[data-test="details-feed"]')

    const text = find('.v-dialog')!.textContent!
    for (const part of ['PhonePe / UPI', '₹60,000', '-₹60,000', '₹59,500', 'Wrong bill', 'sita']) {
      expect(text).toContain(part)
    }
  })

  it('take a payment back with a reason, then show the expense again so it can be cancelled', async () => {
    const unpaid = { ...FEED, settled: 0, due: 59500, status: 'UNPAID' as const }
    let current = DETAIL
    await open([FEED], {
      'GET /api/expenses/feed': () => ({ body: current }),
      'POST /api/payments/p1/reverse': () => {
        current = detailOf(unpaid, { payments: [{ ...PAYMENT, reversed: true }] })
        return { body: current }
      },
      'POST /api/expenses/feed/cancel': () => ({ body: current }),
    })
    await click('[data-test="details-feed"]')
    expect(find('[data-test="cancel-expense"]')!.hasAttribute('disabled')).toBe(true)
    await click('[data-test="reverse-p1"]')
    await typeInto('Reason', 'Bounced')
    await click('[data-test="save"]')

    expect(JSON.parse(finance.to('POST', '/api/payments/p1/reverse')[0]!.body!)).toEqual({ reason: 'Bounced' })
    expect(find('[data-test="reverse-p1"]')).toBeNull()
    await click('[data-test="cancel-expense"]')
    await typeInto('Reason', 'Entered twice')
    await click('[data-test="save"]')
    expect(JSON.parse(finance.to('POST', '/api/expenses/feed/cancel')[0]!.body!)).toEqual({ reason: 'Entered twice' })
  })
})

describe('files', () => {
  async function pick(content: string, size?: number) {
    const file = new File([content], 'expenses.csv', { type: 'text/csv' })
    if (size) {
      Object.defineProperty(file, 'size', { value: size })
    }
    wrapper.findComponent({ name: 'VFileInput' }).vm.$emit('update:modelValue', file)
    await flushPromises()
  }

  it('names the wrong row, and takes the mended file under a new key', async () => {
    const answers: Answer[] = [refusal('Row 4: Unknown type "Feeed"'), { body: { imported: 12 } }]
    await open([], { 'POST /api/expenses/import': () => answers.shift()! })
    await click('[data-test="import"]')
    expect(find('.v-dialog')!.textContent).toContain('yyyy-mm-dd')
    await pick('wrong')
    await click('[data-test="save"]')
    expect(find('.v-dialog')!.textContent).toContain('Row 4: Unknown type "Feeed"')

    await pick('mended')
    expect(find('.v-dialog')!.textContent).not.toContain('Row 4')
    await click('[data-test="save"]')

    const sent = finance.to('POST', '/api/expenses/import')
    expect(await sent[1]!.file!.text()).toBe('mended')
    expect(sent[1]!.headers['Idempotency-Key']).not.toBe(sent[0]!.headers['Idempotency-Key'])
    expect(useNotifyStore().message).toBe('12 expenses imported')
  })

  it('sends the same file under the same key after a lost answer', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { imported: 1 } }]
    await open([], { 'POST /api/expenses/import': () => answers.shift()! })
    await click('[data-test="import"]')
    await pick('rows')
    await click('[data-test="save"]')
    expect(find('.v-dialog .v-alert')!.textContent).toContain('may have been imported')
    await click('[data-test="save"]')

    const sent = finance.to('POST', '/api/expenses/import')
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(useNotifyStore().message).toBe('1 expense imported')
  })

  it('refuses a file larger than the service takes', async () => {
    await open([])
    await click('[data-test="import"]')
    await pick('rows', 1024 * 1024 + 1)

    expect(find('.v-dialog')!.textContent).toContain('larger than 1 MB')
    expect(find('[data-test="save"]')!.hasAttribute('disabled')).toBe(true)
  })

  it('exports the chosen month and batch', async () => {
    const createUrl = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x')
    const link = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    await open([], { 'GET /api/expenses/export': () => ({ body: new Blob(['Date']) }) })
    await choose(wrapper, 'Batch', 'b1')
    await click('[data-test="export"]')

    expect(finance.to('GET', '/api/expenses/export')[0]!.params)
      .toEqual({ from: '2026-12-01', to: '2026-12-31', batchId: 'b1' })
    expect(createUrl).toHaveBeenCalled()
    expect((link.mock.contexts[0] as HTMLAnchorElement).download).toBe('expenses-2026-12.csv')
  })
})
