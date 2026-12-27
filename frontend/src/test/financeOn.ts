import { flushPromises, mount } from '@vue/test-utils'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { createPinia, setActivePinia } from 'pinia'
import { vi } from 'vitest'
import type { Component } from 'vue'
import { keycloak } from '@/plugins/keycloak'
import { vuetifyStubs } from '@/test/vuetifyStubs'

export const FINANCE = 'https://finance.test'
export const FINANCE_APP = 'https://money.test'

/** The settings that make the farm app read expenses from finance; `vi.unstubAllEnvs()` takes them back. */
export function switchFinanceOn() {
  vi.stubEnv('VITE_FINANCE_URL', FINANCE)
  vi.stubEnv('VITE_FINANCE_APP_URL', `${FINANCE_APP}/`)
}

/** Who is signed in, by the roles on their login. */
export function signInAs(...roles: string[]) {
  Object.assign(keycloak.tokenParsed!, { realm_access: { roles } })
}

export const entry = (changes: object = {}) => ({
  id: 'x1', date: '2026-12-20', type: 'SEED', detail: 'Rohu', amount: 12000.5, settled: 0, due: 12000.5,
  status: 'UNPAID', description: 'Fingerlings', payee: null, batchId: 'b1', batchName: 'Batch one', source: 'ENTERED',
  ...changes,
})

export const summary = { spent: 124500, settled: 84500, due: 40000, upcoming: 592350 }

export interface Request { url: string; method?: string; background?: boolean }

/** Answers by the end of the address; anything not named is an empty list. An Error is thrown. */
export function answers(byPath: Record<string, unknown>) {
  return async (request: Request): Promise<unknown> => {
    const path = Object.keys(byPath).find((end) => request.url.endsWith(end))
    const answer = path ? byPath[path] : []
    if (answer instanceof Error) throw answer
    return answer
  }
}

const slot = { template: '<div><slot /></div>' }

/** Mounts a component with Vuetify stubs and its own query client that does not wait between retries. */
export async function mountMoney(component: Component, options: { props?: object; stubs?: object } = {}) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(component, {
    props: options.props as Record<string, unknown>,
    global: {
      plugins: [pinia, [VueQueryPlugin, { queryClient: new QueryClient({ defaultOptions: { queries: { retryDelay: 0 } } }) }]],
      stubs: {
        ...vuetifyStubs,
        'v-container': slot, 'v-tabs': slot, 'v-tab': slot, 'v-window': slot, 'v-window-item': slot,
        'v-expand-transition': slot, 'v-tooltip': true, 'v-chart': true,
        'v-snackbar': { props: ['modelValue'], template: '<div v-if="modelValue"><slot /><slot name="actions" /></div>' },
        'v-btn': { props: ['href'], template: '<component :is="href ? \'a\' : \'button\'" :href="href"><slot /></component>' },
        'v-data-table-server': { mounted() { (this as unknown as { $emit: (n: string, o: object) => void }).$emit('update:options', {}) }, template: '<div />' },
        'v-data-table': {
          props: ['items', 'headers'],
          template: '<table><tr v-for="item in items" :key="item.id"><td v-for="h in headers" :key="h.key">'
            + '<slot :name="`item.${h.key}`" :item="item">{{ item[h.key] }}</slot></td></tr></table>',
        },
        PageHeader: { props: ['title', 'actionLabel'], template: '<header>{{ title }} <button v-if="actionLabel">{{ actionLabel }}</button></header>' },
        ...options.stubs,
      },
    },
  })
  for (let i = 0; i < 6; i++) {
    await flushPromises()
    await new Promise((done) => setTimeout(done, 0))
  }
  return wrapper
}
