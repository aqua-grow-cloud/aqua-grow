import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import FeedAccessCard from './FeedAccessCard.vue'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http }))

const overview = (changes: object = {}) => ({
  data: {
    configured: true, reachable: true, companyStatus: 'ENROLLED', enrolled: true, switchedOn: false,
    availability: [{ feedType: 'Grower 3mm', availableKg: 500 }], accesses: [], ...changes,
  },
})
const access = (changes: object = {}) => ({
  id: 'a1', batchId: 'b1', requestedFeedTypes: ['Grower 3mm'], expectedKgPerDay: 100,
  requestedFrom: '2026-12-20', requestedTo: '2027-03-01', feedTypes: ['Grower 3mm'], maxKgPerDay: 80,
  validFrom: '2026-12-20', validTo: '2027-03-01', status: 'APPROVED', expired: false, closing: false, ...changes,
})

async function mountCard(batchStatus = 'Active') {
  const wrapper = mount(FeedAccessCard, {
    props: { batchId: 'b1', batchStatus },
    global: { plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]], stubs: vuetifyStubs },
  })
  await flushPromises()
  return wrapper
}
type Card = Awaited<ReturnType<typeof mountCard>>

const click = async (wrapper: Card, text: string) => {
  await wrapper.findAll('button').find((b) => b.text() === text)!.trigger('click')
  await flushPromises()
}
const fill = async (wrapper: Card) => {
  await wrapper.find('input[aria-label="Feed types"]').setValue('Grower 3mm')
  await wrapper.find('input[aria-label="Expected kg per day"]').setValue('90')
  await wrapper.find('input[aria-label="From"]').setValue('2026-12-20')
  await wrapper.find('input[aria-label="To"]').setValue('2027-02-01')
}
const submit = async (wrapper: Card) => {
  await wrapper.find('form').trigger('submit')
  await flushPromises()
}
const keyOf = (call: unknown[]) => (call[2] as { headers: Record<string, string> }).headers['Idempotency-Key']

describe('FeedAccessCard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    http.get.mockResolvedValue(overview())
    http.post.mockResolvedValue({ data: access({ status: 'PENDING' }) })
  })

  it('shows nothing to a company that is not enrolled', async () => {
    http.get.mockResolvedValue(overview({ enrolled: false, companyStatus: 'NOT_ENROLLED' }))
    expect((await mountCard()).text()).toBe('')
  })

  it('shows nothing when feed access cannot be read, and asks in the background', async () => {
    http.get.mockRejectedValue(new Error('Network Error'))
    expect((await mountCard()).text()).toBe('')
    expect(http.get).toHaveBeenCalledWith('/api/feed-access', { params: { batchId: 'b1' }, background: true })
  })

  it('offers an enrolled company to request access', async () => {
    const wrapper = await mountCard()
    expect(wrapper.text()).toContain('Warehouse feed access')
    expect(wrapper.text()).toContain('Request feed access')
  })

  it('shows the state of the batch access, without a second request', async () => {
    http.get.mockResolvedValue(overview({ accesses: [access()] }))
    const wrapper = await mountCard()
    expect(wrapper.text()).toContain('Approved')
    expect(wrapper.text()).toContain('80 kg')
    expect(wrapper.text()).not.toContain('Request feed access')
  })

  it.each([
    ['REVOKED', false, 'Revoked'], ['REJECTED', false, 'Rejected'], ['APPROVED', true, 'Expired'],
  ])('lets a batch ask again after %s (expired %s)', async (status, expired, label) => {
    http.get.mockResolvedValue(overview({ accesses: [access({ status, expired })] }))
    const wrapper = await mountCard()
    expect(wrapper.text()).toContain(label)
    expect(wrapper.text()).toContain('Request feed access')
  })

  it.each([
    ['a finished batch', 'Completed', {}],
    ['a suspended company', 'Active', { companyStatus: 'SUSPENDED' }],
    ['an unreachable warehouse', 'Active', { reachable: false }],
  ])('offers no request for %s', async (_, batchStatus, changes) => {
    http.get.mockResolvedValue(overview(changes))
    const wrapper = await mountCard(batchStatus)
    expect(wrapper.text()).toContain('Warehouse feed access')
    expect(wrapper.text()).not.toContain('Request feed access')
  })

  it('requests access once for a double submit, under one key', async () => {
    let answer: (value: unknown) => void = () => {}
    http.post.mockReturnValue(new Promise((resolve) => { answer = resolve }))
    const wrapper = await mountCard()
    await click(wrapper, 'Request feed access')
    await fill(wrapper)
    await submit(wrapper)
    await submit(wrapper)
    answer({ data: access() })
    await flushPromises()

    const [first, second] = http.post.mock.calls as [unknown[], unknown[]]
    expect(first[0]).toBe('/api/feed-access')
    expect(first[1]).toEqual({
      batchId: 'b1', feedTypes: ['Grower 3mm'], expectedKgPerDay: 90, validFrom: '2026-12-20', validTo: '2027-02-01',
    })
    expect(keyOf(first)).toBeTruthy()
    expect(second[1]).toEqual(first[1])
    expect(keyOf(second)).toBe(keyOf(first))
  })

  it('shows the refusal and takes a new key afterwards', async () => {
    http.post.mockRejectedValueOnce({
      response: { status: 400, data: { type: 'BUSINESS_ERROR', message: 'This batch already has an open request' } },
    })
    const wrapper = await mountCard()
    await click(wrapper, 'Request feed access')
    await fill(wrapper)
    await submit(wrapper)
    expect(wrapper.text()).toContain('This batch already has an open request')
    await submit(wrapper)
    expect(keyOf(http.post.mock.calls[1]!)).not.toBe(keyOf(http.post.mock.calls[0]!))
  })
})
