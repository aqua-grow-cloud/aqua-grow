import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

import { authState, keycloak } from '@/plugins/keycloak'
import { mountPage } from '@/test/mountPage'
import App from './App.vue'

async function routerAt(path: string) {
  const memoryRouter = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:path(.*)*', component: { template: '<div data-test="page" />' } }],
  })
  await memoryRouter.push(path)
  return memoryRouter
}

const PAY_SCREENS = ['Employees and pay', 'Service companies']
const SCREENS = ['Overview', 'Income', 'Expenses', 'Leases', 'Reports']

let wrapper: VueWrapper | undefined

afterEach(() => {
  wrapper?.unmount()
  keycloak.tokenParsed = { realm_access: { roles: ['Manager'] } }
  authState.failed = false
})

describe('App', () => {
  it("tells an operator they don't have access, and shows no screen", async () => {
    keycloak.tokenParsed = { realm_access: { roles: ['Operator'] } }
    wrapper = await mountPage(App, [await routerAt('/')])

    expect(document.body.textContent).toContain("You don't have access to finance.")
    expect(document.body.querySelector('[data-test="page"]')).toBeNull()
    expect(document.body.textContent).not.toContain('Leases')
  })

  it('shows a manager every screen', async () => {
    wrapper = await mountPage(App, [await routerAt('/')])

    expect(document.body.querySelector('[data-test="page"]')).not.toBeNull()
    for (const screen of [...SCREENS, ...PAY_SCREENS]) {
      expect(document.body.textContent).toContain(screen)
    }
  })

  it.each([undefined, 'main'])('has Income after Overview, whether the parent company is %s', async (parent) => {
    keycloak.tokenParsed = { realm_access: { roles: ['Manager'] }, parent_tenant_id: parent }
    wrapper = await mountPage(App, [await routerAt('/')])

    const titles = [...document.body.querySelectorAll('nav .v-list--nav .v-list-item-title')]
      .map((title) => title.textContent)
    expect(titles.slice(0, 2)).toEqual(['Overview', 'Income'])
  })

  it('marks the menu entry a page belongs to', async () => {
    wrapper = await mountPage(App, [await routerAt('/leases/l1')])

    const marked = [...document.body.querySelectorAll('.v-list-item--active')].map((entry) => entry.textContent)
    expect(marked).toEqual(['Leases'])
  })

  it('shows the manager of a branch no pay screens, by menu or by address', async () => {
    keycloak.tokenParsed = { realm_access: { roles: ['Manager'] }, parent_tenant_id: 'main' }
    const memoryRouter = await routerAt('/pay')
    wrapper = await mountPage(App, [memoryRouter])
    await flushPromises()

    for (const screen of SCREENS) {
      expect(document.body.textContent).toContain(screen)
    }
    for (const screen of PAY_SCREENS) {
      expect(document.body.textContent).not.toContain(screen)
    }
    expect(memoryRouter.currentRoute.value.path).toBe('/')
  })

  it.each(['/pay/run', '/pay/employees/w1', '/service-companies/bills/new'])(
    'sends the manager of a branch from %s to the overview', async (path) => {
      keycloak.tokenParsed = { realm_access: { roles: ['Manager'] }, parent_tenant_id: 'main' }
      const memoryRouter = await routerAt(path)
      wrapper = await mountPage(App, [memoryRouter])
      await flushPromises()

      expect(memoryRouter.currentRoute.value.path).toBe('/')
    })

  it('says the sign-in failed when Keycloak could not start, not that access is refused', async () => {
    authState.failed = true
    keycloak.tokenParsed = undefined
    wrapper = await mountPage(App, [await routerAt('/')])

    expect(document.body.textContent).toContain('Sign-in failed')
    expect(document.body.textContent).not.toContain("You don't have access to finance.")
    expect(document.body.querySelector('[data-test="page"]')).toBeNull()
  })

  it('forgets unanswered writes on sign-out', async () => {
    sessionStorage.setItem('finance-ui.write.expenses.pay.e1', JSON.stringify({ key: 'k', body: '{}' }))
    wrapper = await mountPage(App, [await routerAt('/')])

    document.body.querySelector<HTMLElement>('[data-test="sign-out"]')!.click()

    expect(sessionStorage.getItem('finance-ui.write.expenses.pay.e1')).toBeNull()
    expect(keycloak.logout).toHaveBeenCalled()
  })
})
