import { describe, it, expect, vi } from 'vitest'
import { shallowMount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { ref } from 'vue'
import { useRoute, type RouteLocationNormalizedLoaded } from 'vue-router'
import BatchDetailPage from './BatchDetailPage.vue'
import FeedAccessCard from './components/FeedAccessCard.vue'

vi.mock('@/features/batches/composables/useBatches', () => ({
  useBatches: () => ({
    batches: ref([{ id: 'b1', name: 'Batch 1', status: 'Active', fishSeeds: [] }]),
    isLoading: ref(false),
    logMortality: vi.fn(),
  }),
}))
vi.mock('@/api/manual/hooks', () => ({ useGetFishStockEventsByBatch: () => ({ data: ref([]), isLoading: ref(false) }) }))
vi.mock('../settings/api/fishTypeService', () => ({ fishTypeService: { useGetAll: () => ({ data: ref([]) }) } }))

describe('BatchDetailPage', () => {
  it('carries the feed access card for its batch', () => {
    setActivePinia(createPinia())
    vi.mocked(useRoute).mockReturnValue({ params: { id: 'b1' } } as unknown as RouteLocationNormalizedLoaded)
    const wrapper = shallowMount(BatchDetailPage, {
      global: { stubs: { 'v-container': { template: '<div><slot /></div>' } } },
    })
    expect(wrapper.findComponent(FeedAccessCard).props()).toEqual({ batchId: 'b1', batchStatus: 'Active' })
  })
})
