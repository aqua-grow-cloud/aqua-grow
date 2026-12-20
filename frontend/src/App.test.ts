import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { useRoute, useRouter, type RouteLocationNormalizedLoaded, type Router } from 'vue-router'
import App from './App.vue'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http }))

const slot = { template: '<div><slot /><slot name="append" /></div>' }
const stubs = {
  ...vuetifyStubs,
  'v-app': slot, 'v-navigation-drawer': slot, 'v-app-bar': slot, 'v-main': slot, 'v-snackbar': true,
  'v-overlay': true, 'v-avatar': slot, 'v-app-bar-nav-icon': true, 'router-view': true, TenantBadge: true,
  'v-list-item': { props: ['title'], template: '<div>{{ title }}<slot /></div>' },
}
const replace = vi.fn()

async function mountApp(path = '/') {
  vi.mocked(useRoute).mockReturnValue({ path } as RouteLocationNormalizedLoaded)
  vi.mocked(useRouter).mockReturnValue({ replace } as unknown as Router)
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
const answer = (switchedOn: boolean, enrolled = true) =>
  http.get.mockResolvedValue({ data: { enrolled, switchedOn, availability: [], accesses: [] } })

const PAGES = ['Feed Stock', 'Feed Orders']

describe('App navigation', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  it.each([
    ['not enrolled', () => answer(false, false)],
    ['enrolled only', () => answer(false)],
    ['unanswered', () => http.get.mockRejectedValue(new Error('Network Error'))],
  ])('keeps the inventory pages when feed access is %s', async (_, arrange) => {
    arrange()
    const wrapper = await mountApp('/feed-stock')
    for (const page of [...PAGES, 'Suppliers', 'INVENTORY']) expect(wrapper.text()).toContain(page)
    expect(replace).not.toHaveBeenCalled()
  })

  it('hides stock and orders, but not suppliers, once switched on', async () => {
    answer(true)
    const wrapper = await mountApp()
    for (const page of PAGES) expect(wrapper.text()).not.toContain(page)
    // Suppliers are also the fish seed vendors
    expect(wrapper.text()).toContain('Suppliers')
    expect(wrapper.text()).toContain('INVENTORY')
    expect(wrapper.text()).toContain('Batches')
    expect(replace).not.toHaveBeenCalled()
  })

  it('stays on suppliers once switched on', async () => {
    answer(true)
    await mountApp('/suppliers')
    expect(replace).not.toHaveBeenCalled()
  })

  it.each(['/feed-stock', '/feed-orders'])('leaves %s once switched on', async (path) => {
    answer(true)
    await mountApp(path)
    expect(replace).toHaveBeenCalledWith('/')
  })
})
