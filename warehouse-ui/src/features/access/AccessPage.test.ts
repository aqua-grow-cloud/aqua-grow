import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Access, AccessStatus } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, refusal } from '@/test/fakeWarehouse'
import { deferred, find, mountPage } from '@/test/mountPage'
import AccessPage from './AccessPage.vue'

const BASE = '/api/operator/access-requests'

function access(id: string, status: AccessStatus, extra: Partial<Access> = {}): Access {
  return {
    id,
    companyId: `company-${id}`,
    companyName: `Farm ${id}`,
    accountId: 'account-1',
    batchId: `batch-${id}`,
    batchName: `Batch ${id}`,
    pondNames: ['Pond 1'],
    requestedFeedTypes: ['Grower 3mm'],
    expectedKgPerDay: 120,
    requestedFrom: '2026-12-01',
    requestedTo: '2027-03-31',
    feedTypes: status === 'PENDING' ? [] : ['Grower 3mm'],
    maxKgPerDay: status === 'PENDING' ? null : 100,
    validFrom: status === 'PENDING' ? null : '2026-12-01',
    validTo: status === 'PENDING' ? null : '2027-03-31',
    status,
    expired: false,
    tokenIssued: false,
    createdAt: '2026-12-01T08:00:00Z',
    decidedAt: null,
    ...extra,
  }
}

const ALL = [
  access('p', 'PENDING'),
  access('a', 'APPROVED'),
  access('x', 'APPROVED', { expired: true }),
  access('r', 'REVOKED'),
  access('j', 'REJECTED'),
]

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse> | undefined

function serve(routes: Record<string, () => Answer | Promise<Answer>> = {}, list: Access[] = ALL) {
  warehouse = fakeWarehouse({ [`GET ${BASE}`]: () => ({ body: list }), ...routes })
  return warehouse
}

afterEach(() => {
  wrapper?.unmount()
  warehouse?.restore()
  vi.restoreAllMocks()
})

describe('AccessPage', () => {
  it('lists pending requests first', async () => {
    serve()
    wrapper = await mountPage(AccessPage)

    expect(warehouse!.to('GET', BASE)[0]!.params).toEqual({ status: 'PENDING' })
  })

  it('shows approve and reject only for a pending request', async () => {
    serve()
    wrapper = await mountPage(AccessPage)

    expect(find('[data-test="approve-p"]')).not.toBeNull()
    expect(find('[data-test="reject-p"]')).not.toBeNull()
    for (const id of ['a', 'x', 'r', 'j']) {
      expect(find(`[data-test="approve-${id}"]`)).toBeNull()
      expect(find(`[data-test="reject-${id}"]`)).toBeNull()
    }
  })

  it('shows revoke only for an approved access that has not expired', async () => {
    serve()
    wrapper = await mountPage(AccessPage)

    expect(find('[data-test="revoke-a"]')).not.toBeNull()
    for (const id of ['p', 'x', 'r', 'j']) {
      expect(find(`[data-test="revoke-${id}"]`)).toBeNull()
    }
  })

  it('lays rows out as agreed: sentence-case status, a labelled reject icon, None where there is no action',
    async () => {
      serve()
      wrapper = await mountPage(AccessPage)

      const chips = [...document.body.querySelectorAll('[data-test="status"]')].map((chip) => chip.textContent!.trim())
      expect(chips).toEqual(['Pending', 'Approved', 'Expired', 'Revoked', 'Rejected'])
      expect(find('[data-test="reject-p"]')!.getAttribute('aria-label')).toBe('Reject')
      expect(find('[data-test="reject-p"]')!.querySelector('.mdi-close')).not.toBeNull()
      for (const id of ['x', 'r', 'j']) {
        expect(find(`[data-test="actions-${id}"]`)!.textContent!.trim()).toBe('None')
      }
    })

  it('shows what was asked while pending, and what was granted once approved', async () => {
    serve({}, [access('p', 'PENDING'), access('a', 'APPROVED')])
    wrapper = await mountPage(AccessPage)

    expect(find('[data-test="row-p"]')!.textContent).toContain('120 kg')
    expect(find('[data-test="row-a"]')!.textContent).toContain('100 kg')
    expect(find('[data-test="row-a"]')!.textContent).toContain('Farm a, Batch a')
  })

  it('never shows a feed token', async () => {
    serve({}, [access('a', 'APPROVED', { tokenIssued: true })])
    wrapper = await mountPage(AccessPage)

    expect(document.body.textContent).not.toMatch(/token/i)
  })

  it('sends one approval for a double click, with what the operator granted', async () => {
    const answer = deferred<Answer>()
    serve({ [`POST ${BASE}/p/approve`]: () => answer.promise })
    wrapper = await mountPage(AccessPage)

    find('[data-test="approve-p"]')!.click()
    await flushPromises()
    const confirm = find('[data-test="confirm-approve"]')!
    confirm.click()
    confirm.click()
    await flushPromises()
    expect(find('[data-test="confirm-approve"]')!.hasAttribute('disabled')).toBe(true)

    answer.resolve({ body: access('p', 'APPROVED') })
    await flushPromises()

    const approvals = warehouse!.to('POST', `${BASE}/p/approve`)
    expect(approvals).toHaveLength(1)
    expect(JSON.parse(approvals[0]!.body!)).toEqual({
      feedTypes: ['Grower 3mm'],
      maxKgPerDay: 120,
      validFrom: '2026-12-01',
      validTo: '2027-03-31',
    })
  })

  it('sends one revoke for a double click', async () => {
    const answer = deferred<Answer>()
    serve({ [`POST ${BASE}/a/revoke`]: () => answer.promise })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(AccessPage)

    const button = find('[data-test="revoke-a"]')!
    button.click()
    button.click()
    answer.resolve({ body: access('a', 'REVOKED') })
    await flushPromises()

    expect(warehouse!.to('POST', `${BASE}/a/revoke`)).toHaveLength(1)
  })

  it("shows the warehouse's refusal", async () => {
    serve({
      [`POST ${BASE}/p/reject`]: () => refusal('Only a pending request can be rejected; this one is APPROVED'),
    })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrapper = await mountPage(AccessPage)

    find('[data-test="reject-p"]')!.click()
    await flushPromises()

    expect(useNotifyStore().message).toBe('Only a pending request can be rejected; this one is APPROVED')
    expect(useNotifyStore().type).toBe('error')
  })
})
