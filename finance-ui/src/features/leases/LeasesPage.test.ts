import type { QueryClient } from '@tanstack/vue-query'
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'

import type { Lease } from '@/api/types'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { type Answer, fakeFinance, NO_ANSWER } from '@/test/fakeFinance'
import { lease } from '@/test/leases'
import { deferred, find, mountPage, routerAt } from '@/test/mountPage'
import LeasesPage from './LeasesPage.vue'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(answer: Answer | Lease[]) {
  finance = fakeFinance({ 'GET /api/leases': () => (Array.isArray(answer) ? { body: answer } : answer) })
  wrapper = await mountPage(LeasesPage, [await routerAt('/leases')])
}

const queryClientOf = (page: VueWrapper) =>
  page.vm.$.appContext.provides['VUE_QUERY_CLIENT'] as QueryClient
const row = (id: string) => find(`[data-test="row-${id}"]`)!

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
})

describe('LeasesPage', () => {
  const RUNNING = lease('l1', { status: 'RUNNING', settled: 592350, due: 592350 })

  it('shows each lease with what is paid, and links to it and to its renewal', async () => {
    await open([RUNNING, lease('l2', { owner: 'S. Naidu', status: 'ENDED' })])

    for (const text of ['K. Rao', 'Pond 1, Pond 2', '1 Jan 2027', '31 Dec 2027', '₹11,84,700', '₹5,92,350', 'Running']) {
      expect(row('l1').textContent).toContain(text)
    }
    expect(row('l2').textContent).toContain('Ended')
    expect(find('[data-test="open-l1"]')!.getAttribute('href')).toBe('/leases/l1')
    expect(find('[data-test="renew-l1"]')!.getAttribute('href')).toBe('/leases/new?renew=l1')
    expect(find('[data-test="add-lease"]')!.getAttribute('href')).toBe('/leases/new')
  })

  it('shows cards instead of a wide table on a phone', async () => {
    const width = window.innerWidth
    window.innerWidth = 375
    try {
      await open([RUNNING])
      expect(find('table')).toBeNull()
      expect(row('l1').textContent).toContain('₹11,84,700')
      expect(find('[data-test="open-l1"]')).not.toBeNull()
    } finally {
      window.innerWidth = width
    }
  })

  it('tells no leases from leases that could not be loaded', async () => {
    await open([])
    expect(document.body.textContent).toContain('No leases yet')
    wrapper.unmount()
    finance.restore()

    await open(NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('No leases yet')
  })

  it('offers to finish a lease that got no answer', async () => {
    const write = useIdempotentWrite('leases.confirm')
    write.begin('renew:l1')
    await write.send({ owner: 'K. Rao', total: 1184700 }, () => Promise.reject(new Error('no answer'))).catch(() => {})
    await open([])

    expect(find('[data-test="unanswered-0"]')!.textContent).toContain('K. Rao, ₹11,84,700')
    expect(find('[data-test="unanswered-0"] a')!.getAttribute('href')).toBe('/leases/new?renew=l1')
  })

  it('stops offering it once the answer comes and the figures are refreshed', async () => {
    const answer = deferred<object>()
    const write = useIdempotentWrite('leases.confirm')
    write.begin('new')
    const sent = write.send({ owner: 'K. Rao', total: 1184700 }, () => answer.promise)
    await open([])
    expect(find('[data-test="unanswered-0"]')).not.toBeNull()

    answer.resolve({})
    await sent
    await queryClientOf(wrapper).invalidateQueries({ queryKey: ['expenses'] })
    await flushPromises()
    expect(find('[data-test="unanswered-0"]')).toBeNull()
  })
})
