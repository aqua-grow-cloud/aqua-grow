import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { answers, entry, mountMoney, signInAs, summary, switchFinanceOn } from '@/test/financeOn'
import DashboardPage from './DashboardPage.vue'

const http = vi.hoisted(() => vi.fn())
vi.mock('@/api/axios-instance', () => ({ customInstance: http, default: http, AXIOS_INSTANCE: { get: async (url: string) => ({ data: await http({ url }) }) } }))
vi.mock('vue-echarts', () => ({ default: { template: '<div />' } }))

const month = new Date().toISOString().slice(0, 7)
const farm = {
  '/api/harvest-logs': [{ id: 'h1', date: `${month}-01`, batchId: 'b1', revenue: 500000 }],
  '/api/batches': [{ id: 'b1', name: 'Batch one', status: 'Completed' }],
}
const MONTHLY = 'Monthly Revenue vs Expenditure'
const PROFIT = 'Batch Profitability'
const others = Object.fromEntries(['PondUtilisationWidget', 'WarehouseEnrolmentCard', 'FeedStockAlertsWidget',
  'SurvivalRateWidget', 'WaterQualityWidget', 'ABWGrowthWidget', 'FishStockingPivot', 'BiomassByFishType',
  'SampleLogPivot'].map((name) => [name, true]))
const open = () => mountMoney(DashboardPage, { stubs: others })

describe('Dashboard money widgets', () => {
  beforeEach(() => { vi.resetAllMocks(); signInAs('Manager') })
  afterEach(() => vi.unstubAllEnvs())

  it('read the farm app\'s expenses while finance is off, for everyone', async () => {
    signInAs('Operator')
    http.mockImplementation(answers({ ...farm, '/api/expenditures': [{ batchId: 'b1', date: `${month}-01`, amount: 200000 }] }))
    const text = (await open()).text()
    expect(text).toContain('Net: +₹3,00,000')
    expect(text).toContain('+₹3,00,000')
  })

  it('read finance\'s expenses once it is on', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...farm, '/entries': [entry({ date: `${month}-01`, amount: 100000 })], '/summary': summary }))
    const text = (await open()).text()
    expect(text).toContain('Net: +₹4,00,000')
    expect(text).toContain('300.0%'.replace('300', '400'))
  })

  it('show no number when finance fails', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...farm, '/entries': new Error('down'), '/summary': new Error('down') }))
    const text = (await open()).text()
    expect(text).toContain(MONTHLY)
    expect(text).toContain(PROFIT)
    expect(text.match(/Expenses are unavailable\.\s*Try again\./g)).toHaveLength(2)
    expect(text).not.toContain('₹')
  })

  it('show no number while finance has not answered yet', async () => {
    switchFinanceOn()
    const rest = answers(farm)
    http.mockImplementation((request) => request.url.includes('/api/expenses') ? new Promise(() => {}) : rest(request))
    expect((await open()).text()).not.toContain('₹')
  })

  it('are hidden from someone who is not a manager, and finance is not asked', async () => {
    switchFinanceOn()
    signInAs('Operator')
    http.mockImplementation(answers(farm))
    const text = (await open()).text()
    expect(text).toContain('Active Ponds')
    expect(text).not.toContain(MONTHLY)
    expect(text).not.toContain(PROFIT)
    expect(http.mock.calls.filter(([request]) => /expens|expenditures/.test(request.url))).toEqual([])
  })
})
