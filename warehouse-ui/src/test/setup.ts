import { beforeEach, vi } from 'vitest'

// Keycloak is never started in tests
vi.mock('@/plugins/keycloak', () => ({
  keycloak: {
    authenticated: true,
    token: 'mock-token',
    tokenParsed: { realm_access: { roles: ['warehouse-admin'] } },
    updateToken: vi.fn().mockResolvedValue(true),
    login: vi.fn(),
    logout: vi.fn(),
  },
  authState: { failed: false },
  default: { install: vi.fn() },
}))

// Vuetify measures elements; happy-dom has no ResizeObserver
class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver = globalThis.ResizeObserver ?? ResizeObserverStub

// Vuetify's dialogs place themselves in the visual viewport, which happy-dom lacks
if (!('visualViewport' in globalThis)) {
  const viewport = Object.assign(new EventTarget(), {
    width: 1024, height: 768, offsetLeft: 0, offsetTop: 0, pageLeft: 0, pageTop: 0, scale: 1,
  })
  Object.defineProperty(globalThis, 'visualViewport', { value: viewport, configurable: true })
}

// Frozen writes are kept in session storage; each test starts with a new session
beforeEach(() => {
  sessionStorage.clear()
})
