import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Company } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, refusal } from '@/test/fakeWarehouse'
import { deferred, find, mountPage, typeInto } from '@/test/mountPage'
import CompaniesPage from './CompaniesPage.vue'

const BASE = '/api/operator/companies'

const COMPANIES: Company[] = [
  { companyId: 'e', name: 'Enrolled Farm', status: 'ENROLLED' },
  { companyId: 'a', name: 'Active Farm', status: 'ACTIVE' },
  { companyId: 's', name: 'Suspended Farm', status: 'SUSPENDED' },
]

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse> | undefined

afterEach(() => {
  wrapper?.unmount()
  warehouse?.restore()
  vi.restoreAllMocks()
})

describe('CompaniesPage', () => {
  it('offers switch on to an enrolled company, suspend to an enrolled or active one, re-enrol to a suspended one',
    async () => {
      warehouse = fakeWarehouse({ [`GET ${BASE}`]: () => ({ body: COMPANIES }) })
      wrapper = await mountPage(CompaniesPage)

      expect(find('[data-test="switch-on-e"]')).not.toBeNull()
      expect(find('[data-test="switch-on-a"]')).toBeNull()
      expect(find('[data-test="switch-on-s"]')).toBeNull()
      expect(find('[data-test="suspend-e"]')).not.toBeNull()
      expect(find('[data-test="suspend-a"]')).not.toBeNull()
      expect(find('[data-test="suspend-s"]')).toBeNull()
      expect(find('[data-test="re-enrol-s"]')).not.toBeNull()
      expect(find('[data-test="re-enrol-a"]')).toBeNull()
    })

  it('enrols a company by its tenant id and name, once for a double click', async () => {
    const answer = deferred<Answer>()
    warehouse = fakeWarehouse({
      [`GET ${BASE}`]: () => ({ body: [] }),
      [`POST ${BASE}`]: () => answer.promise,
    })
    wrapper = await mountPage(CompaniesPage)

    find('[data-test="enrol"]')!.click()
    await flushPromises()
    await typeInto('Tenant id', 'tenant-42')
    await typeInto('Name', 'Blue Lake Farm')
    const save = find('[data-test="confirm-enrol"]')!
    save.click()
    save.click()
    answer.resolve({ body: { companyId: 'tenant-42', name: 'Blue Lake Farm', status: 'ENROLLED' } })
    await flushPromises()

    const sent = warehouse.to('POST', BASE)
    expect(sent).toHaveLength(1)
    expect(JSON.parse(sent[0]!.body!)).toEqual({ companyId: 'tenant-42', name: 'Blue Lake Farm' })
  })

  it("switches a company on after confirmation, and shows the warehouse's refusal", async () => {
    warehouse = fakeWarehouse({
      [`GET ${BASE}`]: () => ({ body: COMPANIES }),
      [`POST ${BASE}/e/switch-on`]: () => refusal('This company is not enrolled'),
    })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(CompaniesPage)

    find('[data-test="switch-on-e"]')!.click()
    await flushPromises()

    expect(warehouse.to('POST', `${BASE}/e/switch-on`)).toHaveLength(1)
    expect(useNotifyStore().message).toBe('This company is not enrolled')
  })

  const ASKED: Company[] = [
    { companyId: 'q', name: 'Asking Farm', status: 'REQUESTED' },
    { companyId: 'r', name: 'Rejected Farm', status: 'REJECTED' },
  ]

  it('offers only approve and reject for a request, and only enrol for a rejected company', async () => {
    warehouse = fakeWarehouse({ [`GET ${BASE}`]: () => ({ body: ASKED }) })
    wrapper = await mountPage(CompaniesPage)

    expect(wrapper.text()).toContain('Requested')
    expect(wrapper.text()).toContain('Rejected')
    expect(find('[data-test="approve-q"]')).not.toBeNull()
    expect(find('[data-test="reject-q"]')).not.toBeNull()
    expect(find('[data-test="switch-on-q"]')).toBeNull()
    expect(find('[data-test="suspend-q"]')).toBeNull()
    expect(find('[data-test="re-enrol-r"]')).not.toBeNull()
    expect(find('[data-test="suspend-r"]')).toBeNull()
    expect(find('[data-test="approve-r"]')).toBeNull()
  })

  it.each(['approve', 'reject'])('can %s a request after confirmation', async (decision) => {
    warehouse = fakeWarehouse({
      [`GET ${BASE}`]: () => ({ body: ASKED }),
      [`POST ${BASE}/q/${decision}`]: () => ({ body: ASKED[0] }),
    })
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    wrapper = await mountPage(CompaniesPage)

    find(`[data-test="${decision}-q"]`)!.click()
    await flushPromises()
    expect(warehouse.to('POST', `${BASE}/q/${decision}`)).toHaveLength(0)

    confirm.mockReturnValue(true)
    find(`[data-test="${decision}-q"]`)!.click()
    await flushPromises()
    expect(warehouse.to('POST', `${BASE}/q/${decision}`)).toHaveLength(1)
  })
})
