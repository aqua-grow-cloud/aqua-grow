import { afterEach, describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import App from './App.vue'
import { FINANCE_APP, switchFinanceOn } from '@/test/financeOn'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const slot = { template: '<div><slot /><slot name="append" /></div>' }
const stubs = {
  ...vuetifyStubs,
  'v-app': slot, 'v-navigation-drawer': slot, 'v-app-bar': slot, 'v-main': slot, 'v-snackbar': true,
  'v-overlay': true, 'v-avatar': slot, 'v-app-bar-nav-icon': true, 'router-view': true, TenantBadge: true,
  'v-list-item': { props: ['title', 'href', 'to'], template: '<a :href="href ?? to">{{ title }}<slot /></a>' },
}
async function mountApp() {
  const wrapper = mount(App, {
    global: {
      plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]],
      stubs,
      provide: { keycloak: {} },
    },
  })
  await flushPromises()
  return wrapper
}

describe('App navigation', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('has no inventory pages', async () => {
    const wrapper = await mountApp()
    for (const page of ['Feed Stock', 'Feed Orders', 'Suppliers', 'INVENTORY']) expect(wrapper.text()).not.toContain(page)
    expect(wrapper.text()).toContain('Batches')
  })

  afterEach(() => vi.unstubAllEnvs())
  const payroll = async () => (await mountApp()).findAll('a').find((item) => item.text() === 'Payroll')!.attributes('href')

  it('opens its own payroll while finance is off', async () => {
    expect(await payroll()).toBe('/payroll')
  })

  it('opens pay in the finance app once it is on', async () => {
    switchFinanceOn()
    expect(await payroll()).toBe(`${FINANCE_APP}/pay`)
  })
})
