import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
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

  describe('extending', () => {
    const current = (changes: object = {}) =>
      access({ maxKgPerDay: 200, validTo: '2027-01-02', drawable: true, changeable: true, latestChange: null, ...changes })
    const change = (changes: object = {}) => ({
      id: 'c1', accessId: 'a1', askedFeedTypes: ['Grower 3mm'], askedMaxKgPerDay: 280, askedValidTo: '2027-03-31',
      status: 'PENDING', createdAt: '2026-12-27T08:00:00Z', decidedAt: null, ...changes,
    })
    const textWith = async (one: object, batchStatus = 'Active', changes: object = {}) => {
      http.get.mockResolvedValue(overview({ accesses: [one], ...changes }))
      return (await mountCard(batchStatus)).text().replace(/\s+/g, ' ')
    }

    beforeEach(() => vi.useFakeTimers({ now: new Date(2026, 11, 27, 10), toFake: ['Date'] }))
    afterEach(() => vi.useRealTimers())

    it('says when access ends soon and offers to extend it', async () => {
      const text = await textWith(current())
      expect(text).toContain('200 kg (5 bags)')
      expect(text).toContain('Ends in 6 days')
      expect(text).toContain('Extend or change')
    })

    it.each([
      ['2027-01-03', 'Ends in 7 days'], ['2026-12-28', 'Ends in 1 day'], ['2026-12-27', 'Ends today'],
    ])('for an end on %s says %s', async (validTo, message) => {
      expect(await textWith(current({ validTo }))).toContain(message)
    })

    it('says nothing about an end more than a week away', async () => {
      expect(await textWith(current({ validTo: '2027-01-04' }))).not.toContain('Ends')
    })

    it('shows a waiting change and that feeding goes on', async () => {
      const asked = 'Change requested: 280 kg a day (7 bags), to 31 Mar 2027. Waiting for the warehouse.'
      const goesOn = 'You can keep collecting 5 bags a day.'
      expect(await textWith(current({ latestChange: change() }))).toContain(`${asked} ${goesOn}`)
      const stopped = await textWith(current({ expired: true, drawable: false, latestChange: change() }))
      expect(stopped).toContain(asked)
      expect(stopped).not.toContain(goesOn)
      expect(await textWith(current({ expired: true, latestChange: change() }))).not.toContain(goesOn)
    })

    it('names the feed types a waiting change adds', async () => {
      const latestChange = change({ askedFeedTypes: ['Grower 3mm', 'Finisher'] })
      expect(await textWith(current({ latestChange }))).toContain('to 31 Mar 2027, with Finisher.')
    })

    it('shows a declined change', async () => {
      const latestChange = change({ status: 'DECLINED', decidedAt: '2026-12-28T10:00:00Z' })
      expect(await textWith(current({ latestChange })))
        .toContain('Change declined on 28 Dec 2026. Your access is unchanged.')
    })

    it('says how long feeding can be entered after the end', async () => {
      vi.setSystemTime(new Date(2027, 0, 3, 10))
      const text = await textWith(current({ expired: true, lateEntryUntil: '2027-01-05' }))
      expect(text).toContain('Ended 2 Jan 2027. You can enter feeding up to 2 Jan 2027 until 5 Jan 2027.')
      expect(text).toContain('Extend or change')
      expect(text).not.toContain('Request feed access')
    })

    it.each([[false], [undefined]])('asks anew once an expired access is not changeable (%s)', async (changeable) => {
      const text = await textWith(current({ expired: true, drawable: false, changeable }))
      expect(text).toContain('Request feed access')
      expect(text).not.toContain('Extend or change')
    })

    it.each([
      ['a finished batch', 'Completed', {}, {}],
      ['an unreachable warehouse', 'Active', { reachable: false }, {}],
      ['a suspended company', 'Active', { companyStatus: 'SUSPENDED' }, {}],
      ['an access being closed', 'Active', {}, { closing: true }],
    ])('offers no change for %s', async (_, batchStatus, changes, extra) => {
      expect(await textWith(current(extra), batchStatus, changes)).not.toContain('Extend or change')
    })

    it('keeps the open form when the warehouse goes away while sending', async () => {
      http.get.mockResolvedValueOnce(overview({ accesses: [current()] }))
      http.get.mockResolvedValue(overview({ reachable: false }))
      http.post.mockRejectedValue({ response: { status: 503,
        data: { type: 'SYSTEM_ERROR', message: 'The feed warehouse cannot be reached' } } })
      const wrapper = await mountCard()
      await click(wrapper, 'Extend or change')
      const bags = () => wrapper.find<HTMLInputElement>('input[aria-label="Bags a day"]')
      await bags().setValue('7')
      await submit(wrapper)
      expect(http.get).toHaveBeenCalledTimes(2)
      expect(bags().element.value).toBe('7')

      await submit(wrapper)
      expect(http.post).toHaveBeenCalledTimes(2)
      expect(keyOf(http.post.mock.calls[1]!)).toBe(keyOf(http.post.mock.calls[0]!))
    })

    it('goes by the newest access: an older one neither blocks a request nor adds notes', async () => {
      const older = current({ changeable: false, drawable: false,
        latestChange: change({ status: 'DECLINED', decidedAt: '2026-12-28T10:00:00Z' }) })
      http.get.mockResolvedValue(overview({ accesses: [access({ id: 'a2', status: 'REJECTED' }), older] }))
      const text = (await mountCard()).text()
      expect(text).toContain('Request feed access')
      expect(text).not.toContain('Change declined')
      expect(text).not.toContain('Ends in')
    })

    it('opens the form for the access', async () => {
      http.get.mockResolvedValue(overview({ accesses: [current()] }))
      const wrapper = await mountCard()
      await click(wrapper, 'Extend or change')
      expect(wrapper.find<HTMLInputElement>('input[aria-label="Bags a day"]').element.value).toBe('5')
    })
  })
})
