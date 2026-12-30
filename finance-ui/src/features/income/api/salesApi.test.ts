import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { type Component, defineComponent, h, ref } from 'vue'

import { fakeFinance, refusal } from '@/test/fakeFinance'
import { mountPage, newQueryClient } from '@/test/mountPage'
import {
  payInFull, paySale, reverseSalePayment, useSale, useSaleEntries, useSales, useSaleSummary, useSaleTodo,
} from './salesApi'

let finance: ReturnType<typeof fakeFinance>

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  finance?.restore()
  vi.useRealTimers()
})

const asking = (use: () => void): Component => defineComponent(() => {
  use()
  return () => h('div')
})

describe('the sales writes', () => {
  it('wait as long as the reads where the farm is asked', async () => {
    finance = fakeFinance({
      'POST /api/sales/h1/payments': () => ({ body: {} }),
      'POST /api/sales/payments': () => ({ body: {} }),
      'POST /api/sale-payments/p1/reverse': () => ({ body: {} }),
    })

    await paySale('h1')('k1', '{}')
    await payInFull('k2', '{}')
    await reverseSalePayment('p1')('k3', '{}')

    expect(finance.sent.map(({ timeout }) => timeout)).toEqual([45_000, 45_000, 30_000])
  })
})

describe('the sales queries', () => {
  it.each([
    ['the list', '/api/sales', () => { useSales(ref({ page: 0, size: 50 })) }],
    ['the entries', '/api/sales/entries', () => { useSaleEntries(ref({})) }],
    ['one sale', '/api/sales/h1', () => { useSale('h1') }],
    ['the summary', '/api/sales/summary', () => { useSaleSummary(ref({})) }],
    ['the to-do', '/api/sales/to-do', () => { useSaleTodo() }],
  ])('wait long enough for the service to give up on the farm, and retry %s once', async (_, url, use) => {
    finance = fakeFinance({ [`GET ${url}`]: () => refusal('The farm did not answer. Try again.', 503) })
    // The test client retries nothing by itself, so what is seen is the query's own choice
    const mounted = mountPage(asking(use), [], newQueryClient())
    await vi.runAllTimersAsync()
    const wrapper = await mounted
    await flushPromises()

    // The farm's connection pool gives up after 30 s
    expect(finance.to('GET', url).map(({ timeout }) => timeout)).toEqual([45_000, 45_000])
    wrapper.unmount()
  })
})
