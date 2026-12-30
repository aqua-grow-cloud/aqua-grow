import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'

import { fakeFinance } from '@/test/fakeFinance'
import { mountPage } from '@/test/mountPage'
import { useBatches } from './farm'

const BatchNames = defineComponent(() => {
  const batches = useBatches()
  return () => h('ul', (batches.data.value ?? []).map(({ name }) => h('li', name)))
})

let finance: ReturnType<typeof fakeFinance>

afterEach(() => finance?.restore())

describe('useBatches', () => {
  it('calls a batch without a name by its stocking date, or unnamed without one', async () => {
    finance = fakeFinance({ 'GET /api/batches': () => ({ body: [
      { id: 'b1', name: '818a', stockingDate: '2026-03-05' },
      { id: 'b2', name: null, stockingDate: '2026-03-05' },
      { id: 'b3', name: '', stockingDate: '2026-04-01' },
      { id: 'b4', name: null, stockingDate: null },
    ] }) })

    const wrapper = await mountPage(BatchNames)

    expect(wrapper.findAll('li').map((item) => item.text()))
      .toEqual(['818a', '5 Mar 2026', '1 Apr 2026', 'Unnamed batch'])
    wrapper.unmount()
  })
})
