import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, unref, type Ref } from 'vue'
import BatchFishTypeGrowthCard from './BatchFishTypeGrowthCard.vue'

const calls: { batchId: string; fishTypeId: string | undefined }[] = []
let lastFishTypeRef: Ref<string | undefined> | undefined
const data: Ref<unknown> = ref(undefined)

vi.mock('../../operations/api/sampleLogService', () => ({
  sampleLogService: {
    useGetGrowthByBatchFishType: (batchId: Ref<string>, fishTypeId: Ref<string | undefined>) => {
      lastFishTypeRef = fishTypeId
      calls.push({ batchId: unref(batchId), fishTypeId: unref(fishTypeId) })
      return { data, isLoading: ref(false) }
    },
  },
}))

const stubs = {
  'v-card': { template: '<div><slot /></div>' },
  'v-card-title': { template: '<div><slot /></div>' },
  'v-card-text': { template: '<div><slot /></div>' },
  'v-icon': true,
  'v-spacer': true,
  'v-divider': true,
  'v-select': { template: '<div data-testid="growth-fish-type" />', props: ['modelValue', 'items'] },
  'v-table': { template: '<table><slot /></table>' },
}

const fishTypes = [
  { id: 'rc', name: 'RC' },
  { id: 'phangus', name: 'Phangus' },
]

describe('BatchFishTypeGrowthCard', () => {
  beforeEach(() => {
    calls.length = 0
    data.value = undefined
  })

  it('asks for the growth of the viewed batch and its first fish type only', () => {
    mount(BatchFishTypeGrowthCard, { props: { batchId: 'active-batch', fishTypes }, global: { stubs } })
    expect(calls[0]).toEqual({ batchId: 'active-batch', fishTypeId: 'rc' })
    expect(calls.every(c => c.batchId === 'active-batch')).toBe(true)
  })

  it('shows latest weight, growth, sample count and one row per weighing', () => {
    data.value = {
      batchId: 'active-batch', fishTypeId: 'rc', entryCount: 3, weighingCount: 2,
      latestAverageWeight: 300, latestSampleDate: '2026-01-03', overallGrowthGramsPerDay: 62.5,
      points: [
        { date: '2026-01-01', entryCount: 2, sampleCount: 40, meanOfAverages: 150, weightedAverage: 175, growthGramsPerDay: null },
        { date: '2026-01-03', entryCount: 1, sampleCount: 20, meanOfAverages: 300, weightedAverage: 300, growthGramsPerDay: 62.5 },
      ],
    }
    const wrapper = mount(BatchFishTypeGrowthCard, { props: { batchId: 'active-batch', fishTypes }, global: { stubs } })
    expect(wrapper.get('[data-testid="growth-latest"]').text()).toBe('300.0 g')
    expect(wrapper.get('[data-testid="growth-overall"]').text()).toBe('62.5 g/day')
    expect(wrapper.get('[data-testid="growth-samples"]').text()).toContain('3')
    const rows = wrapper.findAll('[data-testid="growth-row"]')
    expect(rows).toHaveLength(2)
    expect(rows[0]?.text()).toContain('175.0')
  })

  it('says so when the batch has no samples of the fish type', () => {
    data.value = {
      batchId: 'active-batch', fishTypeId: 'rc', entryCount: 0, weighingCount: 0,
      latestAverageWeight: null, latestSampleDate: null, overallGrowthGramsPerDay: null, points: [],
    }
    const wrapper = mount(BatchFishTypeGrowthCard, { props: { batchId: 'active-batch', fishTypes }, global: { stubs } })
    expect(wrapper.find('[data-testid="growth-empty"]').exists()).toBe(true)
  })

  it('selects the first fish type when the list arrives after mount', async () => {
    const wrapper = mount(BatchFishTypeGrowthCard, { props: { batchId: 'b', fishTypes: [] }, global: { stubs } })
    await wrapper.setProps({ fishTypes })
    expect(lastFishTypeRef?.value).toBe('rc')
  })
})
