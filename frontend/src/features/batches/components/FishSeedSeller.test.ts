import { describe, it, expect, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import BatchFormDialog from './BatchFormDialog.vue'
import FishSeedDialog from './FishSeedDialog.vue'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn(async () => ({ data: [] })), post: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({
  AXIOS_INSTANCE: http,
  customInstance: vi.fn(async () => []),
}))

const global = () => ({
  plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }] as [typeof VueQueryPlugin, object]],
  stubs: vuetifyStubs,
})

type Wrapper = ReturnType<typeof mount>

const set = (wrapper: Wrapper, label: string, value: string) =>
  wrapper.find(`input[aria-label="${label}"]`).setValue(value)

const click = async (wrapper: Wrapper, text: string) => {
  await wrapper.findAll('button').find((b) => b.text() === text)!.trigger('click')
  await flushPromises()
}

describe('fish seed seller', () => {
  it('saves the seller typed in the Add Fish Seed dialog', async () => {
    const wrapper = mount(FishSeedDialog, {
      props: { modelValue: true, batches: [], ponds: [] },
      global: global(),
    })
    await set(wrapper, 'Select Batch *', 'b1')
    await set(wrapper, 'Select Pond *', 'p1')
    await set(wrapper, 'Species/Type *', 'ft1')
    await set(wrapper, 'Quantity *', '500')
    await set(wrapper, 'Seller', 'Ravi Hatchery')
    await click(wrapper, 'Add Seed')

    expect(wrapper.emitted('save')![0]).toMatchObject([{ batchId: 'b1', seed: { vendor: 'Ravi Hatchery' } }])
  })

  it('saves the seller typed when starting a batch', async () => {
    const wrapper = mount(BatchFormDialog, {
      props: { modelValue: true, batches: [], ponds: [{ id: 'p1', name: 'Pond 1', status: 'Active' }] },
      global: global(),
    })
    await set(wrapper, 'Select Pond', 'p1')
    await set(wrapper, 'Species', 'ft1')
    await set(wrapper, 'Initial Quantity', '500')
    await set(wrapper, 'Seller', 'Ravi Hatchery')
    await click(wrapper, 'Start Batch')

    expect(wrapper.emitted('save')![0]).toMatchObject([{ fishSeeds: [{ vendor: 'Ravi Hatchery' }] }])
  })
})
