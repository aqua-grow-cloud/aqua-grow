import Keycloak from 'keycloak-js'
import type { App } from 'vue'

const keycloak = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || 'https://sso.aqua-grow.cloud/',
  realm: 'aqua-grow',
  clientId: 'aqua-grow-warehouse',
})

export default {
  install: async (app: App) => {
    try {
      await keycloak.init({
        onLoad: 'login-required',
        checkLoginIframe: false,
        pkceMethod: 'S256',
      })
      app.provide('keycloak', keycloak)
    } catch (error) {
      console.error('Keycloak init failed', error)
    }
  },
  keycloak,
}

export { keycloak }
