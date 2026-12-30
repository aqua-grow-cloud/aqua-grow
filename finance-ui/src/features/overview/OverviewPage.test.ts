import type { VueWrapper } from '@vue/test-utils'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { expense, pageOf } from '@/test/expenses'
import { fakeFinance, type Handler, NO_ANSWER, refusal } from '@/test/fakeFinance'
import { choose, click, find, last, mountPage, routerAt, shows, typeInto } from '@/test/mountPage'
import { sale, salePayment } from '@/test/sales'
import { useNotifyStore } from '@/stores/useNotifyStore'
import OverviewPage from './OverviewPage.vue'

// The canvas cannot draw here: the test reads what each chart is given
vi.mock('vue-echarts', () => ({ default: { name: 'VChart', props: ['option'], template: '<div />' } }))
// Nor is the library loaded: it takes seconds on a busy machine
vi.mock('echarts/core', () => ({ use: () => {} }))
vi.mock('echarts/charts', () => ({ BarChart: {}, LineChart: {} }))
vi.mock('echarts/components', () => ({ GridComponent: {}, LegendComponent: {}, TooltipComponent: {} }))
vi.mock('echarts/renderers', () => ({ CanvasRenderer: {} }))

let wrapper: VueWrapper
let finance: ReturnType<typeof fakeFinance>

interface Money {
  sales?: Handler; expenses?: Handler; batches?: Handler; summary?: Handler; owing?: Handler
  routes?: Record<string, Handler>
}

async function open(count: Handler, todos: Handler = () => ({ body: [] }), money: Money = {}) {
  finance = fakeFinance({
    'GET /api/sales/entries': money.sales ?? (() => ({ body: [] })),
    'GET /api/expenses/entries': money.expenses ?? (() => ({ body: [] })),
    'GET /api/batches': money.batches ?? (() => ({ body: [] })),
    'GET /api/expenses/summary': () => ({ body: { spent: 59500, settled: 19500, due: 40000, upcoming: 0 } }),
    'GET /api/expenses': count,
    'GET /api/to-do': todos,
    'GET /api/sales/summary': money.summary ?? (() => ({ body: { sold: 0, received: 0, owed: 0 } })),
    'GET /api/sales/to-do': money.owing ?? (() => ({ body: { open: 0, owed: 0, withoutHarvest: [] } })),
    ...money.routes,
  })
  wrapper = await mountPage(OverviewPage, [await routerAt('/')])
  await chartsLoaded()
}

/** The charts' code is loaded after the page. */
async function chartsLoaded() {
  await vi.dynamicImportSettled()
  await flushPromises()
}

interface Series { name: string; data: number[] }
interface Option {
  xAxis: { data: string[] }
  yAxis: { axisLabel: { formatter: (value: number) => string } }
  series: Series[]
}

/** What the monthly chart and the batch chart were given. */
const charts = () => wrapper.findAllComponents({ name: 'VChart' }).map((chart) => chart.props('option') as Option)
const series = (option: Option) => Object.fromEntries(option.series.map(({ name, data }) => [name, data]))
const soldCard = () => find('[data-test="sold"]')!.textContent

const nothing = () => ({ body: pageOf([]) })

const MONEY: Money = {
  summary: () => ({ body: { sold: 300000.5, received: 120000, owed: 180007.5 } }),
  sales: () => ({ body: [
    sale('s1', { date: '2026-12-12', amount: 300000 }), sale('s2', { date: '2026-12-30', amount: 0.5 }),
    sale('s3', { date: '2026-11-02', batchId: 'b2', amount: 1000 }), sale('s4', { date: null, amount: 7 }),
  ] }),
  expenses: () => ({ body: [
    expense('e1', { date: '2026-12-03', batchId: 'b1', amount: 59500 }),
    expense('e2', { date: '2026-10-03', batchId: 'b3', amount: 400 }),
  ] }),
  batches: () => ({ body: [
    { id: 'b1', name: '818a', status: 'Completed' }, { id: 'b2', name: '819a', status: 'Active' },
    { id: 'b3', name: '820a', status: 'Completed' }, { id: 'b4', name: '821a', status: 'Completed' },
  ] }),
}

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-27T10:00:00'), toFake: ['Date'] })
})

