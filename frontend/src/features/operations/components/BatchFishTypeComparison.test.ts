import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, unref, type Ref } from 'vue'
import BatchFishTypeComparison from './BatchFishTypeComparison.vue'
import { batchDaysCurve, cycleDays, cycleProgressCurve, fishTypeOptionsForBatch, growthBetween, growthCurve, weighingDates } from './growthComparison'
import type { BatchFishTypeGrowth } from '../api/sampleLogService'

const requests: { batchId: string; fishTypeId: string | undefined }[][] = []
let refsSeen: { batchId: Ref<string>; fishTypeId: Ref<string | undefined> }[] = []
const results = new Map<string, BatchFishTypeGrowth>()

vi.mock('vue-echarts', () => ({ default: { name: 'VChart', props: ['option'], template: '<div data-testid="chart" />' } }))
vi.mock('../../batches/composables/useBatches', () => ({
  useBatches: () => ({
    batches: ref([
      { id: 'active', name: 'Active', stockingDate: '2026-01-01', estimatedHarvestDate: '2026-02-20', fishSeeds: [{ fishTypeId: 'rc' }, { fishTypeId: 'phangus' }, { fishTypeId: 'rc' }] },
      { id: 'nodates', name: 'No dates', stockingDate: '2026-01-01', fishSeeds: [{ fishTypeId: 'rc' }] },
      { id: 'nostock', name: 'No stocking', fishSeeds: [{ fishTypeId: 'rc' }] },
      { id: 'closed', name: 'Closed', stockingDate: '2026-01-01', estimatedHarvestDate: '2026-07-20', fishSeeds: [{ fishTypeId: 'rc' }] },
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
  'v-card': { template: '<div><slot /></div>' }, 'v-select': select, 'v-chip': { template: '<div><slot /></div>' }, 'v-btn-toggle': { template: '<div><slot /></div>' }, 'v-btn': { template: '<button><slot /></button>' }, 'v-alert': { template: '<div><slot /></div>' }, VChart: true,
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

describe('cycle progress', () => {
  const pt = (date: string, w: number) => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null })
  const g = (...points: ReturnType<typeof pt>[]): BatchFishTypeGrowth => ({ ...growth('b', 0), points })

  it('puts a sample at day 10 of a 50-day cycle and day 40 of a 200-day cycle at the same 20%', () => {
    const a = cycleProgressCurve(g(pt('2026-01-11', 100)), { stockingDate: '2026-01-01', estimatedHarvestDate: '2026-02-20' })
    const b = cycleProgressCurve(g(pt('2026-02-10', 100)), { stockingDate: '2026-01-01', estimatedHarvestDate: '2026-07-20' })
    expect(a).toEqual([[20, 100]])
    expect(b).toEqual([[20, 100]])
  })

  it('has no curve without a usable cycle length, and drops weighings before stocking', () => {
    expect(cycleDays({ stockingDate: '2026-01-01' })).toBeNull()
    expect(cycleDays({ stockingDate: '2026-02-01', estimatedHarvestDate: '2026-01-01' })).toBeNull()
    expect(cycleProgressCurve(g(pt('2026-01-11', 100)), { stockingDate: '2026-01-01' })).toEqual([])
    const early = cycleProgressCurve(g(pt('2025-12-25', 50), pt('2026-01-11', 100)), { stockingDate: '2026-01-01', estimatedHarvestDate: '2026-02-20' })
    expect(early).toEqual([[20, 100]])
  })
})

describe('batchDaysCurve', () => {
  const g = (date: string, w: number): BatchFishTypeGrowth => ({ ...growth('b', w), points: [{ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null }] })

  it('counts days from the stocking date, so batches stocked at different times share an axis', () => {
    expect(batchDaysCurve(g('2026-01-11', 100), { stockingDate: '2026-01-01' })).toEqual([[10, 100]])
    expect(batchDaysCurve(g('2026-03-11', 100), { stockingDate: '2026-03-01' })).toEqual([[10, 100]])
  })

  it('is empty without a stocking date and drops weighings before stocking', () => {
    expect(batchDaysCurve(g('2026-01-11', 100), {})).toEqual([])
    expect(batchDaysCurve(g('2025-12-25', 100), { stockingDate: '2026-01-01' })).toEqual([])
  })
})

describe('growthBetween', () => {
  const g = (...pts: [string, number][]): BatchFishTypeGrowth => ({
    ...growth('x', 0),
    points: pts.map(([date, w]) => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null })),
  })

  it('lists distinct weighing dates oldest first', () => {
    expect(weighingDates(g(['2026-02-01', 5], ['2026-01-01', 1]))).toEqual(['2026-01-01', '2026-02-01'])
    expect(weighingDates(undefined)).toEqual([])
  })

  it('gives grams, percent and g/day between two weighings in either order', () => {
    const data = g(['2026-01-01', 100], ['2026-01-11', 150])
    const expected = { grams: 50, percent: 50, days: 10, gramsPerDay: 5 }
    expect(growthBetween(data, '2026-01-01', '2026-01-11')).toEqual(expected)
    expect(growthBetween(data, '2026-01-11', '2026-01-01')).toEqual(expected)
  })

  it('reports a loss as negative and is null for an unknown date or a zero start weight', () => {
    expect(growthBetween(g(['2026-01-01', 200], ['2026-01-03', 180]), '2026-01-01', '2026-01-03')?.grams).toBe(-20)
    expect(growthBetween(g(['2026-01-01', 200]), '2026-01-01', '2026-02-01')).toBeNull()
    expect(growthBetween(g(['2026-01-01', 0], ['2026-01-02', 5]), '2026-01-01', '2026-01-02')?.percent).toBeNull()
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

  it('plots both sides by % of their own cycle when that mode is chosen', async () => {
    const at = (date: string, w: number): BatchFishTypeGrowth => ({ ...growth('x', w), points: [{ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null }] })
    results.set('active|rc', at('2026-01-11', 100)) // day 10 of 50
    results.set('closed|rc', at('2026-02-10', 300)) // day 40 of 200
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'closed'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    ;(wrapper.vm as unknown as { xMode: string }).xMode = 'progress'
    await wrapper.vm.$nextTick()
    type Opt = { xAxis: { name: string }; series: { name: string; data: number[][] }[] }
    const opt = () => wrapper.findComponent({ name: 'VChart' }).props('option') as Opt
    expect(opt().xAxis.name).toContain('cycle progress')
    expect(opt().series.map(s => s.data[0]![0])).toEqual([20, 20])
    expect(opt().series.map(s => s.name.slice(0, 2))).toEqual(['A:', 'B:'])
    expect(wrapper.find('[data-testid="missing-cycle"]').exists()).toBe(false)
  })

  it('switches to days since first weighing when toggled', async () => {
    const at = (date: string, w: number): BatchFishTypeGrowth => ({ ...growth('x', w), points: [{ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null }] })
    results.set('active|rc', at('2026-01-11', 100))
    results.set('closed|rc', at('2026-02-10', 300))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'closed'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    ;(wrapper.vm as unknown as { xMode: string }).xMode = 'days'
    await wrapper.vm.$nextTick()
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }; series: { data: number[][] }[] }
    expect(opt.xAxis.name).toBe('Days since first weighing')
    expect(opt.series.map(s => s.data[0]![0])).toEqual([0, 0])
  })

  it('defaults to days since batch start, so a batch without a harvest date plots without a warning', async () => {
    const at = (date: string, w: number): BatchFishTypeGrowth => ({ ...growth('x', w), points: [{ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null }] })
    results.set('active|rc', at('2026-01-11', 100))
    results.set('nodates|rc', at('2026-02-10', 300))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'nodates'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }; series: unknown[] }
    expect(opt.xAxis.name).toBe('Days since batch start')
    expect(opt.series).toHaveLength(2)
    expect(wrapper.find('[data-testid="missing-cycle"]').exists()).toBe(false)
  })

  it('offers the % of cycle option only while every chosen batch has an estimated harvest date', async () => {
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="mode-progress"]').exists()).toBe(true)
    ;(wrapper.vm as unknown as { xMode: string }).xMode = 'progress'
    sel()[2]!.vm.$emit('update:modelValue', 'nodates')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="mode-progress"]').exists()).toBe(false)
    expect((wrapper.vm as unknown as { xMode: string }).xMode).toBe('batchDays')
  })

  it('plots days since batch start when that mode is chosen, and warns only for a missing stocking date', async () => {
    const at = (date: string, w: number): BatchFishTypeGrowth => ({ ...growth('x', w), points: [{ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null }] })
    results.set('active|rc', at('2026-01-11', 100))
    results.set('nodates|rc', at('2026-02-10', 300)) // has stockingDate 2026-01-01, no harvest date
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'nodates'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    ;(wrapper.vm as unknown as { xMode: string }).xMode = 'batchDays'
    await wrapper.vm.$nextTick()
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }; series: { data: number[][] }[] }
    expect(opt.xAxis.name).toBe('Days since batch start')
    expect(opt.series.map(s => s.data[0]![0])).toEqual([10, 40])
    expect(wrapper.find('[data-testid="missing-cycle"]').exists()).toBe(false)
  })

  it('warns about the stocking date only, in days since batch start mode', async () => {
    results.set('active|rc', growth('active', 100))
    results.set('nostock|rc', growth('nostock', 100))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'nostock'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    ;(wrapper.vm as unknown as { xMode: string }).xMode = 'batchDays'
    await wrapper.vm.$nextTick()
    const text = wrapper.get('[data-testid="missing-cycle"]').text()
    expect(text).toContain('Side B')
    expect(text).toContain('stocking date')
    expect(text).not.toContain('estimated harvest')
  })

  it('shows a growth medal between the first and latest sampling by default, and between chosen ones', async () => {
    const pts = (...p: [string, number][]): BatchFishTypeGrowth => ({
      ...growth('x', 300),
      points: p.map(([date, w]) => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null })),
    })
    results.set('active|rc', pts(['2026-01-01', 100], ['2026-01-11', 150], ['2026-01-21', 300]))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="medal-a"]').text()).toContain('+200.0 g')
    expect(wrapper.get('[data-testid="medal-a"]').text()).toContain('20 days')

    wrapper.getComponent('[data-testid="to-a"]').vm.$emit('update:modelValue', '2026-01-11')
    await wrapper.vm.$nextTick()
    const text = wrapper.get('[data-testid="medal-a"]').text()
    expect(text).toContain('+50.0 g')
    expect(text).toContain('+5.0 g/day')
    expect(wrapper.find('[data-testid="medal-b"]').exists()).toBe(false)
  })

  it('shows a hint instead of a medal when both samplings are the same', async () => {
    results.set('active|rc', growth('active', 120))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="medal-a"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="medal-hint-a"]').exists()).toBe(true)
  })
})
