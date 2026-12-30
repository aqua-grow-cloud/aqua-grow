import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Sale } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import {
  choose, click, dialogInput, find, last, mountPage, newQueryClient, routerAt, shows, typeIn, typeInto,
} from '@/test/mountPage'
import { sale, saleDetail, salePayment, salesPage } from '@/test/sales'
import IncomePage from './IncomePage.vue'

const NAMED = sale('h1')
const BARE = sale('h2', { date: null, buyer: null, batchId: null, pondId: null, weightKg: null, amount: 0 })
const UNREAD = 'The farm could not be read. Try again.'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

let queryClient: ReturnType<typeof newQueryClient>

async function open(items: Sale[] = [NAMED, BARE], routes: Record<string, Handler> = {}, at = '/income') {
  finance = fakeFinance({
    // Not what the rows add up to: the total covers every page
    'GET /api/sales': () => ({ body: salesPage(items, 900000) }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: 'Batch 7' }] }),
    'GET /api/ponds': () => ({ body: [{ id: 'p1', name: 'North pond' }] }),
    ...routes,
  })
  queryClient = newQueryClient()
  wrapper = await mountPage(IncomePage, [await routerAt(at)], queryClient)
}

const row = (id: string) => find(`[data-test="row-${id}"]`)!.textContent!
const asked = () => last(finance.to('GET', '/api/sales')).params
const text = () => document.body.textContent!

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('the list', () => {
  it('shows each sale, and what was sold in all', async () => {
    await open()

    for (const part of ['12 Dec 2026', 'Blue Delta Traders', 'Batch 7', '1,200 kg', '₹3,00,000']) {
      expect(row('h1')).toContain(part)
    }
    const total = find('[data-test="sold"]')!.textContent
    expect(total).toContain('Sold')
    expect(total).toContain('₹9,00,000')
  })

  it('says so where there is no buyer name or batch', async () => {
    await open()

    expect(row('h2')).toContain('No buyer name')
    expect(row('h2')).toContain('No batch')
  })

  it('shows the same without a wide table on a phone', async () => {
    const width = window.innerWidth
    window.innerWidth = 375
    try {
      await open()

      expect(find('table')).toBeNull()
      for (const part of ['12 Dec 2026', 'Blue Delta Traders', 'Batch 7', '1,200 kg', '₹3,00,000']) {
        expect(row('h1')).toContain(part)
      }
      await click('[data-test="details-h1"]')
      expect(find('[data-test="correct-sale"]')).not.toBeNull()
    } finally {
      window.innerWidth = width
    }
  })

  it('says that nothing matches', async () => {
    await open([])

    expect(text()).toContain('No sales match')
  })

  it.each([[1024, ['[data-test="tick-all"]']], [375, ['[data-test="tick-all"]', '[data-test="row-h1"] .v-checkbox-btn']]])(
    'gives the tick boxes the room their words need, at %s px', async (narrow, boxes) => {
      const width = window.innerWidth
      window.innerWidth = narrow
      try {
        await open()

        // Vuetify's own basis is zero, which leaves a box that may not grow one letter wide
        for (const selector of boxes) {
          expect(find(selector)!.classList).toContain('flex-0-0')
        }
      } finally {
        window.innerWidth = width
      }
    })

  it('asks with the filters, from the first page', async () => {
    await open([], { 'GET /api/sales': () => ({ body: salesPage([NAMED], 900000, 120) }) })
    expect(asked()).toEqual({ page: 0, size: 50 })
    wrapper.findComponent({ name: 'VPagination' }).vm.$emit('update:modelValue', 3)
    await flushPromises()
    expect(asked().page).toBe(2)

    await typeIn('.v-container', 'From', '2026-12-01')
    expect(asked()).toMatchObject({ from: '2026-12-01', page: 0 })
    await typeIn('.v-container', 'To', '2026-12-31')
    await choose(wrapper, 'Batch', 'b1')

    expect(asked()).toMatchObject({ from: '2026-12-01', to: '2026-12-31', batchId: 'b1', page: 0 })
  })

  it('asks for a buyer once the typing stops', async () => {
    await open([], { 'GET /api/sales': () => ({ body: salesPage([NAMED], 900000, 120) }) })
    wrapper.findComponent({ name: 'VPagination' }).vm.$emit('update:modelValue', 2)
    await flushPromises()
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const before = finance.to('GET', '/api/sales').length

    await typeIn('.v-container', 'Buyer', 'del')
    await typeIn('.v-container', 'Buyer', 'delta')
    expect(finance.to('GET', '/api/sales')).toHaveLength(before)
    await vi.advanceTimersByTimeAsync(300)
    vi.useRealTimers()
    await flushPromises()

    expect(finance.to('GET', '/api/sales')).toHaveLength(before + 1)
    expect(asked()).toMatchObject({ buyer: 'delta', page: 0 })
  })
})

