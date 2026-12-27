import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import ChangeAccessDialog from './ChangeAccessDialog.vue'
import type { FeedAccess } from '../api/feedAccess'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http }))

const access = (changes: Partial<FeedAccess> = {}): FeedAccess => ({
  id: 'a1', batchId: 'b1', requestedFeedTypes: ['Starter', 'Grower'], expectedKgPerDay: 200,
  requestedFrom: '2026-11-01', requestedTo: '2027-01-02', feedTypes: ['Starter', 'Grower'], maxKgPerDay: 200,
  validFrom: '2026-11-01', validTo: '2027-01-02', status: 'APPROVED', expired: false, closing: false,
  drawable: true, changeable: true, latestChange: null, ...changes,
})

async function open(changes: Partial<FeedAccess> = {}) {
  const wrapper = mount(ChangeAccessDialog, {
    props: { modelValue: false, access: access(changes), feedTypes: ['Starter', 'Grower', 'Finisher'] },
    global: { plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]], stubs: vuetifyStubs },
  })
  await wrapper.setProps({ modelValue: true })
  return wrapper
}
type Dialog = Awaited<ReturnType<typeof open>>

const field = (wrapper: Dialog, label: string) => wrapper.find<HTMLInputElement>(`input[aria-label="${label}"]`)
const submit = async (wrapper: Dialog) => {
  await wrapper.find('form').trigger('submit')
  await flushPromises()
}
const unit = (wrapper: Dialog, name: string) =>
  wrapper.findAll('button').find((b) => b.text() === name)!.trigger('click')
const keyOf = (call: unknown[]) => (call[2] as { headers: Record<string, string> }).headers['Idempotency-Key']

describe('ChangeAccessDialog', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    http.post.mockResolvedValue({ data: {} })
  })

  it('opens in bags with the current values', async () => {
    const wrapper = await open()
    expect(field(wrapper, 'Bags a day').element.value).toBe('5')
    expect(field(wrapper, 'Last day').element.value).toBe('2027-01-02')
    expect(field(wrapper, 'Feed types').element.value).toBe('Starter,Grower')
  })

  it('shows the same amount in the other unit', async () => {
    const wrapper = await open()
    await unit(wrapper, 'Kg')
    expect(field(wrapper, 'Kg a day').element.value).toBe('200')
    await unit(wrapper, 'Bags')
    expect(field(wrapper, 'Bags a day').element.value).toBe('5')
  })

  it('sends bags as kg, and closes', async () => {
    const wrapper = await open()
    await field(wrapper, 'Bags a day').setValue('7')
    await submit(wrapper)

    expect(http.post.mock.calls[0]!.slice(0, 2)).toEqual(['/api/feed-access/a1/changes',
      { feedTypes: ['Starter', 'Grower'], maxKgPerDay: 280, validTo: '2027-01-02' }])
    expect(keyOf(http.post.mock.calls[0]!)).toBeTruthy()
    expect(wrapper.emitted('update:modelValue')).toEqual([[false]])
  })

  it('keeps a maximum that is not a whole number of bags', async () => {
    const wrapper = await open({ maxKgPerDay: 210 })
    await field(wrapper, 'Last day').setValue('2027-03-31')
    await submit(wrapper)
    expect(http.post.mock.calls[0]![1]).toEqual(
      { feedTypes: ['Starter', 'Grower'], maxKgPerDay: 210, validTo: '2027-03-31' })
  })

  it('adds feed types and never removes a current one', async () => {
    const wrapper = await open()
    await field(wrapper, 'Feed types').setValue('Finisher')
    expect(field(wrapper, 'Feed types').element.value).toBe('Starter,Grower,Finisher')
    await submit(wrapper)
    expect(http.post.mock.calls[0]![1]).toMatchObject({ feedTypes: ['Starter', 'Grower', 'Finisher'] })
  })

  it.each([
    ['nothing changed', async () => {}, 'Change at least one value'],
    ['a current feed type in other letters', (w: Dialog) => field(w, 'Feed types').setValue('grower'), 'Change at least one value'],
    ['a lower maximum', (w: Dialog) => field(w, 'Bags a day').setValue('4'), 'cannot be less than 5 bags'],
    ['no maximum', (w: Dialog) => field(w, 'Bags a day').setValue(''), 'cannot be less than 5 bags'],
    ['an earlier end', (w: Dialog) => field(w, 'Last day').setValue('2027-01-01'), 'cannot be before 2 Jan 2027'],
    ['no end', (w: Dialog) => field(w, 'Last day').setValue(''), 'cannot be before 2 Jan 2027'],
  ])('sends nothing with %s', async (_, change, message) => {
    const wrapper = await open()
    await change(wrapper)
    await submit(wrapper)
    expect(wrapper.text()).toContain(message)
    expect(http.post).not.toHaveBeenCalled()
  })

  it('says that it replaces a waiting change', async () => {
    const waiting = { id: 'c1', accessId: 'a1', askedFeedTypes: ['Starter', 'Grower'], askedMaxKgPerDay: 280,
      askedValidTo: '2027-03-31', status: 'PENDING' as const, createdAt: '2026-12-27T08:00:00Z', decidedAt: null }
    expect((await open({ latestChange: waiting })).text()).toContain('Sending this replaces the change that is waiting.')
    expect((await open()).text()).not.toContain('replaces')
  })

  it('sends a double submit under one key', async () => {
    let answer: (value: unknown) => void = () => {}
    http.post.mockReturnValue(new Promise((resolve) => { answer = resolve }))
    const wrapper = await open()
    await field(wrapper, 'Bags a day').setValue('7')
    await submit(wrapper)
    await submit(wrapper)
    answer({ data: {} })
    await flushPromises()
    expect(new Set(http.post.mock.calls.map(keyOf)).size).toBe(1)
  })

  it('keeps the form and the key when the warehouse cannot be reached', async () => {
    http.post.mockRejectedValueOnce({ response: { status: 503,
      data: { type: 'SYSTEM_ERROR', message: 'The feed warehouse cannot be reached' } } })
    const wrapper = await open()
    await field(wrapper, 'Bags a day').setValue('7')
    await submit(wrapper)
    expect(wrapper.text()).toContain('The feed warehouse cannot be reached')
    expect(field(wrapper, 'Bags a day').element.value).toBe('7')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()

    await submit(wrapper)
    expect(keyOf(http.post.mock.calls[1]!)).toBe(keyOf(http.post.mock.calls[0]!))
  })

  it('says so when there is no answer at all', async () => {
    http.post.mockRejectedValueOnce(new Error('Network Error'))
    const wrapper = await open()
    await field(wrapper, 'Bags a day').setValue('7')
    await submit(wrapper)
    expect(wrapper.text()).toContain('could not be sent')
  })

  it('shows a refusal', async () => {
    http.post.mockRejectedValueOnce({ response: { status: 400,
      data: { type: 'BUSINESS_ERROR', message: 'This access has ended. Request feed access again' } } })
    const wrapper = await open()
    await field(wrapper, 'Bags a day').setValue('7')
    await submit(wrapper)
    expect(wrapper.text()).toContain('This access has ended. Request feed access again')
  })
})
