import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import FeedStockAlertsWidget from './FeedStockAlertsWidget.vue'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http }))
async function mountWidget(changes: object) {
  http.get.mockResolvedValue({
    data: {
      enrolled: true, switchedOn: true, reachable: true,
      availability: [{ feedType: 'Grower 3mm', availableKg: 500 }], accesses: [], ...changes,
    },
  })
  const wrapper = mount(FeedStockAlertsWidget, {
    global: { plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]], stubs: vuetifyStubs },
  })
  await flushPromises()
  return wrapper.text()
}

describe('FeedStockAlertsWidget', () => {
  beforeEach(() => vi.resetAllMocks())

  it('shows what the warehouse has once switched on', async () => {
    const text = await mountWidget({})
    expect(text).toContain('Grower 3mm')
    expect(text).toContain('500 kg')
  })

  it('says when the warehouse cannot be reached', async () => {
    const text = await mountWidget({ reachable: false, availability: [] })
    expect(text).toContain('The feed warehouse cannot be reached')
  })
})