describe('when the farm cannot be read', () => {
  it("shows the service's words and no total, and tries again when asked", async () => {
    let answer: Answer = refusal(UNREAD, 503)
    await open([], { 'GET /api/sales': () => answer })
    await shows(UNREAD)

    expect(text()).not.toContain('₹0')
    expect(text()).not.toContain('No sales match')
    expect(find('[data-test="sold"]')).toBeNull()

    answer = { body: salesPage([NAMED], 900000) }
    await click('[data-test="retry"]')

    expect(text()).not.toContain(UNREAD)
    expect(find('[data-test="sold"]')!.textContent).toContain('₹9,00,000')
  })

  it('takes an earlier total and its rows away', async () => {
    let answer: Answer = { body: salesPage([NAMED], 900000) }
    await open([], { 'GET /api/sales': () => answer })

    answer = refusal(UNREAD, 503)
    // As when the window gets focus again
    await queryClient.refetchQueries()
    await flushPromises()

    expect(text()).toContain(UNREAD)
    expect(text()).not.toContain('₹9,00,000')
    expect(find('[data-test="row-h1"]')).toBeNull()
  })
})

describe('a sale', () => {
  it('opens with its pond, and leads to the farm app to correct it', async () => {
    await open()

    await click('[data-test="details-h1"]')

    const dialog = find('.v-dialog')!.textContent
    for (const part of ['12 Dec 2026', 'Blue Delta Traders', 'Batch 7', 'North pond', '1,200 kg', '₹3,00,000']) {
      expect(dialog).toContain(part)
    }
    expect(find('[data-test="correct-sale"]')!.getAttribute('href')).toBe('http://localhost:3000/harvest?edit=h1')
  })
})

const PART = sale('h1', { paid: 200000 })
const SETTLED = sale('h3', { paid: 300000 })
const OVER = sale('h4', { amount: 1000, paid: 1500 })

const box = (id: string) => find(`[data-test="row-${id}"] input[type="checkbox"]`) as HTMLInputElement | null
const tick = (id: string) => click(`[data-test="row-${id}"] input[type="checkbox"]`)
const save = () => find('[data-test="save"]')!
const dialog = () => find('.v-dialog')!.textContent!
const posts = (url: string) => finance.to('POST', url)
const key = (request: { headers: Record<string, unknown> }) => request.headers['Idempotency-Key']

describe('what buyers paid', () => {
  it('shows what was sold, paid and is owed in all, and the state of each sale', async () => {
    await open([], {
      'GET /api/sales': () => ({ body: salesPage([PART, SETTLED, OVER], 900000, 3, 600000, 300000) }),
    })

    expect(find('[data-test="sold"]')!.textContent).toContain('₹9,00,000')
    expect(find('[data-test="paid"]')!.textContent).toContain('₹6,00,000')
    expect(find('[data-test="owed"]')!.textContent).toContain('₹3,00,000')
    expect(row('h1')).toContain('₹1,00,000 owed')
    expect(row('h1')).toContain('₹2,00,000')
    expect(row('h3')).toContain('Paid')
    expect(row('h4')).toContain('Overpaid')
  })

  it('shows nothing as owed for an overpaid sale, and by how much it is overpaid in its details', async () => {
    await open([OVER], { 'GET /api/sales/h4': () => ({ body: saleDetail(OVER) }) })

    const owed = find('[data-test="row-h4"]')!.querySelectorAll('td')[7]!.textContent!.trim()
    expect(owed).toBe('₹0')

    await click('[data-test="details-h4"]')
    expect(dialog()).toContain('Overpaid: ₹500')
    expect(dialog()).not.toContain('Owed:')
  })

  it('starts with what is not fully paid, of every date, when linked to', async () => {
    await open([PART], {}, '/income?open=true')

    expect(asked()).toEqual({ open: true, page: 0, size: 50 })
  })

  it('asks by the chosen state', async () => {
    await open([PART], {}, '/income?open=true')

    await choose(wrapper, 'Status', 'OVERPAID')
    expect(asked()).toEqual({ status: 'OVERPAID', page: 0, size: 50 })
    await choose(wrapper, 'Status', null)
    expect(asked()).toEqual({ page: 0, size: 50 })
  })
})

