import Keycloak from 'keycloak-js'
import { type App, reactive } from 'vue'

const keycloak = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || 'https://sso.aqua-grow.cloud/',
  realm: 'aqua-grow',
  clientId: 'aqua-grow-warehouse',
})

/** Whether signing in failed, so the app can say so rather than refuse access. */
export const authState = reactive({ failed: false })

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
      authState.failed = true
    }
  },
  keycloak,
}

export { keycloak }
