import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { createPinia } from 'pinia'
import { createApp } from 'vue'

import App from './App.vue'
import { startApp } from './bootstrap'
import vuetify from './plugins/vuetify'

const queryClient = new QueryClient()

const app = createApp(App)

app.use(createPinia())
app.use(vuetify)
app.use(VueQueryPlugin, { queryClient })

// Keycloak signs the user in before anything is shown
startApp(app).then(() => {
  app.mount('#app')
}).catch(() => {
  console.error('Failed to start the app')
})