async function openSale(item: Sale, routes: Record<string, Handler> = {}) {
  await open([item], { [`GET /api/sales/${item.id}`]: () => ({ body: saleDetail(item) }), ...routes })
  await click(`[data-test="details-${item.id}"]`)
}

describe('recording a payment', () => {
  it('starts with what is owed, and sends what was entered', async () => {
    vi.useFakeTimers({ now: new Date('2026-12-30T10:00:00'), toFake: ['Date'] })
    await openSale(PART, { 'POST /api/sales/h1/payments': () => ({ body: saleDetail(SETTLED) }) })
    await click('[data-test="record-payment"]')
    expect(dialog()).toContain('Record payment')
    expect(dialogInput('Amount').value).toBe('1,00,000')

    await choose(wrapper, 'Method', 'BANK')
    await typeInto('Amount', '40,000')
    const listed = finance.to('GET', '/api/sales').length
    await click('[data-test="save"]')

    expect(JSON.parse(posts('/api/sales/h1/payments')[0]!.body!))
      .toEqual({ date: '2026-12-30', method: 'BANK', amount: 40000 })
    expect(key(posts('/api/sales/h1/payments')[0]!)).toBeTruthy()
    expect(useNotifyStore().message).toBe('Payment recorded')
    expect(finance.to('GET', '/api/sales').length).toBeGreaterThan(listed)
    expect(finance.to('GET', '/api/sales/h1').length).toBeGreaterThan(1)
  })

  it('sends nothing for more than is owed', async () => {
    await openSale(PART)
    await click('[data-test="record-payment"]')
    await choose(wrapper, 'Method', 'CASH')

    await typeInto('Amount', '100001')

    expect(dialog()).toContain('Only ₹1,00,000 is owed')
    await click('[data-test="save"]')
    expect(posts('/api/sales/h1/payments')).toHaveLength(0)
  })

  it('records money given back on an overpaid sale, as a negative amount no larger than that', async () => {
    await openSale(OVER, { 'POST /api/sales/h4/payments': () => ({ body: saleDetail(OVER) }) })
    await click('[data-test="record-payment"]')
    expect(dialog()).toContain('Record money given back')
    expect(dialogInput('Amount').value).toBe('-500')
    await choose(wrapper, 'Method', 'CASH')

    await typeInto('Amount', '-501')
    expect(dialog()).toContain('Only ₹500 can be given back')
    expect(save().hasAttribute('disabled')).toBe(true)
    await typeInto('Amount', '500')
    expect(dialog()).toContain('the amount must be less than zero')
    expect(save().hasAttribute('disabled')).toBe(true)
    await typeInto('Amount', '-500')
    await click('[data-test="save"]')

    expect(JSON.parse(posts('/api/sales/h4/payments')[0]!.body!).amount).toBe(-500)
  })

  it('offers no payment on a sale that is paid', async () => {
    await openSale(SETTLED)

    expect(find('[data-test="record-payment"]')).toBeNull()
  })

  it('repeats the same key and body after a lost answer, from a dialog opened anew', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: saleDetail(SETTLED) }]
    let now = PART
    await openSale(PART, {
      'GET /api/sales/h1': () => ({ body: saleDetail(now) }),
      'POST /api/sales/h1/payments': () => answers.shift()!,
    })
    await click('[data-test="record-payment"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')
    expect(save().textContent).toContain('Retry')
    // It may have been recorded: nothing is owed now
    now = sale('h1', { paid: 300000 })
    await click('[data-test="dismiss"]')

    expect(dialog()).toContain('Record payment')
    await click('[data-test="record-payment"]')
    expect(dialogInput('Amount').value).toBe('1,00,000')
    // What was sent, not measured against what is owed by now
    expect(dialog()).not.toContain('₹0')
    expect(dialog()).not.toContain('is owed')
    expect(save().textContent).toContain('Retry')
    await click('[data-test="save"]')

    const sent = posts('/api/sales/h1/payments')
    expect(sent).toHaveLength(2)
    expect(key(sent[1]!)).toBe(key(sent[0]!))
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('says why the sale cannot be read, and offers to try again', async () => {
    let answer: Answer = refusal(UNREAD, 503)
    await openSale(PART, { 'GET /api/sales/h1': () => answer })
    await shows(UNREAD)
    expect(find('[data-test="record-payment"]')).toBeNull()
    expect(dialog()).not.toContain('No payments')

    answer = { body: saleDetail(PART) }
    await click('[data-test="retry-sale"]')

    expect(find('[data-test="record-payment"]')).not.toBeNull()
  })
})

