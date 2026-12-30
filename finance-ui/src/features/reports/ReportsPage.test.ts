import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { expense } from '@/test/expenses'
import { fakeFinance, type Handler, NO_ANSWER } from '@/test/fakeFinance'
import { click, find, last, mountPage, routerAt } from '@/test/mountPage'
import ReportsPage from './ReportsPage.vue'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

async function open(entries: Handler) {
  finance = fakeFinance({ 'GET /api/expenses/entries': entries })
  wrapper = await mountPage(ReportsPage, [await routerAt('/reports')])
}

/** The requests for the months; the balance per batch asks for everything, without days. */
const asked = () => finance.to('GET', '/api/expenses/entries').filter(({ params }) => params.from !== undefined)

const month = (label: string) => wrapper.findAllComponents({ name: 'VTextField' })
  .find((field) => field.props('label') === label)!

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('ReportsPage', () => {
  it('adds up the last twelve months by batch, and opens a batch into its types', async () => {
    await open(() => ({ body: [
      expense('1', { batchId: 'b1', batchName: '818a' }), expense('2', { amount: 500, type: 'POWER' }),
    ] }))

    expect(asked()[0]!.params).toEqual({ from: '2026-01-01', to: '2026-12-31' })
    expect(find('[data-test="grand-total"]')!.textContent).toContain('₹60,000')
    expect(document.body.textContent).not.toContain('Power')
    await click('[data-test="group-Whole farm"]')
    expect(document.body.textContent).toContain('Power')
  })

  it('has the balance per batch under the months', async () => {
    await open(() => ({ body: [] }))
    expect(document.body.textContent).toContain('Balance per batch')
  })

  it('asks nothing for months the wrong way round, and says why', async () => {
    await open(() => ({ body: [] }))
    month('To').vm.$emit('update:modelValue', '2025-01')
    await flushPromises()

    expect(document.body.textContent).toContain('From must not be after To')
    expect(asked()).toHaveLength(1)
  })

  it('asks for the new months', async () => {
    await open(() => ({ body: [] }))
    month('From').vm.$emit('update:modelValue', '2026-11')
    await flushPromises()
    expect(last(asked()).params.from).toBe('2026-11-01')
  })

  it('shows no totals when finance could not be reached', async () => {
    await open(() => NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(find('[data-test="grand-total"]')).toBeNull()
    expect(document.body.textContent).not.toContain('No expenses')
  })
})
