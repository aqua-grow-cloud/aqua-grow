import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, unref, type Ref } from 'vue'
import BatchFishTypeComparison from './BatchFishTypeComparison.vue'
import { batchDaysCurve, cycleDays, cycleProgressCurve, fishTypeOptionsForBatch, curveDates, formatSampleDate, growthCurve, growthSteps } from './growthComparison'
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
  'v-card': { template: '<div><slot /></div>' }, 'v-select': select, 'v-btn-toggle': { template: '<div><slot /></div>' }, 'v-btn': { template: '<button><slot /></button>' }, 'v-alert': { template: '<div><slot /></div>' }, VChart: true,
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

describe('curveDates', () => {
  const data = (...dates: string[]): BatchFishTypeGrowth => ({
    ...growth('x', 0),
    points: dates.map(date => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: 1, weightedAverage: 1, growthGramsPerDay: null })),
  })
  const batch = { stockingDate: '2026-01-01', estimatedHarvestDate: '2026-02-20' }

  it('labels each curve point with its date, in every mode', () => {
    const g = data('2026-01-21', '2025-12-25', '2026-01-11')
    expect(curveDates(g, batch, 'days')).toEqual(['2025-12-25', '2026-01-11', '2026-01-21'])
    expect(curveDates(g, batch, 'days')).toHaveLength(growthCurve(g).length)
    // weighings before stocking are dropped from the curve and from the labels alike
    expect(curveDates(g, batch, 'batchDays')).toEqual(['2026-01-11', '2026-01-21'])
    expect(curveDates(g, batch, 'batchDays')).toHaveLength(batchDaysCurve(g, batch).length)
    expect(curveDates(g, batch, 'progress')).toHaveLength(cycleProgressCurve(g, batch).length)
  })

  it('is empty when the mode cannot place the batch', () => {
    const g = data('2026-01-11')
    expect(curveDates(g, {}, 'batchDays')).toEqual([])
    expect(curveDates(g, { stockingDate: '2026-01-01' }, 'progress')).toEqual([])
  })

  it('formats dates in UTC, with the year only when asked', () => {
    expect(formatSampleDate('2026-09-02', false)).toBe('02 Sep')
    expect(formatSampleDate('2026-09-02', true)).toBe('02 Sep 26')
  })
})

describe('growthSteps', () => {
  it('gives grams gained since the previous point, null for the first', () => {
    expect(growthSteps([[0, 100], [10, 150], [20, 140]])).toEqual([null, 50, -10])
    expect(growthSteps([])).toEqual([])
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
    type Opt = { xAxis: { name: string }[]; series: { name: string; data: { value: number[] }[] }[] }
    const opt = () => wrapper.findComponent({ name: 'VChart' }).props('option') as Opt
    expect(opt().xAxis[0]!.name).toContain('cycle progress')
    expect(opt().series.map(s => s.data[0]!.value[0])).toEqual([20, 20])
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
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }[]; series: { data: { value: number[] }[] }[] }
    expect(opt.xAxis[0]!.name).toBe('Days since first weighing')
    expect(opt.series.map(s => s.data[0]!.value[0])).toEqual([0, 0])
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
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }[]; series: unknown[] }
    expect(opt.xAxis[0]!.name).toBe('Days since batch start')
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
    const opt = wrapper.findComponent({ name: 'VChart' }).props('option') as { xAxis: { name: string }[]; series: { data: { value: number[] }[] }[] }
    expect(opt.xAxis[0]!.name).toBe('Days since batch start')
    expect(opt.series.map(s => s.data[0]!.value[0])).toEqual([10, 40])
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

  it('puts a medal on every sample point after the first, red for a loss', async () => {
    const pts = (...p: [string, number][]): BatchFishTypeGrowth => ({
      ...growth('x', 300),
      points: p.map(([date, w]) => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null })),
    })
    results.set('active|rc', pts(['2026-01-01', 100], ['2026-01-11', 150], ['2026-01-21', 140]))
    results.set('closed|rc', pts(['2026-01-01', 10], ['2026-01-11', 40]))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'closed'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    type Label = { show: boolean; formatter: string; position: string; color: string }
    type Opt = { series: { data: { value: number[]; label?: Label }[] }[] }
    const { series } = wrapper.findComponent({ name: 'VChart' }).props('option') as Opt

    const a = series[0]!.data
    expect(a[0]!.label).toBeUndefined()
    expect(a.slice(1).map(d => d.label!.formatter)).toEqual(['+50.0 g', '-10.0 g'])
    expect(a[1]!.label!.position).toBe('top')
    expect(a[2]!.label!.color).not.toBe(a[1]!.label!.color)

    const b = series[1]!.data
    expect(b[0]!.label).toBeUndefined()
    expect(b[1]!.label!.formatter).toBe('+30.0 g')
    expect(b[1]!.label!.position).toBe('bottom')
  })

  it('puts a tick and a date label at every sample, one axis row per plotted side', async () => {
    const pts = (...p: [string, number][]): BatchFishTypeGrowth => ({
      ...growth('x', 300),
      points: p.map(([date, w]) => ({ date, entryCount: 1, sampleCount: 10, meanOfAverages: w, weightedAverage: w, growthGramsPerDay: null })),
    })
    results.set('active|rc', pts(['2026-01-01', 100], ['2026-01-11', 150], ['2026-01-21', 300]))
    results.set('closed|rc', pts(['2026-01-06', 10], ['2026-02-10', 40]))
    const wrapper = mount(BatchFishTypeComparison, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active'); sel()[1]!.vm.$emit('update:modelValue', 'rc')
    sel()[2]!.vm.$emit('update:modelValue', 'closed'); sel()[3]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    type Axis = { min: number; max: number; offset: number; axisTick: { customValues: number[] }; axisLabel: { customValues: number[]; formatter: (v: number) => string } }
    type Opt = { xAxis: Axis[]; series: { xAxisIndex: number; data: { value: number[] }[] }[] }
    const { xAxis, series } = wrapper.findComponent({ name: 'VChart' }).props('option') as Opt

    expect(xAxis).toHaveLength(2)
    // days since batch start: active = 0, 10, 20; closed (stocked 01-01) = 5, 40
    expect(xAxis[0]!.axisTick.customValues).toEqual([0, 10, 20])
    expect(xAxis[0]!.axisLabel.customValues).toEqual([0, 10, 20])
    expect([0, 10, 20].map(xAxis[0]!.axisLabel.formatter)).toEqual(['01 Jan', '11 Jan', '21 Jan'])
    expect(xAxis[1]!.axisTick.customValues).toEqual([5, 40])
    expect([5, 40].map(xAxis[1]!.axisLabel.formatter)).toEqual(['06 Jan', '10 Feb'])
    // both rows share one range so the sides stay aligned, and the second row sits below the first
    expect(xAxis[1]!.min).toBe(xAxis[0]!.min)
    expect(xAxis[1]!.max).toBe(xAxis[0]!.max)
    expect(xAxis[0]!.max).toBeGreaterThanOrEqual(40)
    expect(xAxis[1]!.offset).toBeGreaterThan(xAxis[0]!.offset)
    expect(series.map(x => x.xAxisIndex)).toEqual([0, 1])
  })
})
