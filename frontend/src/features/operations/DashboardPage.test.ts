import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { answers, mountMoney, signInAs, switchFinanceOn } from '@/test/financeOn'
import DashboardPage from './DashboardPage.vue'
import { farmMonth } from '@/farmDay'

const http = vi.hoisted(() => vi.fn())
vi.mock('@/api/axios-instance', () => ({ customInstance: http, default: http, AXIOS_INSTANCE: { get: async (url: string) => ({ data: await http({ url }) }) } }))
vi.mock('vue-echarts', () => ({ default: { template: '<div />' } }))

const month = farmMonth()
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

  it.each(['Manager', 'Operator'])('are gone once finance is on, and a %s\'s dashboard asks for no expenses', async (role) => {
    switchFinanceOn()
    signInAs(role)
    http.mockImplementation(answers(farm))
    const page = await open()
    for (const title of [MONTHLY, PROFIT, '₹']) expect(page.text()).not.toContain(title)
    expect(http.mock.calls.filter(([request]) => /expens|expenditures/.test(request.url))).toEqual([])
    for (const kept of ['Active Ponds', 'Biomass Est.', 'Feed Today', 'Avg FCR (Active)', 'Avg FCR (Harvested)', 'Batches Timeline', 'Batch one']) {
      expect(page.text()).toContain(kept)
    }
    for (const widget of Object.keys(others)) {
      expect(page.html()).toContain(`<${widget.replace(/\B(?=[A-Z])/g, '-').toLowerCase()}-stub`)
    }
  })
})
