import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, type Ref } from 'vue'
import BatchMonthlyFeedCard from './BatchMonthlyFeedCard.vue'
import { FishStockEventType } from '@/api/manual/types'

const logs: Ref<unknown> = ref(undefined)
const isError = ref(false)
const asked: string[] = []

vi.mock('../../operations/api/feedLogService', () => ({
  feedLogService: {
    useGetByBatch: (batchId: string) => {
      asked.push(batchId)
      return { data: logs, isLoading: ref(false), isError }
    },
  },
}))

const slot = { template: '<div><slot /></div>' }
const stubs = {
  'v-card': slot, 'v-card-title': slot, 'v-card-text': slot, 'v-chip': slot,
  'v-icon': true, 'v-divider': true, 'v-table': { template: '<table><slot /></table>' },
}
const mountCard = () => mount(BatchMonthlyFeedCard, {
  props: {
    batchId: 'b12',
    events: [{ date: '2026-11-05', fishTypeId: 't', type: FishStockEventType.HARVEST, quantityDelta: -1, batchId: 'b12', pondId: 'p' }],
    fishTypeNames: { t: 'Tilapia' },
  },
  global: { stubs },
})

describe('BatchMonthlyFeedCard', () => {
  beforeEach(() => { logs.value = undefined; isError.value = false; asked.length = 0 })

  it('shows this batch monthly feed with totals and the harvest note', () => {
    logs.value = [{ date: '2026-11-01', feedType: 'Grower', amount: 1310 }]
    const text = mountCard().text()
    expect(asked).toEqual(['b12'])
    expect(text).toContain('November 2026')
    expect(text).toContain('Tilapia harvested')
    expect(text).toContain('1,310')
  })

  it('says when there are no feed records', () => {
    logs.value = []
    expect(mountCard().text()).toContain('No feed records for this batch yet')
  })

  it('says when the records could not be loaded', () => {
    isError.value = true
    expect(mountCard().text()).toContain('Could not load feed records')
  })
})
