import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { OrderStatus, PurchaseOrder, StockItem, Supplier } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, NO_ANSWER, refusal } from '@/test/fakeWarehouse'
import { deferred, dialogInput, find, last, mountPage, typeInto } from '@/test/mountPage'
import OrdersPage from './OrdersPage.vue'

const BASE = '/api/operator/orders'

function order(id: string, status: OrderStatus): PurchaseOrder {
  return {
    id, supplierId: 'sup1', feedType: 'Grower 3mm', quantity: 1000, pricePerKg: 1.2, status,
    paymentStatus: 'UNPAID', orderDate: '2026-12-01T08:00:00Z', confirmationDate: null, receivedDate: null,
    notes: null,
  }
}

const ORDERS = [order('p', 'PENDING'), order('c', 'CONFIRMED'), order('r', 'RECEIVED'), order('x', 'CANCELLED')]

const SUPPLIERS: Supplier[] = [{
  id: 'sup1', name: 'Fish Feed Co', phone: null, whatsappNumber: '+27 82 000 0000', email: null, address: null,
  externalId: null, feedTypes: ['Grower 3mm'], orderTemplate: null,
}]

const STOCK: StockItem[] = [{ id: 's1', feedType: 'Grower 3mm', onHandKg: 0, sellingPrice: null, threshold: null }]

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse> | undefined

function serve(routes: Record<string, () => Answer | Promise<Answer>> = {}) {
  warehouse = fakeWarehouse({
    [`GET ${BASE}`]: () => ({ body: ORDERS }),
    'GET /api/operator/suppliers': () => ({ body: SUPPLIERS }),
    'GET /api/operator/stock': () => ({ body: STOCK }),
    ...routes,
  })
  return warehouse
}

afterEach(() => {
  wrapper?.unmount()
  warehouse?.restore()
  vi.restoreAllMocks()
})

describe('OrdersPage', () => {
  it('offers each step only where it applies, and no cancel once received', async () => {
    serve()
    wrapper = await mountPage(OrdersPage)

    expect(find('[data-test="confirm-p"]')).not.toBeNull()
    expect(find('[data-test="confirm-c"]')).toBeNull()
    expect(find('[data-test="receive-c"]')).not.toBeNull()
    expect(find('[data-test="receive-p"]')).toBeNull()
    expect(find('[data-test="cancel-p"]')).not.toBeNull()
    expect(find('[data-test="cancel-c"]')).not.toBeNull()
    expect(find('[data-test="cancel-r"]')).toBeNull()
    expect(find('[data-test="cancel-x"]')).toBeNull()
    expect(document.body.textContent).toContain('Fish Feed Co')
  })

  it('places an order once for a double click, with a key and the price per kg', async () => {
    const answer = deferred<Answer>()
    serve({ [`POST ${BASE}`]: () => answer.promise })
    wrapper = await mountPage(OrdersPage)

    find('[data-test="place-order"]')!.click()
    await flushPromises()
    const selects = wrapper.findAllComponents({ name: 'VSelect' })
    last(selects).vm.$emit('update:modelValue', 'sup1')
    last(wrapper.findAllComponents({ name: 'VCombobox' })).vm.$emit('update:modelValue', 'Grower 3mm')
    await flushPromises()
    await typeInto('Quantity (kg)', '1000')
    await typeInto('Price per kg', '1.20')
    const save = find('[data-test="confirm-order"]')!
    save.click()
    save.click()
    answer.resolve({ body: order('n', 'PENDING') })
    await flushPromises()

    const sent = warehouse!.to('POST', BASE)
    expect(sent).toHaveLength(1)
    expect(sent[0]!.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    expect(JSON.parse(sent[0]!.body!)).toEqual({
      supplierId: 'sup1', feedType: 'Grower 3mm', quantity: 1000, pricePerKg: 1.2, notes: null,
    })
  })

  it('brings an unanswered order back after Cancel, so reopening cannot place it twice', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: order('n', 'PENDING') }]
    serve({ [`POST ${BASE}`]: () => answers.shift()! })
    wrapper = await mountPage(OrdersPage)

    find('[data-test="place-order"]')!.click()
    await flushPromises()
    last(wrapper.findAllComponents({ name: 'VSelect' })).vm.$emit('update:modelValue', 'sup1')
    last(wrapper.findAllComponents({ name: 'VCombobox' })).vm.$emit('update:modelValue', 'Grower 3mm')
    await flushPromises()
    await typeInto('Quantity (kg)', '1000')
    await typeInto('Price per kg', '1.20')
    find('[data-test="confirm-order"]')!.click()
    await flushPromises()
    find('[data-test="dismiss-order"]')!.click()
    await flushPromises()

    find('[data-test="place-order"]')!.click()
    await flushPromises()
    expect(find('[data-test="confirm-order"]')!.textContent).toContain('Retry')
    expect((dialogInput('Quantity (kg)') as HTMLInputElement).value).toBe('1000')
    find('[data-test="confirm-order"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('POST', BASE)
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('shows statuses in sentence case', async () => {
    serve()
    wrapper = await mountPage(OrdersPage)

    expect(find('[data-test="actions-p"]')!.closest('tr')!.textContent).toContain('Pending')
    expect(find('[data-test="actions-p"]')!.closest('tr')!.textContent).toContain('Unpaid')
    expect(document.body.textContent).not.toMatch(/PENDING|UNPAID/)
  })

  it('shows None where an order has no step left', async () => {
    serve()
    wrapper = await mountPage(OrdersPage)

    expect(find('[data-test="actions-r"]')!.textContent!.trim()).toBe('None')
    expect(find('[data-test="actions-x"]')!.textContent!.trim()).toBe('None')
    expect(find('[data-test="actions-p"]')!.textContent!.trim()).not.toBe('None')
  })

  it('receives with a key, and repeats the key when the first try got no answer', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: order('c', 'RECEIVED') }]
    serve({ [`PUT ${BASE}/c/receive`]: () => answers.shift()! })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(OrdersPage)

    find('[data-test="receive-c"]')!.click()
    await flushPromises()
    find('[data-test="receive-c"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('PUT', `${BASE}/c/receive`)
    expect(sent).toHaveLength(2)
    expect(sent[0]!.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[0]!.body).toBeUndefined()
  })

  it("shows the warehouse's refusal to cancel", async () => {
    serve({ [`DELETE ${BASE}/c`]: () => refusal('A received order cannot be cancelled') })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(OrdersPage)

    find('[data-test="cancel-c"]')!.click()
    await flushPromises()

    expect(useNotifyStore().message).toBe('A received order cannot be cancelled')
  })

  it('records a payment status', async () => {
    serve({ [`PUT ${BASE}/p/payment`]: () => ({ body: { ...order('p', 'PENDING'), paymentStatus: 'PAID' } }) })
    wrapper = await mountPage(OrdersPage)

    wrapper.findAllComponents({ name: 'VSelect' })[0]!.vm.$emit('update:modelValue', 'PAID')
    await flushPromises()

    expect(warehouse!.to('PUT', `${BASE}/p/payment`)[0]!.params).toEqual({ status: 'PAID' })
  })
})
