import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'

import { expense } from '@/test/expenses'
import { fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { click, find, mountPage, shows } from '@/test/mountPage'
import { sale } from '@/test/sales'
import BatchBalance from './components/BatchBalance.vue'

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

const SALES: Handler = () => ({ body: [sale('s1', { amount: 300000 }), sale('s2', { batchId: null, amount: 0.5 })] })
const EXPENSES: Handler = () => ({ body: [expense('e1', { batchId: 'b1', amount: 59500 })] })
const BATCHES: Handler = () => ({ body: [{ id: 'b1', name: '818a', status: 'Active' }] })

async function open(sales = SALES, expenses = EXPENSES, batches = BATCHES) {
  finance = fakeFinance({
    'GET /api/sales/entries': sales, 'GET /api/expenses/entries': expenses, 'GET /api/batches': batches,
  })
  wrapper = await mountPage(BatchBalance)
}

const cells = (row: string) => [...find(row)!.querySelectorAll('td')].map((cell) => cell.textContent!.trim())

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
})

describe('BatchBalance', () => {
  it('shows what each batch cost and sold for, with totals', async () => {
    await open()

    expect(cells('[data-test="balance-b1"]')).toEqual(['818a', '₹59,500', '₹3,00,000', '₹2,40,500', '-'])
    expect(cells('[data-test="balance-none"]')).toEqual(['No batch', '₹0', '₹0.50', '₹0.50', '-'])
    expect(cells('[data-test="balance-total"]')).toEqual(['Total', '₹59,500', '₹3,00,000.50', '₹2,40,500.50', ''])
    expect(finance.to('GET', '/api/sales/entries')[0]!.params).toEqual({ from: undefined, to: undefined })
    expect(finance.to('GET', '/api/expenses/entries')[0]!.params).toEqual({})
  })

  it('shows the return of finished batches on what they cost', async () => {
    await open(
      () => ({ body: [sale('s1', { batchId: 'b1', amount: 150000 }), sale('s2', { batchId: 'b2', amount: 87500 }),
        sale('s3', { batchId: 'b3', amount: 5000 }), sale('s4', { batchId: 'b5', amount: 99999.99 })] }),
      () => ({ body: [expense('e1', { batchId: 'b1', amount: 100000 }), expense('e2', { batchId: 'b2', amount: 100000 }),
        expense('e4', { batchId: 'b4', amount: 100000 }), expense('e5', { batchId: 'b5', amount: 100000 })] }),
      () => ({ body: [
        { id: 'b1', name: '818a', status: 'Completed' }, { id: 'b2', name: '819a', status: 'Completed' },
        { id: 'b3', name: '820a', status: 'Completed' }, { id: 'b4', name: '821a', status: 'Active' },
        { id: 'b5', name: '822a', status: 'Completed' },
      ] }),
    )

    const roi = (batch: string) => cells(`[data-test="balance-${batch}"]`)[4]
    expect(roi('b1')).toBe('+50.0%')
    expect(roi('b2')).toBe('-12.5%')
    expect(roi('b3')).toBe('-') // nothing spent, so there is nothing to compare with
    expect(roi('b4')).toBe('-') // still running
    expect(roi('b5')).toBe('0.0%')
  })

  it('says so when there is no money yet', async () => {
    await open(() => ({ body: [] }), () => ({ body: [] }))

    expect(document.body.textContent).toContain('No sales or expenses yet')
  })

  it.each<[string, Handler, Handler, Handler, string]>([
    ['sales', () => refusal('The farm did not answer. Try again.', 503), EXPENSES, BATCHES,
      'The farm did not answer. Try again.'],
    ['expenses', SALES, () => NO_ANSWER, BATCHES, 'Finance could not be reached'],
    ['batches', SALES, EXPENSES, () => NO_ANSWER, 'Batches could not be loaded'],
  ])('shows an error instead of the table when %s cannot be read', async (_, sales, expenses, batches, message) => {
    await open(sales, expenses, batches)
    await shows(message)

    expect(document.body.querySelector('table')).toBeNull()
    expect(document.body.textContent).not.toContain('₹')
  })

  it('tries again', async () => {
    let down = true
    await open(() => (down ? NO_ANSWER : SALES({} as never)))
    await shows('Try again')

    down = false
    await click('[data-test="retry-money"]')

    expect(find('[data-test="balance-b1"]')).not.toBeNull()
  })
})
