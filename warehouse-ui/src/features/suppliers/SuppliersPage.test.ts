import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Supplier } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, NO_ANSWER, refusal } from '@/test/fakeWarehouse'
import { deferred, dialogInput, find, mountPage, typeInto } from '@/test/mountPage'
import SuppliersPage from './SuppliersPage.vue'

const BASE = '/api/operator/suppliers'

const SUPPLIER: Supplier = {
  id: 'sup1', name: 'Fish Feed Co', phone: '011 000', whatsappNumber: '+27 82 000 0000', email: null,
  address: 'Main Road', externalId: null, feedTypes: ['Grower 3mm'], orderTemplate: null,
}

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse> | undefined

function serve(routes: Record<string, () => Answer | Promise<Answer>> = {}) {
  warehouse = fakeWarehouse({ [`GET ${BASE}`]: () => ({ body: [SUPPLIER] }), ...routes })
  return warehouse
}

afterEach(() => {
  wrapper?.unmount()
  warehouse?.restore()
  vi.restoreAllMocks()
})

describe('SuppliersPage', () => {
  it('lists suppliers with their feed types', async () => {
    serve()
    wrapper = await mountPage(SuppliersPage)

    expect(document.body.textContent).toContain('Fish Feed Co')
    expect(document.body.textContent).toContain('Grower 3mm')
  })

  it('adds a supplier once for a double click, with a key', async () => {
    const answer = deferred<Answer>()
    serve({ [`POST ${BASE}`]: () => answer.promise })
    wrapper = await mountPage(SuppliersPage)

    find('[data-test="add-supplier"]')!.click()
    await flushPromises()
    await typeInto('Supplier name', 'Pond Pellets')
    await typeInto('WhatsApp number', '+27 82 111 1111')
    const save = find('[data-test="save-supplier"]')!
    save.click()
    save.click()
    answer.resolve({ body: { ...SUPPLIER, id: 'sup2', name: 'Pond Pellets' } })
    await flushPromises()

    const sent = warehouse!.to('POST', BASE)
    expect(sent).toHaveLength(1)
    expect(sent[0]!.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    expect(JSON.parse(sent[0]!.body!)).toMatchObject({
      name: 'Pond Pellets', whatsappNumber: '+27 82 111 1111', phone: null, feedTypes: [],
    })
  })

  it('brings an unanswered new supplier back after Cancel, so reopening cannot add it twice', async () => {
    const answers: Answer[] = [NO_ANSWER, { body: { ...SUPPLIER, id: 'sup2', name: 'Pond Pellets' } }]
    serve({ [`POST ${BASE}`]: () => answers.shift()! })
    wrapper = await mountPage(SuppliersPage)

    find('[data-test="add-supplier"]')!.click()
    await flushPromises()
    await typeInto('Supplier name', 'Pond Pellets')
    find('[data-test="save-supplier"]')!.click()
    await flushPromises()
    find('[data-test="dismiss-supplier"]')!.click()
    await flushPromises()

    find('[data-test="add-supplier"]')!.click()
    await flushPromises()
    expect(find('[data-test="save-supplier"]')!.textContent).toContain('Retry')
    expect((dialogInput('Supplier name') as HTMLInputElement).value).toBe('Pond Pellets')
    find('[data-test="save-supplier"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('POST', BASE)
    expect(sent).toHaveLength(2)
    expect(sent[1]!.headers['Idempotency-Key']).toBe(sent[0]!.headers['Idempotency-Key'])
    expect(sent[1]!.body).toBe(sent[0]!.body)
  })

  it('shows a new supplier left unanswered by a reload, and opens it to retry', async () => {
    const body = JSON.stringify({
      name: 'Pond Pellets', phone: null, whatsappNumber: null, email: null, address: null, externalId: null,
      feedTypes: [], orderTemplate: null,
    })
    sessionStorage.setItem('warehouse-ui.write.:|suppliers.create|new-supplier', JSON.stringify({ key: 'kept-key', body }))
    serve({ [`POST ${BASE}`]: () => ({ body: { ...SUPPLIER, id: 'sup2', name: 'Pond Pellets' } }) })
    wrapper = await mountPage(SuppliersPage)

    expect(find('[data-test="unanswered-supplier"]')!.textContent).toContain('Pond Pellets')
    find('[data-test="unanswered-supplier"] button')!.click()
    await flushPromises()
    find('[data-test="save-supplier"]')!.click()
    await flushPromises()

    expect(warehouse!.to('POST', BASE)[0]!.headers['Idempotency-Key']).toBe('kept-key')
    expect(find('[data-test="unanswered-supplier"]')).toBeNull()
  })

  it('edits a supplier in place, without a key', async () => {
    serve({ [`PUT ${BASE}/sup1`]: () => ({ body: SUPPLIER }) })
    wrapper = await mountPage(SuppliersPage)

    find('[data-test="edit-sup1"]')!.click()
    await flushPromises()
    await typeInto('Address', 'River Road')
    find('[data-test="save-supplier"]')!.click()
    await flushPromises()

    const sent = warehouse!.to('PUT', `${BASE}/sup1`)
    expect(sent).toHaveLength(1)
    expect(sent[0]!.headers['Idempotency-Key']).toBeUndefined()
    expect(JSON.parse(sent[0]!.body!)).toMatchObject({ name: 'Fish Feed Co', address: 'River Road' })
  })

  it("shows the warehouse's refusal to delete", async () => {
    serve({ [`DELETE ${BASE}/sup1`]: () => refusal('This supplier has orders') })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(SuppliersPage)

    find('[data-test="delete-sup1"]')!.click()
    await flushPromises()

    expect(useNotifyStore().message).toBe('This supplier has orders')
  })
})
