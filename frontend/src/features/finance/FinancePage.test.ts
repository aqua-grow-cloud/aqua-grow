import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { answers, entry, FINANCE_APP, mountMoney, signInAs, summary, switchFinanceOn } from '@/test/financeOn'
import FinancePage from './FinancePage.vue'

const http = vi.hoisted(() => vi.fn())
vi.mock('@/api/axios-instance', () => ({ customInstance: http, default: http, AXIOS_INSTANCE: { get: async (url: string) => ({ data: await http({ url }) }) } }))
vi.mock('vue-echarts', () => ({ default: { template: '<div />' } }))

const HARVEST = [{ id: 'h1', date: '2026-12-01', batchId: 'b1', revenue: 500000 }]
const BATCHES = [{ id: 'b1', name: 'Batch one' }]
const farm = { '/api/harvest-logs': HARVEST, '/api/batches': BATCHES }
const finance = { ...farm, '/entries': [entry()], '/summary': summary }
const open = () => mountMoney(FinancePage)

describe('Finances page', () => {
  beforeEach(() => { vi.resetAllMocks(); signInAs('Admin') })
  afterEach(() => vi.unstubAllEnvs())

  it('is the one people know while finance is off', async () => {
    http.mockImplementation(answers(farm))
    const text = (await open()).text()
    for (const word of ['Log Entry', 'Import', 'Export']) expect(text).toContain(word)
    expect(text).not.toContain('Upcoming lease')
  })

  it('only shows expenses once finance has them', async () => {
    switchFinanceOn()
    http.mockImplementation(answers(finance))
    const page = await open()
    const text = page.text()
    for (const word of ['Log Entry', 'Import', 'Macro']) expect(text).not.toContain(word)
    expect(text).not.toMatch(/Export(?! Pivot)/)
    for (const card of ['Spent₹1,24,500', 'Settled₹84,500', 'Due₹40,000', 'Upcoming lease₹5,92,350']) {
      expect(text.replace(/\s/g, '')).toContain(card.replace(/\s/g, ''))
    }
    expect(text).toContain('Rohu')
    expect(text).toContain('₹12,000.50')
    expect(page.find(`a[href="${FINANCE_APP}/expenses"]`).exists()).toBe(true)
    expect(http.mock.calls.filter(([request]) => request.url.includes('/api/expenditures'))).toEqual([])
  })

  it('filters by batch, type, detail and dates', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({
      ...finance, '/entries': [entry(), entry({ id: 'x2', type: 'FEED', detail: 'Pellets', date: '2026-11-02', batchId: null })],
    }))
    const page = await open()
    const table = () => page.find('[data-test="expenses"]').text()
    const set = (label: string, value: string) => page.find(`[data-test="filters"] [aria-label="${label}"]`).setValue(value)
    await set('Type', 'Feed')
    expect(table()).toContain('Pellets')
    expect(table()).not.toContain('Rohu')
    await set('Type', '')
    await set('From Date', '2026-12-01')
    expect(table()).not.toContain('Pellets')
    await set('From Date', '')
    await set('To Date', '2026-12-01')
    expect(table()).not.toContain('Rohu')
    await set('To Date', '')
    await set('Sub-Type', 'Rohu')
    expect(table()).not.toContain('Pellets')
    await set('Sub-Type', '')
    await set('Batch', 'b1')
    expect(table()).not.toContain('Pellets')
  })

  it('compares income with every expense, not with a page of them', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...finance, '/entries': [entry({ amount: 100000 }), entry({ id: 'x2', amount: 150000 })] }))
    expect((await open()).find('[data-test="net-position"]').text()).toContain('250,000')
  })

  it('shows no figure for expenses, balance or net position when finance fails', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...farm, '/entries': new Error('down'), '/summary': new Error('down') }))
    const page = await open()
    expect(page.text().match(/Expenses are unavailable\.\s*Try again\./g)).toHaveLength(3)
    expect(page.find('[data-test="net-position"]').exists()).toBe(false)
    expect(page.text()).not.toContain('Net Position')
    expect(page.text()).not.toContain('Grand Total')
    expect(page.text()).not.toContain('Spent')
  })

  it('refuses a login without a manager role, whatever role is simulated', async () => {
    switchFinanceOn()
    signInAs('Operator')
    http.mockImplementation(answers(finance))
    const page = await open()
    expect(page.text()).toContain('Only Managers and Admins')
    expect(http.mock.calls.filter(([request]) => request.url.includes('/api/expenses'))).toEqual([])
  })

  it('starts with the newest expense', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...finance, '/entries': [entry({ detail: 'Old', date: '2026-01-01' }), entry({ id: 'x2', detail: 'New' })] }))
    const table = (await open()).find('[data-test="expenses"]').text()
    expect(table.indexOf('New')).toBeLessThan(table.indexOf('Old'))
  })

  it('does not claim there are no records when finance fails', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ '/entries': new Error('down'), '/summary': new Error('down') }))
    expect((await open()).text()).not.toContain('No financial records')
  })
})