afterEach(() => {
  wrapper?.unmount()
  finance?.restore()
  vi.useRealTimers()
})

describe('OverviewPage', () => {
  it('shows the month and links to what is waiting, whatever its month', async () => {
    await open(({ params }) => ({ body: pageOf([], params.needsReview ? 12 : params.status === 'UNPAID' ? 1 : 0) }))

    expect(document.body.textContent).toContain('₹59,500')
    expect(finance.to('GET', '/api/expenses').every(({ params }) => params.from === undefined)).toBe(true)
    expect(find('a[href="/expenses?needsReview=true"]')!.textContent).toContain('12 copied expenses need a type')
    expect(find('a[href="/expenses?status=UNPAID"]')!.textContent).toContain('1 unpaid expense')
    expect(find('a[href="/expenses?status=PART_PAID"]')).toBeNull()
  })

  it('says so when nothing is waiting', async () => {
    await open(() => ({ body: pageOf([]) }))
    expect(document.body.textContent).toContain('Nothing is waiting')
  })

  it('does not say nothing is waiting when it could not find out', async () => {
    await open(() => NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })

  it('links each thing to do to the page that does it', async () => {
    await open(() => ({ body: pageOf([]) }), () => ({ body: [
      { kind: 'LEASE_ENDING', leaseId: 'l1', ponds: ['Pond 1', 'Pond 2'], endsOn: '2026-12-31' },
      { kind: 'BILL_MISSING', companyId: 'c1', companyName: 'Sample Services', month: '2026-12' },
      { kind: 'PAY_NOT_CONFIRMED', month: '2026-11', workers: 1 },
      { kind: 'PAY_NOT_CONFIRMED', month: '2026-12', workers: 2 },
    ] }))

    expect(find('a[href="/leases/new?renew=l1"]')!.textContent).toContain('Lease for Pond 1, Pond 2 ends 31 Dec 2026')
    expect(find('a[href="/service-companies/bills/new?company=c1&month=2026-12"]')!.textContent)
      .toContain('Bill from Sample Services for December 2026 is not entered')
    expect(find('a[href="/pay/run?month=2026-11"]')!.textContent).toContain('1 worker is not paid for November 2026')
    expect(find('a[href="/pay/run?month=2026-12"]')!.textContent).toContain('2 workers are not paid for December 2026')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })

  it('does not say nothing is waiting when only the list could not be loaded', async () => {
    await open(() => ({ body: pageOf([]) }), () => NO_ANSWER)
    expect(document.body.textContent).toContain('Finance could not be reached')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
  })

  it('shows what the month sold, spent and received, and what buyers owe', async () => {
    await open(nothing, undefined, MONEY)

    expect(find('h1')!.textContent).toContain('December 2026')
    expect(soldCard()).toContain('₹3,00,000.50')
    for (const [card, label, amount] of [['spent', 'Spent', '₹59,500'], ['received', 'Received', '₹1,20,000'],
      ['owed', 'Owed by buyers', '₹1,80,007.50']] as const) {
      expect(find(`[data-test="${card}"]`)!.textContent).toContain(label)
      expect(find(`[data-test="${card}"]`)!.textContent).toContain(amount)
    }
    // Spent is not shown twice; the other expense amounts stay
    expect(document.body.textContent!.match(/Spent(?!:| by)/g)).toHaveLength(1)
    expect(document.body.textContent).toContain('Upcoming lease')
    expect(finance.to('GET', '/api/sales/summary')[0]!.params).toEqual({ from: '2026-12-01', to: '2026-12-31' })
    expect(finance.to('GET', '/api/sales/entries')).toHaveLength(1)
    expect(finance.to('GET', '/api/sales/entries')[0]!.params).toEqual({ from: undefined, to: undefined })
    expect(finance.to('GET', '/api/expenses/entries')[0]!.params).toEqual({})
  })

  it('charts sold, spent and net by month, for as many months as chosen', async () => {
    await open(nothing, undefined, MONEY)

    const [monthly] = charts()
    expect(monthly!.xAxis.data).toHaveLength(12)
    expect(last(monthly!.xAxis.data)).toBe('Dec 26')
    expect(series(monthly!).Sold!.slice(-3)).toEqual([0, 1000, 300000.5])
    expect(series(monthly!).Spent!.slice(-3)).toEqual([400, 0, 59500])
    expect(series(monthly!).Net!.slice(-3)).toEqual([-400, 1000, 240500.5])
    expect(find('[role="img"][aria-label="Sold, spent and net by month, last 12 months"]')).not.toBeNull()
    expect(find('[data-test="months-net"]')!.textContent).toContain('₹2,41,100.50')

    await choose(wrapper, 'Months', 3)

    expect(charts()[0]!.xAxis.data).toEqual(['Oct 26', 'Nov 26', 'Dec 26'])
  })

  it('charts the finished batches that have money, the most profitable first', async () => {
    await open(nothing, undefined, MONEY)

    // A harvest without a date is in no month, but it is in its batch
    const batch = charts()[1]!
    expect(batch.xAxis.data).toEqual(['818a', '820a'])
    expect(series(batch)).toEqual({ Sold: [300007.5, 0], Spent: [59500, 400], Profit: [240507.5, -400] })
    expect(find('[role="img"][aria-label="Sold, spent and profit of each finished batch"]')).not.toBeNull()
  })

  it('labels both amount axes alike, in thousands from a thousand up, on either side of zero', async () => {
    await open(nothing, undefined, MONEY)

    const [monthly, batch] = charts().map((chart) => chart.yAxis.axisLabel.formatter)
    expect([-200000, 200000, 0, 400, -400, 1500].map(monthly!))
      .toEqual(['-₹200k', '₹200k', '₹0', '₹400', '-₹400', '₹1.5k'])
    expect(batch).toBe(monthly)
  })

  it('says so when no finished batch has money yet', async () => {
    await open(nothing)

    expect(charts()).toHaveLength(1)
    expect(document.body.textContent).toContain('No finished batch has sales or expenses yet')
  })

  it('shows no sold figure and no chart when the farm does not answer, and the rest all the same', async () => {
    let down = true
    const unread = refusal('The farm did not answer. Try again.', 503)
    await open(({ params }) => ({ body: pageOf([], params.needsReview ? 2 : 0) }), undefined, {
      ...MONEY,
      sales: (request) => (down ? unread : MONEY.sales!(request)),
      summary: (request) => (down ? unread : MONEY.summary!(request)),
    })

    await shows('The farm did not answer. Try again.')
    expect(soldCard()).toContain('-')
    expect(soldCard()).not.toContain('₹')
    expect(charts()).toHaveLength(0)
    expect(document.body.textContent).toContain('₹59,500')
    expect(find('a[href="/expenses?needsReview=true"]')).not.toBeNull()

    down = false
    await click('[data-test="retry-money"]')
    await chartsLoaded()

    expect(charts()).toHaveLength(2)
    expect(soldCard()).toContain('₹3,00,000.50')
  })

  it('shows no chart with one side missing when the expenses cannot be read', async () => {
    await open(nothing, undefined, { ...MONEY, expenses: () => NO_ANSWER })

    expect(charts()).toHaveLength(0)
    expect(find('[data-test="retry-money"]')).not.toBeNull()
    expect(soldCard()).toContain('₹3,00,000.50')
  })

  const owing = (open: number, ...withoutHarvest: ReturnType<typeof salePayment>[]) =>
    () => ({ body: { open, owed: open * 100, withoutHarvest } })

  it.each([[1, '1 harvest is not fully paid'], [3, '3 harvests are not fully paid']])(
    'links %s open sales to the list of them', async (count, words) => {
      await open(nothing, undefined, { owing: owing(count) })

      expect(find('a[href="/income?open=true"]')!.textContent).toContain(words)
      expect(document.body.textContent).not.toContain('Nothing is waiting')
    })

  it('does not say nothing is waiting when the sales could not be asked, and tries again', async () => {
    let down = true
    await open(nothing, undefined, {
      owing: () => (down ? refusal('The farm did not answer. Try again.', 503) : owing(2)()),
    })
    await shows('The farm did not answer. Try again.')
    expect(document.body.textContent).not.toContain('Nothing is waiting')
    expect(find('a[href="/income?open=true"]')).toBeNull()

    down = false
    await click('[data-test="retry-money"]')

    expect(find('a[href="/income?open=true"]')).not.toBeNull()
    expect(document.body.textContent).not.toContain('The farm did not answer')
  })

  it('shows no amount from buyers when the summary cannot be read', async () => {
    await open(nothing, undefined, { summary: () => NO_ANSWER })
    await shows('Finance could not be reached')

    for (const card of ['sold', 'received', 'owed']) {
      expect(find(`[data-test="${card}"]`)!.textContent).not.toContain('₹')
    }
  })

  const LOST = salePayment('p9', { harvestId: 'gone' })

  it('reverses a payment that has lost its harvest, after looking again', async () => {
    let listed = [LOST]
    await open(nothing, undefined, {
      owing: () => owing(0, ...listed)(),
      routes: {
        'POST /api/sale-payments/p9/reverse': () => {
          listed = []
          return { body: { payments: [] } }
        },
      },
    })
    expect(find('[data-test="lost-p9"]')!.textContent).toContain('A payment of ₹500 has lost its harvest')
    const asked = finance.to('GET', '/api/sales/to-do').length

    await click('[data-test="lost-p9"]')
    expect(finance.to('GET', '/api/sales/to-do').length).toBe(asked + 1)
    await typeInto('Reason', 'Harvest deleted')
    await click('[data-test="save"]')

    expect(finance.to('POST', '/api/sale-payments/p9/reverse')).toHaveLength(1)
    expect(find('[data-test="lost-p9"]')).toBeNull()
    expect(document.body.textContent).toContain('Nothing is waiting')
  })

  it('offers no reversal for a payment that is no longer listed, and says so', async () => {
    let listed = [LOST]
    await open(nothing, undefined, { owing: () => owing(0, ...listed)() })
    listed = []

    await click('[data-test="lost-p9"]')

    expect(find('.v-dialog')).toBeNull()
    expect(find('[data-test="lost-p9"]')).toBeNull()
    expect(useNotifyStore().message).toBe('This payment is no longer waiting')
  })

  it('shows that the row works while it looks again, and takes no second click', async () => {
    let answer: () => void = () => {}
    let held = false
    await open(nothing, undefined, {
      owing: async () => {
        if (held) {
          await new Promise<void>((resolve) => { answer = resolve })
        }
        return owing(0, LOST)()
      },
    })
    held = true
    const row = () => find('[data-test="lost-p9"]')!
    expect(row().querySelector('.v-progress-circular')).toBeNull()
    const asked = finance.to('GET', '/api/sales/to-do').length

    await click('[data-test="lost-p9"]')
    await click('[data-test="lost-p9"]')

    expect(row().classList).toContain('v-list-item--disabled')
    expect(row().querySelector('.v-progress-circular')).not.toBeNull()
    expect(finance.to('GET', '/api/sales/to-do')).toHaveLength(asked + 1)

    answer()
    await flushPromises()
    expect(find('.v-dialog')).not.toBeNull()
    expect(row().classList).not.toContain('v-list-item--disabled')
    expect(useNotifyStore().message).toBeNull()
  })

  it.each([
    ['a payment', LOST, 'A payment of ₹500 has lost its harvest'],
    ['money given back', salePayment('p9', { harvestId: 'gone', amount: -500 }), '₹500 given back has lost its harvest'],
  ])('tells %s without its harvest in two lines that wrap', async (_, payment, title) => {
    await open(nothing, undefined, { owing: owing(0, payment) })

    const [first, second] = ['.v-list-item-title', '.v-list-item-subtitle']
      .map((line) => find(`[data-test="lost-p9"] ${line}`)!)
    expect(first!.textContent!.trim()).toBe(title)
    expect(second!.textContent!.trim()).toBe('14 Dec 2026, Cash')
    for (const line of [first!, second!]) {
      expect(line.classList).toContain('text-wrap')
    }
  })
})