describe('reversing a payment', () => {
  it('needs a reason, and keeps both entries in the history', async () => {
    const paid = salePayment('p1', { amount: 200000 })
    const taken = [
      { ...paid, reversed: true },
      salePayment('p2', { amount: -200000, reversalOf: 'p1', reason: 'Entered twice' }),
    ]
    let payments = [paid]
    await openSale(PART, {
      'GET /api/sales/h1': () => ({ body: saleDetail(PART, payments) }),
      'POST /api/sale-payments/p1/reverse': () => {
        payments = taken
        return { body: { payments } }
      },
    })
    await click('[data-test="reverse-p1"]')
    expect(save().hasAttribute('disabled')).toBe(true)

    await typeInto('Reason', 'Entered twice')
    await click('[data-test="save"]')

    expect(JSON.parse(posts('/api/sale-payments/p1/reverse')[0]!.body!)).toEqual({ reason: 'Entered twice' })
    expect(find('[data-test="payment-p1"]')!.textContent).toContain('₹2,00,000')
    expect(find('[data-test="payment-p2"]')!.textContent).toContain('Entered twice')
    expect(find('[data-test="reverse-p1"]')).toBeNull()
    expect(find('[data-test="reverse-p2"]')).toBeNull()
  })

  it("shows the service's reason when it refuses", async () => {
    await openSale(PART, {
      'GET /api/sales/h1': () => ({ body: saleDetail(PART, [salePayment('p1')]) }),
      'POST /api/sale-payments/p1/reverse': () => refusal('Reverse the money given back first'),
    })
    await click('[data-test="reverse-p1"]')
    await typeInto('Reason', 'Wrong')

    await click('[data-test="save"]')

    expect(useNotifyStore().message).toBe('Reverse the money given back first')
  })
})

