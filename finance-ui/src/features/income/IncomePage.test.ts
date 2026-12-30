import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Sale } from '@/api/types'
import { type Answer, fakeFinance, type Handler, refusal } from '@/test/fakeFinance'
import { choose, click, find, last, mountPage, newQueryClient, routerAt, typeIn } from '@/test/mountPage'
import { sale, salesPage } from '@/test/sales'
import IncomePage from './IncomePage.vue'

const NAMED = sale('h1')
const BARE = sale('h2', { date: null, buyer: null, batchId: null, pondId: null, weightKg: null, amount: 0 })
const UNREAD = 'The farm could not be read. Try again.'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

let queryClient: ReturnType<typeof newQueryClient>

async function open(items: Sale[] = [NAMED, BARE], routes: Record<string, Handler> = {}) {
  finance = fakeFinance({
    // Not what the rows add up to: the total covers every page
    'GET /api/sales': () => ({ body: salesPage(items, 900000) }),
    'GET /api/batches': () => ({ body: [{ id: 'b1', name: 'Batch 7' }] }),
    'GET /api/ponds': () => ({ body: [{ id: 'p1', name: 'North pond' }] }),
    ...routes,
  })
  queryClient = newQueryClient()
  wrapper = await mountPage(IncomePage, [await routerAt('/income')], queryClient)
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

    expect(text()).toContain(UNREAD)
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

  it('says nothing about money received or owed', async () => {
    await open()
    await click('[data-test="details-h1"]')

    for (const word of [/\bpaid\b/i, /\bowed\b/i, /\bunpaid\b/i]) {
      expect(text()).not.toMatch(word)
    }
  })
})
