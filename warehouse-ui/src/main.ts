import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { createPinia } from 'pinia'
import { createApp } from 'vue'

import App from './App.vue'
import keycloakPlugin from './plugins/keycloak'
import vuetify from './plugins/vuetify'
import router from './router'

const queryClient = new QueryClient()

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(vuetify)
app.use(VueQueryPlugin, { queryClient })

// Keycloak signs the user in before anything is shown
keycloakPlugin.install(app).then(() => {
  app.mount('#app')
}).catch(() => {
  console.error('Failed to install Keycloak plugin')
})
