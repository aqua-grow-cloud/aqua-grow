import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { answers, FINANCE_APP, mountMoney, signInAs, switchFinanceOn } from '@/test/financeOn'
import BatchesPage from './BatchesPage.vue'

const http = vi.hoisted(() => vi.fn())
vi.mock('@/api/axios-instance', () => ({ customInstance: http, default: http, AXIOS_INSTANCE: { get: async (url: string) => ({ data: await http({ url }) }), post: async (url: string) => ({ data: await http({ url, method: 'POST' }) }) } }))

const farm = { '/api/batches': [{ id: 'b1', name: 'Batch one' }], '/api/fish-types': [{ id: 'f1', name: 'Rohu' }] }
const seed = { date: '2026-12-20', fishTypeId: 'f1', quantity: 1100, unitPrice: 1.1 }
const dialog = (name: string) => ({ name, template: '<div />' })
const stubs = {
  BatchManagementDialog: true, MoveFishSeedDialog: true, BatchFormDialog: dialog('BatchFormDialog'),
  FishSeedDialog: dialog('FishSeedDialog'),
  ExpenditureDialog: { props: ['modelValue'], template: '<div v-if="modelValue">The old form</div>' },
}

async function addSeed(changes: object = {}) {
  const page = await mountMoney(BatchesPage, { stubs })
  page.findComponent({ name: 'FishSeedDialog' }).vm.$emit('save', { batchId: 'b1', seed: { ...seed, ...changes } })
  await flushPromises()
  await flushPromises()
  await page.findAll('button').find((button) => button.text() === 'Log Expenditure')!.trigger('click')
  return page
}

describe('Logging the seed that was added', () => {
  const openWindow = vi.spyOn(window, 'open')
  beforeEach(() => {
    vi.resetAllMocks()
    openWindow.mockReturnValue(null)
    signInAs('Admin')
    http.mockImplementation(answers(farm))
  })
  afterEach(() => vi.unstubAllEnvs())

  it('uses the farm app\'s form while finance is off', async () => {
    expect((await addSeed()).text()).toContain('The old form')
    expect(openWindow).not.toHaveBeenCalled()
  })

  it('opens the finance app\'s form, filled in, once it is on', async () => {
    switchFinanceOn()
    expect((await addSeed()).text()).not.toContain('The old form')
    const [address, target] = openWindow.mock.calls[0]!
    const url = new URL(address as string)
    expect(url.origin + url.pathname).toBe(`${FINANCE_APP}/expenses/new`)
    expect(Object.fromEntries(url.searchParams)).toEqual({
      type: 'SEED', date: '2026-12-20', detail: 'Fingerlings', amount: '1210', batchId: 'b1', batchName: 'Batch one',
      description: 'Seed purchase: Rohu × 1100 pcs @ ₹1.1',
    })
    expect(target).toBe('_blank')
    expect(http.mock.calls.filter(([request]) => request.url.includes('/api/expenditures'))).toEqual([])
  })

  it('names a batch that was only just made', async () => {
    switchFinanceOn()
    http.mockImplementation(async (request) => request.method === 'POST' ? { id: 'b2', name: 'New batch' } : [])
    const page = await mountMoney(BatchesPage, { stubs })
    page.findComponent({ name: 'BatchFormDialog' }).vm.$emit('save', { name: 'New batch', fishSeeds: [seed] })
    await flushPromises()
    await page.findAll('button').find((button) => button.text() === 'Log Expenditure')!.trigger('click')
    const url = new URL(openWindow.mock.calls[0]![0] as string)
    expect(url.searchParams.get('batchId')).toBe('b2')
    expect(url.searchParams.get('batchName')).toBe('New batch')
  })

  it('calls a batch without a name by its stocking date', async () => {
    switchFinanceOn()
    http.mockImplementation(answers({ ...farm, '/api/batches': [{ id: 'b1', stockingDate: '2026-12-01' }] }))
    await addSeed()
    expect(new URL(openWindow.mock.calls[0]![0] as string).searchParams.get('batchName')).toBe('2026-12-01')
  })
})
