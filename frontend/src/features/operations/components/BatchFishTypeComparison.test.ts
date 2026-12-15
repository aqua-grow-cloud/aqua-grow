import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, unref, type Ref } from 'vue'
import BatchFishTypeComparison from './BatchFishTypeComparison.vue'
import { fishTypeOptionsForBatch, growthCurve } from './growthComparison'
import type { BatchFishTypeGrowth } from '../api/sampleLogService'

const requests: { batchId: string; fishTypeId: string | undefined }[][] = []
let refsSeen: { batchId: Ref<string>; fishTypeId: Ref<string | undefined> }[] = []
const results = new Map<string, BatchFishTypeGrowth>()

vi.mock('vue-echarts', () => ({ default: { name: 'VChart', template: '<div data-testid="chart" />' } }))
vi.mock('../../batches/composables/useBatches', () => ({
  useBatches: () => ({
    batches: ref([
      { id: 'active', name: 'Active', fishSeeds: [{ fishTypeId: 'rc' }, { fishTypeId: 'phangus' }, { fishTypeId: 'rc' }] },
      { id: 'closed', name: 'Closed', fishSeeds: [{ fishTypeId: 'rc' }] },
    ]),
  }),
}))
vi.mock('../../settings/api/fishTypeService', () => ({
  fishTypeService: { useGetAll: () => ({ data: ref([{ id: 'rc', name: 'RC' }, { id: 'phangus', name: 'Phangus' }]) }) },
}))
vi.mock('../api/sampleLogService', () => ({
  sampleLogService: {
    useGetGrowthByBatchFishType: (batchId: Ref<string>, fishTypeId: Ref<string | undefined>) => {
      refsSeen.push({ batchId, fishTypeId })
      return { data: { get value() { return results.get(`${unref(batchId)}|${unref(fishTypeId)}`) } } }
    },
  },
}))

const select = {
  props: ['modelValue', 'items'],
  emits: ['update:modelValue'],
  template: '<div />',
}
const stubs = {
  'v-row': { template: '<div><slot /></div>' }, 'v-col': { template: '<div><slot /></div>' },
  'v-card': { template: '<div><slot /></div>' }, 'v-select': select, VChart: true,
}

function growth(batchId: string, latest: number, entries = 2): BatchFishTypeGrowth {
  return {
    batchId, fishTypeId: 'rc', entryCount: entries, weighingCount: 1, latestAverageWeight: latest,
    latestSampleDate: '2026-01-01', overallGrowthGramsPerDay: null,
    points: entries ? [{ date: '2026-01-01', entryCount: entries, sampleCount: 10, meanOfAverages: latest, weightedAverage: latest, growthGramsPerDay: null }] : [],
  }
}

describe('growthComparison helpers', () => {
  it('lists each fish type of a batch once with its name', () => {
    const opts = fishTypeOptionsForBatch({ fishSeeds: [{ fishTypeId: 'rc' }, { fishTypeId: 'rc' }, { fishTypeId: 'x' }] }, { rc: 'RC' })
    expect(opts).toEqual([{ id: 'rc', name: 'RC' }, { id: 'x', name: 'x' }])
    expect(fishTypeOptionsForBatch(undefined, {})).toEqual([])
  })

  it('builds a curve in days since the first weighing', () => {
    const g = growth('b', 100)
    g.points = [
      { ...g.points[0]!, date: '2026-01-01', weightedAverage: 100 },
      { ...g.points[0]!, date: '2026-01-11', weightedAverage: 150.456 },
    ]
    expect(growthCurve(g)).toEqual([[0, 100], [10, 150.46]])
    expect(growthCurve(undefined)).toEqual([])
    g.points = [g.points[1]!, g.points[0]!]
    expect(growthCurve(g)[0]).toEqual([0, 100])
  })
})

describe('BatchFishTypeComparison', () => {
  beforeEach(() => { requests.length = 0; refsSeen = []; results.clear() })

  it('queries each side with its own batch and fish type, never mixing them', async () => {
    results.set('active|rc', growth('active', 120))
    results.set('closed|rc', growth('closed', 900))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const selects = wrapper.findAllComponents(select)
    // order: batch A, fish type A, batch B, fish type B
    selects[0]!.vm.$emit('update:modelValue', 'active')
    selects[1]!.vm.$emit('update:modelValue', 'rc')
    selects[2]!.vm.$emit('update:modelValue', 'closed')
    selects[3]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()

    expect(refsSeen).toHaveLength(2)
    expect([refsSeen[0]!.batchId.value, refsSeen[0]!.fishTypeId.value]).toEqual(['active', 'rc'])
    expect([refsSeen[1]!.batchId.value, refsSeen[1]!.fishTypeId.value]).toEqual(['closed', 'rc'])
    expect(wrapper.get('[data-testid="summary-a"]').text()).toContain('120.0 g')
    expect(wrapper.get('[data-testid="summary-b"]').text()).toContain('900.0 g')
    expect(wrapper.get('[data-testid="summary-a"]').text()).not.toContain('900.0')
  })

  it('shows a prompt until both batch and fish type are chosen, and offers only the batch fish types', async () => {
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    expect(wrapper.find('[data-testid="pending-a"]').exists()).toBe(true)
    const selects = wrapper.findAllComponents(select)
    selects[0]!.vm.$emit('update:modelValue', 'closed')
    await wrapper.vm.$nextTick()
    const fishItems = wrapper.findAllComponents(select)[1]!.props('items') as { id: string }[]
    expect(fishItems.map(i => i.id)).toEqual(['rc'])
  })

  it('clears a side\'s fish type when its batch changes and leaves the other side alone', async () => {
    results.set('active|rc', growth('active', 120))
    results.set('closed|rc', growth('closed', 900))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active')
    sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'closed')
    sel()[3]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    sel()[0]!.vm.$emit('update:modelValue', 'closed')
    await wrapper.vm.$nextTick()
    expect(refsSeen[0]!.fishTypeId.value).toBeUndefined()
    expect(wrapper.find('[data-testid="pending-a"]').exists()).toBe(true)
    expect([refsSeen[1]!.batchId.value, refsSeen[1]!.fishTypeId.value]).toEqual(['closed', 'rc'])
    expect(wrapper.get('[data-testid="summary-b"]').text()).toContain('900.0 g')
  })

  it('says so when a side has no samples', async () => {
    results.set('active|rc', growth('active', 0, 0))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const selects = wrapper.findAllComponents(select)
    selects[0]!.vm.$emit('update:modelValue', 'active')
    selects[1]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="empty-a"]').exists()).toBe(true)
  })
})
