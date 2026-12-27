import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'

import type { Company, Reservation, StockItem, StockMovement } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, NO_ANSWER, refusal } from '@/test/fakeWarehouse'
import { dialogInput, find, last, mountPage, typeInto } from '@/test/mountPage'
import StockPage from './StockPage.vue'

const STOCK: StockItem[] = [
  { id: 's1', feedType: 'Grower 3mm', onHandKg: 500, sellingPrice: 1.5, threshold: 100 },
  { id: 's2', feedType: 'Starter 1mm', onHandKg: 40, sellingPrice: null, threshold: 50 },
]

const RESERVATIONS: Reservation[] = [
  { companyId: 'c1', companyName: 'Green Ponds', stockItemId: 's1', feedType: 'Grower 3mm', reservedKg: 100 },
  { companyId: 'c2', companyName: 'Blue Lake', stockItemId: 's1', feedType: 'Grower 3mm', reservedKg: 50 },
]

const COMPANIES: Company[] = [
  { companyId: 'c1', name: 'Green Ponds', status: 'ACTIVE' },
  { companyId: 'c2', name: 'Blue Lake', status: 'ENROLLED' },
]

const MOVEMENTS: StockMovement[] = [
  { id: 'm1', feedType: 'Grower 3mm', deltaKg: -80, balanceKg: 500, type: 'ISSUE', reference: 'issue-1',
    createdAt: '2026-12-18T09:00:00Z' },
]

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse> | undefined

function serve(routes: Record<string, () => Answer | Promise<Answer>> = {}) {
  warehouse = fakeWarehouse({
    'GET /api/operator/stock': () => ({ body: STOCK }),
    'GET /api/operator/reservations': () => ({ body: RESERVATIONS }),
    'GET /api/operator/companies': () => ({ body: COMPANIES }),
    'GET /api/operator/stock/movements': () => ({ body: MOVEMENTS }),
    ...routes,
  })
  return warehouse
}

async function openAdjust(feedType: string) {
  find(`[data-test="adjust-${feedType}"]`)!.click()
  await flushPromises()
}

afterEach(() => {
  wrapper?.unmount()
  warehouse?.restore()
})

