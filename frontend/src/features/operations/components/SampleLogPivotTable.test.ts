import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref, unref, type Ref } from 'vue'
import SampleLogPivotTable from './SampleLogPivotTable.vue'
import type { DateSpeciesPivotRow } from '../api/sampleLogService'

let refsSeen: { batchId: Ref<string | undefined>; fishTypeId: Ref<string | undefined> }[] = []
const rows: Ref<DateSpeciesPivotRow[]> = ref([])

vi.mock('../../batches/composables/useBatches', () => ({
  useBatches: () => ({
    batches: ref([
      { id: 'active', name: 'Active', fishSeeds: [{ fishTypeId: 'rc' }, { fishTypeId: 'phangus' }] },
      { id: 'closed', name: 'Closed', fishSeeds: [{ fishTypeId: 'rc' }] },
    ]),
  }),
}))
vi.mock('../../settings/api/fishTypeService', () => ({
  fishTypeService: { useGetAll: () => ({ data: ref([{ id: 'rc', name: 'RC' }, { id: 'phangus', name: 'Phangus' }]) }) },
}))
vi.mock('../api/sampleLogService', () => ({
  sampleLogService: {
    useGetPivotByDate: (batchId: Ref<string | undefined>, fishTypeId: Ref<string | undefined>) => {
      refsSeen.push({ batchId, fishTypeId })
      return { data: rows, isLoading: ref(false) }
    },
  },
}))

const select = { props: ['modelValue', 'items'], emits: ['update:modelValue'], template: '<div />' }
const stubs = { 'v-card': { template: '<div><slot /></div>' }, 'v-card-title': { template: '<div><slot /></div>' },
  'v-select': select, 'v-btn': true, 'v-icon': true, 'v-chip': true, 'v-progress-circular': true }

describe('SampleLogPivotTable filters', () => {
  beforeEach(() => { refsSeen = []; rows.value = [] })

  it('asks for all samples until a batch or fish type is chosen', () => {
    mount(SampleLogPivotTable, { global: { stubs } })
    expect(unref(refsSeen[0]!.batchId)).toBeUndefined()
    expect(unref(refsSeen[0]!.fishTypeId)).toBeUndefined()
  })

  it('passes the chosen batch and fish type to the query', async () => {
    const wrapper = mount(SampleLogPivotTable, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    sel()[0]!.vm.$emit('update:modelValue', 'active')
    sel()[1]!.vm.$emit('update:modelValue', 'rc')
    await wrapper.vm.$nextTick()
    expect(refsSeen[0]!.batchId.value).toBe('active')
    expect(refsSeen[0]!.fishTypeId.value).toBe('rc')
  })

  it('offers only the fish types of the chosen batch, and clears one that is not in it', async () => {
    const wrapper = mount(SampleLogPivotTable, { global: { stubs } })
    const sel = () => wrapper.findAllComponents(select)
    expect((sel()[1]!.props('items') as { id: string }[]).map(i => i.id)).toEqual(['rc', 'phangus'])
    sel()[1]!.vm.$emit('update:modelValue', 'phangus')
    sel()[0]!.vm.$emit('update:modelValue', 'closed')
    await wrapper.vm.$nextTick()
    expect((sel()[1]!.props('items') as { id: string }[]).map(i => i.id)).toEqual(['rc'])
    expect(refsSeen[0]!.fishTypeId.value).toBeUndefined()
  })

  it('says no samples for the selection when a filter returns nothing', async () => {
    const wrapper = mount(SampleLogPivotTable, { global: { stubs } })
    wrapper.findAllComponents(select)[0]!.vm.$emit('update:modelValue', 'closed')
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('No samples for this batch and fish type.')
  })
})
