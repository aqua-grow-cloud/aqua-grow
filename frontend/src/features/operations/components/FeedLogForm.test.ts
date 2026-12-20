import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { ref } from 'vue'
import FeedLogForm from './FeedLogForm.vue'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() }))

vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http, customInstance: vi.fn() }))
vi.mock('../../batches/composables/useBatches', () => ({
  useBatches: () => ({
    batches: ref([{ id: 'b1', name: 'Batch 1', status: 'Active', fishSeeds: [] }]),
    getBatchById: () => undefined,
  }),
}))
vi.mock('../../ponds/composables/usePonds', () => ({ usePonds: () => ({ getPondById: () => undefined }) }))
vi.mock('../api/feedLogService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/feedLogService')>()
  return {
    feedLogService: {
      ...actual.feedLogService,
      useGetAll: () => ({
        data: ref([{ id: 'log-1', batchId: 'b1', date: '2026-12-19', time: '09:00', feedType: 'Local Feed', amount: 40 }]),
      }),
    },
  }
})
vi.mock('../../inventory/api/feedStockService', () => ({
  feedStockService: { useGetAll: () => ({ data: ref([{ feedType: 'Local Feed' }]) }) },
}))
vi.mock('../../settings/api/fishTypeService', () => ({ fishTypeService: { useGetAll: () => ({ data: ref([]) }) } }))

const overview = (changes: object = {}) => ({
  data: {
    configured: true, reachable: true, companyStatus: 'ACTIVE', enrolled: true, switchedOn: true,
    availability: [{ feedType: 'Grower 3mm', availableKg: 500 }], accesses: [], ...changes,
  },
})
const notEnrolled = overview({ configured: false, enrolled: false, switchedOn: false, availability: [] })
const refusal = (message: string) => ({ response: { status: 400, data: { type: 'BUSINESS_ERROR', message } } })
const lost = new Error('Network Error')

async function mountForm() {
  const wrapper = mount(FeedLogForm, {
    global: { plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]], stubs: vuetifyStubs },
  })
  await flushPromises()
  return wrapper
}
type Form = Awaited<ReturnType<typeof mountForm>>

const items = (wrapper: Form) => wrapper.find('input[aria-label="Feed Type"]').attributes('data-items')
const amount = (wrapper: Form, value: string) => wrapper.find('input[aria-label="Amount (kg)"]').setValue(value)
const submit = async (wrapper: Form) => {
  await wrapper.find('form').trigger('submit')
  await flushPromises()
}
const click = async (wrapper: Form, text: string) => {
  await wrapper.findAll('button').find((b) => b.text() === text)!.trigger('click')
  await flushPromises()
}
const keyOf = (call: unknown[], config = 2) =>
  (call[config] as { headers: Record<string, string> }).headers['Idempotency-Key']

