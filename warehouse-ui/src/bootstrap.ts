import type { App } from 'vue'

import keycloakPlugin from './plugins/keycloak'
import { createAppRouter } from './router'

/** Adds sign-in and routing to the app. Resolves when the app is ready to be mounted. */
export async function startApp(app: App): Promise<void> {
  await keycloakPlugin.install(app)
  app.use(createAppRouter())
}
