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
  const item = async (title: string) => (await mountApp()).findAll('a').find((link) => link.text() === title)

  it('has its own payroll and finances while finance is off', async () => {
    expect((await item('Payroll'))!.attributes('href')).toBe('/payroll')
    const finances = (await item('Finances'))!
    expect(finances.attributes('href')).toBe('/finance')
    expect(finances.attributes('target')).toBeUndefined()
  })

  it('has one link for money once finance is on, to its income in a new tab', async () => {
    switchFinanceOn()
    expect(await item('Payroll')).toBeUndefined()
    const finances = (await item('Finances'))!
    expect(finances.attributes('href')).toBe(`${FINANCE_APP}/income`)
    expect(finances.attributes('target')).toBe('_blank')
  })
})
