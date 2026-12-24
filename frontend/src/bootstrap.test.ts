import { describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'

// The real sign-in plugin and router: their order is what is tested
vi.unmock('@/plugins/keycloak')
vi.unmock('vue-router')

describe('startApp', () => {
  it('leaves no sign-in fragment in the address, so it can be used as a redirect again', async () => {
    window.history.replaceState(null, '', '/ponds#state=abc&code=def')
    // Imported after the address is set: the router reads the address when it is created
    const { keycloak } = await import('./plugins/keycloak')
    const { startApp } = await import('./bootstrap')
    // As keycloak-js does with the callback: removes the fragment from the address
    vi.spyOn(keycloak, 'init').mockImplementation(async () => {
      window.history.replaceState(window.history.state, '', window.location.pathname)
      return true
    })
    const app = createApp({ render: () => null })

    await startApp(app)
    await app.config.globalProperties.$router.isReady()

    expect(window.location.hash).toBe('')
    expect(window.location.pathname).toBe('/ponds')
  })
})
