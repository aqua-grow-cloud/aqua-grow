import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { focusManager } from '@tanstack/vue-query'
import { defineComponent } from 'vue'
import { answers, entry, FINANCE, mountMoney, signInAs, summary, switchFinanceOn } from '@/test/financeOn'
import { useFarmExpenses } from './useFarmExpenses'

const http = vi.hoisted(() => vi.fn())
vi.mock('@/api/axios-instance', () => ({ customInstance: http, default: http, AXIOS_INSTANCE: { get: async (url: string) => ({ data: await http({ url }) }) } }))

async function read() {
  let result!: ReturnType<typeof useFarmExpenses>
  await mountMoney(defineComponent({ setup() { result = useFarmExpenses(); return () => null } }))
  return result
}

describe('useFarmExpenses', () => {
  beforeEach(() => { vi.resetAllMocks(); signInAs('Manager') })
  afterEach(() => vi.unstubAllEnvs())

  it('reads the farm app\'s own expenses when finance is off', async () => {
    http.mockImplementation(answers({ '/api/expenditures': [{ id: 'e1', category: 'Feed', amount: 5 }] }))
    const { expenses, summary: totals, unavailable } = await read()
    expect(expenses.value).toEqual([{ id: 'e1', category: 'Feed', amount: 5 }])
    expect(totals.value).toBeNull()
    expect(unavailable.value).toBe(false)
    expect(http.mock.calls.map(([request]) => request.url)).toEqual(['/api/expenditures'])
  })

  it.each([['VITE_FINANCE_URL'], ['VITE_FINANCE_APP_URL']])('stays off while %s alone is set', async (name) => {
    vi.stubEnv(name, FINANCE)
    http.mockImplementation(answers({}))
    await read()
    expect(http.mock.calls.map(([request]) => request.url)).toEqual(['/api/expenditures'])
  })

  it('gives finance\'s entries the shape the pages know', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({
      '/entries': [entry(), entry({ id: 'x2', type: 'SERVICE_COMPANY', detail: null, description: null, batchId: null })],
      '/summary': summary,
    }))
    const { expenses, summary: totals } = await read()
    expect(expenses.value).toEqual([
      { id: 'x1', date: '2026-12-20', category: 'Seed', macroInvestment: '', subType: 'Rohu', amount: 12000.5, description: 'Fingerlings', batchId: 'b1' },
      { id: 'x2', date: '2026-12-20', category: 'Service company', macroInvestment: '', subType: undefined, amount: 12000.5, description: undefined, batchId: undefined },
    ])
    expect(totals.value).toEqual(summary)
    expect(http.mock.calls.map(([request]) => request.url).sort())
      .toEqual([`${FINANCE}/api/expenses/entries`, `${FINANCE}/api/expenses/summary`])
    expect(http.mock.calls.every(([request]) => request.background)).toBe(true)
  })

  it('says when finance cannot be reached, and recovers when asked again', async () => {
    switchFinanceOn()
    http.mockRejectedValue(new Error('Network Error'))
    const { unavailable, isLoading, retry } = await read()
    expect(unavailable.value).toBe(true)
    expect(isLoading.value).toBe(false)
    http.mockImplementation(answers({ '/entries': [], '/summary': summary }))
    await retry()
    expect(unavailable.value).toBe(false)
  })

  it('asks finance nothing for someone who may not see money', async () => {
    switchFinanceOn()
    signInAs('Operator')
    await read()
    expect(http).not.toHaveBeenCalled()
  })

  it.each([['/entries', '/summary'], ['/summary', '/entries']])('is unavailable when only %s fails', async (failing, working) => {
    switchFinanceOn()
    http.mockImplementation(answers({ [failing]: new Error('down'), [working]: working === '/summary' ? summary : [entry()] }))
    expect((await read()).unavailable.value).toBe(true)
  })

  it('gives up on a service that hangs', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ '/entries': [], '/summary': summary }))
    await read()
    expect(http.mock.calls.every(([request]) => request.timeout === 15000)).toBe(true)
  })

  it('is still loading while a retry waits for the tab to be looked at', async () => {
    switchFinanceOn()
    http.mockRejectedValue(new Error('Network Error'))
    focusManager.setFocused(false)
    const { isLoading, unavailable } = await read()
    focusManager.setFocused(undefined)
    expect([isLoading.value, unavailable.value]).toEqual([true, false])
  })
})
