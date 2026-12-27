import { afterEach, describe, expect, it, vi } from 'vitest'
import { FINANCE_APP, switchFinanceOn } from '@/test/financeOn'
import { createAppRouter } from './index'

vi.unmock('vue-router')
vi.mock('@/features/payroll/PayrollPage.vue', () => ({ default: { template: '<div />' } }))

describe('/payroll', () => {
  const replace = vi.spyOn(window.location, 'replace').mockImplementation(() => {})
  afterEach(() => { vi.unstubAllEnvs(); replace.mockClear() })

  it('is a page of the farm app while finance is off', async () => {
    const router = createAppRouter()
    await router.push('/payroll')
    expect(router.currentRoute.value.name).toBe('payroll')
    expect(replace).not.toHaveBeenCalled()
  })

  it('opens the finance app once it is on', async () => {
    switchFinanceOn()
    const router = createAppRouter()
    await router.push('/payroll')
    expect(replace).toHaveBeenCalledWith(`${FINANCE_APP}/pay`)
    expect(router.currentRoute.value.name).not.toBe('payroll')
  })
})
