import { afterEach, describe, expect, it, vi } from 'vitest'
import { FINANCE_APP, switchFinanceOn } from '@/test/financeOn'
import { createAppRouter } from './index'

vi.unmock('vue-router')
vi.mock('@/features/payroll/PayrollPage.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/features/finance/FinancePage.vue', () => ({ default: { template: '<div />' } }))

const replace = vi.spyOn(window.location, 'replace').mockImplementation(() => {})

describe.each([['/payroll', 'payroll', '/pay'], ['/finance', 'finance', '/income']])('%s', (path, name, financePath) => {
  afterEach(() => { vi.unstubAllEnvs(); replace.mockClear() })

  it('is a page of the farm app while finance is off', async () => {
    const router = createAppRouter()
    await router.push(path)
    expect(router.currentRoute.value.name).toBe(name)
    expect(replace).not.toHaveBeenCalled()
  })

  it('opens the finance app once it is on', async () => {
    switchFinanceOn()
    const router = createAppRouter()
    await router.push(path)
    expect(replace).toHaveBeenCalledWith(`${FINANCE_APP}${financePath}`)
    expect(router.currentRoute.value.name).not.toBe(name)
  })
})