describe('FeedLogForm', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    http.get.mockResolvedValue(overview())
    http.post.mockResolvedValue({ data: {} })
  })

  it('offers the warehouse feed types once switched on', async () => {
    const wrapper = await mountForm()
    expect(items(wrapper)).toBe('["Grower 3mm"]')
  })

  it.each([
    ['not enrolled', () => http.get.mockResolvedValue(notEnrolled)],
    ['enrolled only', () => http.get.mockResolvedValue(overview({ companyStatus: 'ENROLLED', switchedOn: false }))],
    ['unanswered', () => http.get.mockRejectedValue(lost)],
  ])('keeps the local feed types when feed access is %s', async (_, arrange) => {
    arrange()
    const wrapper = await mountForm()
    expect(items(wrapper)).toBe('["Local Feed"]')
    expect(wrapper.find('[role="alert"]').text()).toContain('Batch total')
    expect(wrapper.findAll('[role="alert"]')).toHaveLength(1)
  })

  it('says when the warehouse cannot be reached', async () => {
    http.get.mockResolvedValue(overview({ reachable: false, availability: [] }))
    const wrapper = await mountForm()
    expect(wrapper.text()).toContain('The feed warehouse cannot be reached')
  })

  it('shows the refusal message and takes a new key for the next submit', async () => {
    http.post.mockRejectedValueOnce(refusal('The daily maximum of 120 kg would be exceeded'))
    const wrapper = await mountForm()
    await amount(wrapper, '80')
    await submit(wrapper)
    expect(wrapper.text()).toContain('The daily maximum of 120 kg would be exceeded')

    await submit(wrapper)
    expect(http.post).toHaveBeenCalledTimes(2)
    expect(keyOf(http.post.mock.calls[1]!)).not.toBe(keyOf(http.post.mock.calls[0]!))
    expect(wrapper.text()).not.toContain('daily maximum')
  })

  it('sends a double submit under one key with one body', async () => {
    let answer: (value: unknown) => void = () => {}
    http.post.mockReturnValue(new Promise((resolve) => { answer = resolve }))
    const wrapper = await mountForm()
    await amount(wrapper, '80')
    await submit(wrapper)
    await submit(wrapper)
    answer({ data: {} })
    await flushPromises()

    const [first, second] = http.post.mock.calls as [unknown[], unknown[]]
    expect(first[0]).toBe('/api/feed-logs')
    expect(first[1]).toMatchObject({ batchId: 'b1', feedType: 'Grower 3mm', amount: 80 })
    expect(second[1]).toEqual(first[1])
    expect(keyOf(first)).toBeTruthy()
    expect(keyOf(second)).toBe(keyOf(first))
  })

  it('retries an unanswered submit under its key, and a changed one under a new key', async () => {
    http.post.mockRejectedValue(lost)
    const wrapper = await mountForm()
    await amount(wrapper, '80')
    await submit(wrapper)
    await submit(wrapper)
    await amount(wrapper, '40')
    await submit(wrapper)

    const [first, second, third] = http.post.mock.calls.map((call) => keyOf(call))
    expect(second).toBe(first)
    expect(third).not.toBe(first)
  })

  it('keeps the key when the api says the same request may still get through', async () => {
    http.post.mockRejectedValue({
      response: { status: 400, data: { type: 'BUSINESS_ERROR', code: 'RETRYABLE', message: 'Not now' } },
    })
    const wrapper = await mountForm()
    await amount(wrapper, '80')
    await submit(wrapper)
    await submit(wrapper)

    expect(wrapper.text()).toContain('Not now')
    expect(keyOf(http.post.mock.calls[1]!)).toBe(keyOf(http.post.mock.calls[0]!))
  })

  it('edits under a key, showing a refusal in the dialog', async () => {
    http.put.mockRejectedValueOnce(refusal('This access was revoked')).mockResolvedValue({ data: {} })
    const wrapper = await mountForm()
    await wrapper.find('button[icon="mdi-pencil"]').trigger('click')
    await click(wrapper, 'Save')
    expect(wrapper.text()).toContain('This access was revoked')
    await click(wrapper, 'Save')

    expect(http.put.mock.calls[0]![0]).toBe('/api/feed-logs/log-1')
    expect(keyOf(http.put.mock.calls[0]!)).toBeTruthy()
    expect(keyOf(http.put.mock.calls[1]!)).not.toBe(keyOf(http.put.mock.calls[0]!))
  })

  it('deletes under a key that an unanswered retry reuses', async () => {
    http.delete.mockRejectedValueOnce(lost).mockResolvedValue({ data: {} })
    const wrapper = await mountForm()
    await wrapper.find('button[icon="mdi-delete"]').trigger('click')
    await click(wrapper, 'Delete')
    await click(wrapper, 'Delete')

    const [first, second] = http.delete.mock.calls as [unknown[], unknown[]]
    expect(first[0]).toBe('/api/feed-logs/log-1')
    expect(keyOf(first, 1)).toBeTruthy()
    expect(keyOf(second, 1)).toBe(keyOf(first, 1))
  })
})
