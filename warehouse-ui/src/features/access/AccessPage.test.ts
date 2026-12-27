import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'

import type { Access, AccessChange, AccessStatus } from '@/api/types'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { type Answer, fakeWarehouse, refusal } from '@/test/fakeWarehouse'
import { deferred, dialogInput, find, mountPage, typeInto } from '@/test/mountPage'
import AccessPage from './AccessPage.vue'

const BASE = '/api/operator/access-requests'
const CHANGES = '/api/operator/access-changes'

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

/** From 200 kg a day until 2 January to 280 kg until 31 March, with Finisher added. */
function change(extra: Partial<AccessChange> = {}): AccessChange {
  return {
    id: 'c1',
    accessId: 'a',
    companyId: 'company-a',
    companyName: 'Farm a',
    batchId: 'batch-a',
    batchName: 'Batch a',
    pondNames: ['Pond 1'],
    currentFeedTypes: ['Starter', 'Grower'],
    currentMaxKgPerDay: 200,
    currentValidTo: '2027-01-02',
    askedFeedTypes: ['Starter', 'Grower', 'Finisher'],
    askedMaxKgPerDay: 280,
    askedValidTo: '2027-03-31',
    grantedFeedTypes: null,
    grantedMaxKgPerDay: null,
    grantedValidTo: null,
    status: 'PENDING',
    createdAt: '2026-12-27T08:00:00Z',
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
  warehouse = fakeWarehouse({
    [`GET ${BASE}`]: () => ({ body: list }),
    [`GET ${CHANGES}`]: () => ({ body: [] }),
    ...routes,
  })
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

  it('shows revoke for an expired access only while it can still be changed', async () => {
    serve({}, [
      access('late', 'APPROVED', { expired: true, drawable: true, changeable: true }),
      access('over', 'APPROVED', { expired: true, drawable: false, changeable: false }),
    ])
    wrapper = await mountPage(AccessPage)

    expect(find('[data-test="revoke-late"]')).not.toBeNull()
    expect(find('[data-test="revoke-over"]')).toBeNull()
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

  describe('changes', () => {
    const rowText = () => find('[data-test="change-c1"]')!.textContent!.replace(/\s+/g, ' ')
    const serveChange = (routes: Record<string, () => Answer | Promise<Answer>> = {}, one = change()) =>
      serve({ [`GET ${CHANGES}`]: () => ({ body: [one] }), ...routes }, [])

    async function press(name: string) {
      find(`[data-test="${name}"]`)!.click()
      await flushPromises()
    }

    it('shows a waiting change before and after, with the pending requests', async () => {
      serveChange()
      wrapper = await mountPage(AccessPage)

      expect(warehouse!.to('GET', CHANGES)[0]!.params).toEqual({ status: 'PENDING' })
      expect(rowText()).toContain('Farm a, Batch a')
      expect(rowText()).toContain('Change')
      expect(rowText()).toContain('200 → 280 kg')
      expect(rowText()).toContain('2 Jan 2027 → 31 Mar 2027')
      expect(rowText()).toContain('Starter, Grower + Finisher')
      expect(document.body.textContent).not.toContain('No requests')
    })

    it('shows a value that stays once', async () => {
      serveChange({}, change({ askedMaxKgPerDay: 200, askedFeedTypes: ['Starter', 'Grower'] }))
      wrapper = await mountPage(AccessPage)

      expect(rowText()).toContain('200 kg')
      expect(rowText()).not.toContain('200 →')
      expect(rowText()).not.toContain('+')
    })

    it('shows no changes on the other tabs', async () => {
      serveChange()
      wrapper = await mountPage(AccessPage)
      const approved = [...document.body.querySelectorAll('button')].find((b) => b.textContent!.trim() === 'Approved')!
      approved.click()
      await flushPromises()

      expect(find('[data-test="change-c1"]')).toBeNull()
      expect(document.body.textContent).toContain('No requests')
    })

    it('sends one approval for a double click, with what the operator granted', async () => {
      const answer = deferred<Answer>()
      serveChange({ [`POST ${CHANGES}/c1/approve`]: () => answer.promise })
      wrapper = await mountPage(AccessPage)
      await press('approve-change-c1')
      expect(dialogInput('Maximum kg per feeding date').value).toBe('280')
      expect(dialogInput('Valid to').value).toBe('2027-03-31')
      await typeInto('Maximum kg per feeding date', '240')
      const confirm = find('[data-test="confirm-approve-change"]')!
      confirm.click()
      confirm.click()
      answer.resolve({ body: change({ status: 'APPROVED' }) })
      await flushPromises()

      const approvals = warehouse!.to('POST', `${CHANGES}/c1/approve`)
      expect(approvals).toHaveLength(1)
      expect(JSON.parse(approvals[0]!.body!)).toEqual({
        feedTypes: ['Starter', 'Grower', 'Finisher'], maxKgPerDay: 240, validTo: '2027-03-31',
      })
      expect(warehouse!.to('GET', CHANGES)).toHaveLength(2)
    })

    it.each([
      ['Maximum kg per feeding date', '199', 'between 200 and 280 kg'],
      ['Maximum kg per feeding date', '281', 'between 200 and 280 kg'],
      ['Maximum kg per feeding date', '', 'between 200 and 280 kg'],
      ['Valid to', '2027-01-01', 'between 2 Jan 2027 and 31 Mar 2027'],
      ['Valid to', '2027-04-01', 'between 2 Jan 2027 and 31 Mar 2027'],
    ])('sends nothing with %s "%s"', async (label, value, message) => {
      serveChange()
      wrapper = await mountPage(AccessPage)
      await press('approve-change-c1')
      await typeInto(label, value)
      await press('confirm-approve-change')

      expect(find('.v-dialog')!.textContent).toContain(message)
      expect(warehouse!.to('POST', `${CHANGES}/c1/approve`)).toHaveLength(0)
    })

    it('declines once, after asking', async () => {
      const answer = deferred<Answer>()
      serveChange({ [`POST ${CHANGES}/c1/decline`]: () => answer.promise })
      const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
      wrapper = await mountPage(AccessPage)
      await press('decline-change-c1')
      expect(warehouse!.to('POST', `${CHANGES}/c1/decline`)).toHaveLength(0)

      confirm.mockReturnValue(true)
      const button = find('[data-test="decline-change-c1"]')!
      button.click()
      button.click()
      answer.resolve({ body: change({ status: 'DECLINED' }) })
      await flushPromises()
      expect(warehouse!.to('POST', `${CHANGES}/c1/decline`)).toHaveLength(1)
    })

    it('says that a change was replaced, and loads the list again', async () => {
      const why = 'This change is no longer waiting: it was replaced'
      serveChange({ [`POST ${CHANGES}/c1/approve`]: () => refusal(why) })
      wrapper = await mountPage(AccessPage)
      await press('approve-change-c1')
      await press('confirm-approve-change')

      expect(useNotifyStore().message).toBe(why)
      expect(warehouse!.to('GET', CHANGES)).toHaveLength(2)
    })
  })
})
