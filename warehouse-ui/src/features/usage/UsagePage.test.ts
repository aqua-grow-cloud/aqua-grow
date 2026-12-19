import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { StockItem, UsageRow } from '@/api/types'
import { fakeWarehouse } from '@/test/fakeWarehouse'
import { find, last, mountPage } from '@/test/mountPage'
import UsagePage from './UsagePage.vue'

const ROWS: UsageRow[] = [
  { companyId: 'c1', companyName: 'Green Ponds', batchId: 'b1', batchName: 'Tilapia Jan', month: '2026-11',
    feedType: 'Grower 3mm', netKg: 120 },
  { companyId: 'c1', companyName: 'Green Ponds', batchId: 'b2', batchName: 'Catfish Feb', month: '2026-12',
    feedType: 'Grower 3mm', netKg: 80 },
]

const STOCK: StockItem[] = [
  { id: 's1', feedType: 'Grower 3mm', onHandKg: 500, sellingPrice: 1.5, threshold: 100 },
  { id: 's2', feedType: 'Starter 1mm', onHandKg: 50, sellingPrice: null, threshold: null },
]

let wrapper: VueWrapper | undefined
let warehouse: ReturnType<typeof fakeWarehouse>

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(2026, 11, 19))
  warehouse = fakeWarehouse({
    'GET /api/operator/usage': () => ({ body: ROWS }),
    'GET /api/operator/stock': () => ({ body: STOCK }),
  })
})

afterEach(() => {
  wrapper?.unmount()
  warehouse.restore()
  vi.useRealTimers()
})

describe('UsagePage', () => {
  it('asks for the twelve months up to this one', async () => {
    wrapper = await mountPage(UsagePage)

    expect(warehouse.to('GET', '/api/operator/usage')[0]!.params).toEqual({ from: '2026-01', to: '2026-12' })
  })

  it('shows companies down and their totals, with batches hidden until the company is opened', async () => {
    wrapper = await mountPage(UsagePage)

    const company = find('[data-test="company-c1"]')!
    expect(company.textContent).toContain('Green Ponds')
    expect(company.textContent).toContain('200')
    expect(find('[data-test="batch-b1"]')).toBeNull()

    company.click()
    await flushPromises()

    expect(find('[data-test="batch-b1"]')!.textContent).toContain('Tilapia Jan')
    expect(find('[data-test="batch-b2"]')!.textContent).toContain('Catfish Feb')
    expect(find('[data-test="grand-total"]')!.textContent).toContain('200')
  })

  it('filters by feed type', async () => {
    wrapper = await mountPage(UsagePage)

    const select = wrapper.findComponent({ name: 'VSelect' })
    expect(select.props('items')).toEqual([
      { title: 'All feed types', value: null },
      { title: 'Grower 3mm', value: 'Grower 3mm' },
      { title: 'Starter 1mm', value: 'Starter 1mm' },
    ])
    select.vm.$emit('update:modelValue', 'Starter 1mm')
    await flushPromises()

    expect(last(warehouse.to('GET', '/api/operator/usage')).params)
      .toEqual({ from: '2026-01', to: '2026-12', feedType: 'Starter 1mm' })
  })

  it('heads the months with their names, this one as "to date", and the year once', async () => {
    wrapper = await mountPage(UsagePage)

    const headers = [...document.body.querySelectorAll('thead th')].map((th) => th.textContent!.trim())
    expect(headers[0]).toBe('Company')
    expect(headers[1]).toBe('Jan')
    expect(headers[12]).toBe('Dec to date')
    expect(headers[13]).toBe('Total')
    expect(find('[data-test="unit"]')!.textContent).toContain('kg, 2026')
  })

  it('sends nothing and says why when From is after To', async () => {
    wrapper = await mountPage(UsagePage)
    const before = warehouse.to('GET', '/api/operator/usage').length

    const from = wrapper.findAllComponents({ name: 'VTextField' }).find((field) => field.props('label') === 'From')
    from!.vm.$emit('update:modelValue', '2027-03')
    await flushPromises()

    expect(warehouse.to('GET', '/api/operator/usage')).toHaveLength(before)
    expect(document.body.textContent).toContain('From must not be after To')
    expect(document.body.textContent).not.toContain('No feed issued')
  })
})