describe('marking as paid in full', () => {
  const other = sale('h2', { amount: 1000, date: null })
  const payAll = () => find('[data-test="pay-all"]')

  async function openAll(routes: Record<string, Handler> = {}) {
    await open([PART, other, SETTLED, OVER], routes)
  }

  it('ticks only what money is owed for, and shows how many and the sum', async () => {
    await openAll()
    expect(box('h3')).toBeNull()
    expect(box('h4')).toBeNull()
    expect(payAll()).toBeNull()

    await tick('h1')
    await tick('h2')
    await click('[data-test="pay-all"]')

    expect(dialog()).toContain('2 harvests, ₹1,01,000 in all')
  })

  it('pays on each harvest\'s own date when asked, and clears the ticks once done', async () => {
    await openAll({ 'POST /api/sales/payments': () => ({ body: { paid: 2 } }) })
    await tick('h1')
    await tick('h2')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'UPI')
    await click('[data-test="own-date"] input')
    await click('[data-test="save"]')

    expect(JSON.parse(posts('/api/sales/payments')[0]!.body!))
      .toEqual({ harvestIds: ['h1', 'h2'], method: 'UPI', date: null, expectedTotal: 101000 })
    expect(find('.v-dialog')).toBeNull()
    expect(box('h1')!.checked).toBe(false)
    expect(payAll()).toBeNull()
  })

  it('pays on one date for all', async () => {
    vi.useFakeTimers({ now: new Date('2026-12-30T10:00:00'), toFake: ['Date'] })
    await openAll({ 'POST /api/sales/payments': () => ({ body: { paid: 1 } }) })
    await tick('h1')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')

    expect(JSON.parse(posts('/api/sales/payments')[0]!.body!).date).toBe('2026-12-30')
  })

  it("keeps the ticks after a refusal, and shows the service's reason", async () => {
    const words = 'A harvest has no date. Choose one date for all.'
    await openAll({ 'POST /api/sales/payments': () => refusal(words) })
    await tick('h2')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="own-date"] input')
    await click('[data-test="save"]')

    expect(useNotifyStore().message).toBe(words)
    await click('[data-test="dismiss"]')
    expect(box('h2')!.checked).toBe(true)
  })

  it('speaks of the harvests ticked now once a retry of an unanswered group is refused', async () => {
    const answers: Answer[] = [NO_ANSWER, refusal('One of these harvests was just paid.'), { body: { paid: 2 } }]
    await openAll({ 'POST /api/sales/payments': () => answers.shift()! })
    await tick('h1')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')
    await click('[data-test="dismiss"]')
    await tick('h2')

    await click('[data-test="finish-pay-all"]')
    expect(dialog()).toContain('1 harvest, ₹1,00,000 in all')
    await click('[data-test="save"]')

    expect(dialog()).toContain('2 harvests, ₹1,01,000 in all')
    await click('[data-test="save"]')
    expect(JSON.parse(posts('/api/sales/payments')[2]!.body!))
      .toMatchObject({ harvestIds: ['h1', 'h2'], expectedTotal: 101000 })
  })

  it('shows the new sum once what is owed has changed, with the ticks as they were', async () => {
    const words = 'What is owed has changed. Refresh and try again.'
    let items = [PART, other]
    await open([], {
      'GET /api/sales': () => ({ body: salesPage(items, 900000) }),
      'POST /api/sales/payments': () => {
        items = [sale('h1', { paid: 250000 }), other]
        return refusal(words)
      },
    })
    await tick('h1')
    await tick('h2')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')

    expect(useNotifyStore().message).toBe(words)
    expect(dialog()).toContain('2 harvests, ₹51,000 in all')
    await click('[data-test="dismiss"]')
    expect(box('h1')!.checked).toBe(true)
    expect(box('h2')!.checked).toBe(true)
  })

  it('unticks a harvest that is no longer owed, so that it does not come back ticked', async () => {
    let answer: Answer = { body: salesPage([PART, other], 900000) }
    await open([], { 'GET /api/sales': () => answer })
    const change = async (next: Answer) => {
      answer = next
      await queryClient.refetchQueries()
      await flushPromises()
    }
    await tick('h1')
    await tick('h2')

    // A list that could not be read says nothing about what is owed
    await change(refusal(UNREAD, 503))
    await change({ body: salesPage([PART, other], 900000) })
    expect(box('h1')!.checked).toBe(true)

    // Paid in full elsewhere, then that payment reversed
    await change({ body: salesPage([sale('h1', { paid: 300000 }), other], 900000) })
    await change({ body: salesPage([PART, other], 900000) })
    expect(box('h1')!.checked).toBe(false)
    expect(box('h2')!.checked).toBe(true)

    // The same when the filter no longer lists it at all
    await change({ body: salesPage([PART], 900000) })
    await change({ body: salesPage([PART, other], 900000) })
    expect(box('h2')!.checked).toBe(false)
  })

  it('clears the ticks when a filter or the page changes', async () => {
    await open([], { 'GET /api/sales': () => ({ body: salesPage([PART], 300000, 120) }) })
    await tick('h1')
    await typeIn('.v-container', 'From', '2026-12-01')
    expect(box('h1')!.checked).toBe(false)

    await tick('h1')
    await choose(wrapper, 'Status', 'OPEN')
    expect(box('h1')!.checked).toBe(false)

    await tick('h1')
    wrapper.findComponent({ name: 'VPagination' }).vm.$emit('update:modelValue', 2)
    await flushPromises()
    expect(box('h1')!.checked).toBe(false)
  })

  it('ticks no more than 100', async () => {
    await open(Array.from({ length: 101 }, (_, index) => sale(`s${index}`, { amount: 1 })))

    await click('[data-test="tick-all"] input')

    expect(payAll()!.textContent).toContain('(100)')
    expect(box('s100')!.checked).toBe(false)
    expect(box('s100')!.disabled).toBe(true)
  })

  it('can finish an unanswered group after the ticks are gone, with the same key and body', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { paid: 1 } }]
    await openAll({ 'POST /api/sales/payments': () => answers.shift()! })
    await tick('h1')
    await click('[data-test="pay-all"]')
    await choose(wrapper, 'Method', 'CASH')
    await click('[data-test="save"]')
    await click('[data-test="dismiss"]')
    await choose(wrapper, 'Status', 'OPEN')

    await click('[data-test="finish-pay-all"]')
    expect(dialog()).toContain('1 harvest')
    await click('[data-test="save"]')

    const sent = posts('/api/sales/payments')
    expect(key(sent[1]!)).toBe(key(sent[0]!))
    expect(sent[1]!.body).toBe(sent[0]!.body)
    expect(find('[data-test="finish-pay-all"]')).toBeNull()
  })

  it('works without the wide table on a phone', async () => {
    const width = window.innerWidth
    window.innerWidth = 375
    try {
      await openAll()
      expect(find('table')).toBeNull()
      expect(row('h1')).toContain('₹1,00,000 owed')
      expect(row('h1')).toContain('Paid ₹2,00,000')
      expect(box('h1')!.getAttribute('aria-label')).toBe('Tick Blue Delta Traders, 12 Dec 2026, ₹1,00,000 owed')
      await tick('h1')

      expect(payAll()).not.toBeNull()
    } finally {
      window.innerWidth = width
    }
  })
})