describe('StockPage', () => {
  it('shows one stacked bar per feed type: a segment per company reservation and the shared rest', async () => {
    serve()
    wrapper = await mountPage(StockPage)

    const grower = find('[data-test="stock-s1"]')!
    expect(grower.textContent).toContain('Grower 3mm')
    expect(grower.textContent).toContain('500 kg in stock')
    expect(grower.textContent).toContain('Edit reservations')
    const segments = [...grower.querySelectorAll<HTMLElement>('[data-test="bar"] > div')]
    expect(segments.map((segment) => segment.style.width)).toEqual(['20%', '10%', '70%'])
    expect(segments[0]!.style.background).not.toBe(segments[1]!.style.background)
    expect(grower.querySelector('[data-test="legend"]')!.textContent!.replace(/\s+/g, ' ').trim())
      .toBe('Green Ponds 100 kg · Blue Lake 50 kg · Shared 350 kg')

    const starter = find('[data-test="stock-s2"]')!
    expect(starter.textContent).toContain('Low')
    expect(starter.querySelector('[data-test="legend"]')!.textContent!.trim()).toBe('Shared 40 kg')
  })

  it('shows the history of stock changes', async () => {
    serve()
    wrapper = await mountPage(StockPage)

    expect(find('[data-test="history"]')!.textContent).toContain('Issue')
    expect(find('[data-test="history"]')!.textContent).toContain('issue-1')
  })

  it('sends an adjustment with a key made when the dialog opened, and the same key and bytes on retry', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { ...STOCK[0], onHandKg: 520 } }]
    serve({ 'POST /api/operator/stock/adjustments': () => answers.shift()! })
    wrapper = await mountPage(StockPage)

    await openAdjust('s1')
    await typeInto('Change (kg)', '20')
    await typeInto('Reason', 'Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    // No answer: the dialog stays open with the request as sent
    expect(find('[data-test="confirm-adjust"]')).not.toBeNull()
    expect(dialogInput('Change (kg)').disabled).toBe(true)
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('POST', '/api/operator/stock/adjustments')
    expect(sent).toHaveLength(2)
    expect(sent[0]!.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
    expect(JSON.parse(sent[0]!.body!)).toEqual({ feedType: 'Grower 3mm', deltaKg: 20, reason: 'Recount' })

    await openAdjust('s1')
    await typeInto('Change (kg)', '-5')
    await typeInto('Reason', 'Spilt')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()
    expect(warehouse!.to('POST', '/api/operator/stock/adjustments')[2]!.headers['Idempotency-Key'])
      .not.toBe(sent[0]!.headers['Idempotency-Key'])
  })

  it('brings an unanswered adjustment back after Cancel, so reopening cannot make it twice', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { ...STOCK[0], onHandKg: 520 } }]
    serve({ 'POST /api/operator/stock/adjustments': () => answers.shift()! })
    wrapper = await mountPage(StockPage)

    await openAdjust('s1')
    await typeInto('Change (kg)', '20')
    await typeInto('Reason', 'Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()
    find('[data-test="dismiss-adjust"]')!.click()
    await flushPromises()

    await openAdjust('s2')
    expect(find('[data-test="confirm-adjust"]')!.textContent).toContain('Save')
    find('[data-test="dismiss-adjust"]')!.click()
    await flushPromises()

    await openAdjust('s1')
    expect(find('[data-test="confirm-adjust"]')!.textContent).toContain('Retry')
    expect((dialogInput('Change (kg)') as HTMLInputElement).value).toBe('20')
    expect((dialogInput('Reason') as HTMLInputElement).value).toBe('Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('POST', '/api/operator/stock/adjustments')
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('brings an unanswered adjustment back after leaving the screen and coming back', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { ...STOCK[0], onHandKg: 520 } }]
    serve({ 'POST /api/operator/stock/adjustments': () => answers.shift()! })
    wrapper = await mountPage(StockPage)
    await openAdjust('s1')
    await typeInto('Change (kg)', '20')
    await typeInto('Reason', 'Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    wrapper.unmount()
    wrapper = await mountPage(StockPage)
    await openAdjust('s1')

    expect(find('[data-test="confirm-adjust"]')!.textContent).toContain('Retry')
    expect((dialogInput('Reason') as HTMLInputElement).value).toBe('Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()
    const sent = warehouse!.to('POST', '/api/operator/stock/adjustments')
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('shows an adjustment left unanswered by a reload during the save, and finishes it with the same key', async () => {
    const answers: (Answer | Promise<Answer>)[] = [new Promise<Answer>(() => {}), { body: STOCK[0] }]
    serve({ 'POST /api/operator/stock/adjustments': () => answers.shift()! })
    wrapper = await mountPage(StockPage)
    await openAdjust('s1')
    await typeInto('Change (kg)', '20')
    await typeInto('Reason', 'Recount')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    // Still out when the page goes
    wrapper.unmount()
    wrapper = await mountPage(StockPage)

    expect(find('[data-test="unanswered-s1"]')!.textContent).toContain('Grower 3mm by +20 kg (Recount)')
    find('[data-test="unanswered-s1"] button')!.click()
    await flushPromises()
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('POST', '/api/operator/stock/adjustments')
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
    expect(find('[data-test="unanswered-s1"]')).toBeNull()
  })

  it("shows the warehouse's refusal of an adjustment", async () => {
    serve({
      'POST /api/operator/stock/adjustments': () =>
        refusal('This would leave less Grower 3mm than the 150 kg reserved for companies; lower the reservations first'),
    })
    wrapper = await mountPage(StockPage)

    await openAdjust('s1')
    await typeInto('Change (kg)', '-400')
    await typeInto('Reason', 'Damaged')
    find('[data-test="confirm-adjust"]')!.click()
    await flushPromises()

    expect(useNotifyStore().message).toContain('lower the reservations first')
  })

  it('offers no reservation for a company that only asked to enrol, was rejected or is suspended', async () => {
    serve({ 'GET /api/operator/companies': () => ({ body: [...COMPANIES,
      { companyId: 'q', name: 'Asking Farm', status: 'REQUESTED' },
      { companyId: 'r', name: 'Rejected Farm', status: 'REJECTED' },
      { companyId: 'x', name: 'Suspended Farm', status: 'SUSPENDED' }] }) })
    wrapper = await mountPage(StockPage)

    find('[data-test="reserve-s1"]')!.click()
    await flushPromises()

    const offered = last(wrapper.findAllComponents({ name: 'VSelect' })).props('items') as { value: string }[]
    expect(offered.map((option) => option.value)).toEqual(['c1', 'c2'])
  })

  it('sets a reservation for a company', async () => {
    serve({ 'PUT /api/operator/reservations': () => ({ body: RESERVATIONS }) })
    wrapper = await mountPage(StockPage)

    find('[data-test="reserve-s1"]')!.click()
    await flushPromises()
    last(wrapper.findAllComponents({ name: 'VSelect' })).vm.$emit('update:modelValue', 'c2')
    await flushPromises()
    // Choosing the company shows what is held for it now
    expect((dialogInput('Reserved (kg)') as HTMLInputElement).value).toBe('50')
    await typeInto('Reserved (kg)', '75')
    find('[data-test="confirm-reserve"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('PUT', '/api/operator/reservations')
    expect(sent).toHaveLength(1)
    expect(JSON.parse(sent[0]!.body!)).toEqual({ companyId: 'c2', feedType: 'Grower 3mm', kg: 75 })
  })

  it('saves the selling price and threshold together', async () => {
    serve({ 'PUT /api/operator/stock/s2': () => ({ body: STOCK[1] }) })
    wrapper = await mountPage(StockPage)

    find('[data-test="settings-s2"]')!.click()
    await flushPromises()
    await typeInto('Selling price per kg', '2.25')
    find('[data-test="confirm-settings"]')!.click()
    await flushPromises()

    expect(JSON.parse(warehouse!.to('PUT', '/api/operator/stock/s2')[0]!.body!))
      .toEqual({ sellingPrice: 2.25, threshold: 50 })
  })
})
