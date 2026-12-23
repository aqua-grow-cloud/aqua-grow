import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

import { authState, keycloak } from '@/plugins/keycloak'
import { mountPage } from '@/test/mountPage'
import App from './App.vue'

async function router() {
  const memoryRouter = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:path(.*)*', component: { template: '<div data-test="page" />' } }],
  })
  await memoryRouter.push('/')
  return memoryRouter
}

let wrapper: VueWrapper | undefined

afterEach(() => {
  wrapper?.unmount()
  keycloak.tokenParsed = { realm_access: { roles: ['warehouse-admin'] } }
  authState.failed = false
})

describe('App', () => {
  it("tells a user without warehouse-admin they don't have access, and shows no screen", async () => {
    keycloak.tokenParsed = { realm_access: { roles: ['admin'] } }
    wrapper = await mountPage(App, [await router()])

    expect(document.body.textContent).toContain("You don't have access to the warehouse.")
    expect(document.body.querySelector('[data-test="page"]')).toBeNull()
    expect(document.body.textContent).not.toContain('Suppliers')
  })

  it('shows the screens to the operator', async () => {
    wrapper = await mountPage(App, [await router()])

    expect(document.body.querySelector('[data-test="page"]')).not.toBeNull()
    for (const screen of ['Usage', 'Access requests', 'Stock', 'Orders', 'Suppliers', 'Companies']) {
      expect(document.body.textContent).toContain(screen)
    }
  })

  it('shows wh-operator the orders and no other screen', async () => {
    keycloak.tokenParsed = { realm_access: { roles: ['wh-operator'] } }
    const memoryRouter = await router()
    wrapper = await mountPage(App, [memoryRouter])
    await flushPromises()

    expect(memoryRouter.currentRoute.value.path).toBe('/orders')
    expect(document.body.textContent).toContain('Orders')
    for (const screen of ['Usage', 'Access requests', 'Suppliers', 'Companies']) {
      expect(document.body.textContent).not.toContain(screen)
    }
  })

  it('says the sign-in failed when Keycloak could not start, not that access is refused', async () => {
    authState.failed = true
    keycloak.tokenParsed = undefined
    wrapper = await mountPage(App, [await router()])

    expect(document.body.textContent).toContain('Sign-in failed')
    expect(document.body.textContent).not.toContain("You don't have access to the warehouse.")
    expect(document.body.querySelector('[data-test="page"]')).toBeNull()
  })

  it('forgets unanswered writes on sign-out', async () => {
    sessionStorage.setItem('warehouse-ui.write.stock.adjust.s1', JSON.stringify({ key: 'k', body: '{}' }))
    wrapper = await mountPage(App, [await router()])

    document.body.querySelector<HTMLElement>('[data-test="sign-out"]')!.click()

    expect(sessionStorage.getItem('warehouse-ui.write.stock.adjust.s1')).toBeNull()
    expect(keycloak.logout).toHaveBeenCalled()
  })
})
