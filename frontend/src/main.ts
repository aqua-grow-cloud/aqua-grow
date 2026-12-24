import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { startApp } from './bootstrap'
import vuetify from './plugins/vuetify'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import './style.css'

const queryClient = new QueryClient()

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(vuetify)
app.use(VueQueryPlugin, { queryClient })

// Wait for Keycloak before mounting
startApp(app).then(() => {
    app.mount('#app')
}).catch(() => {
    console.error("Failed to start the app")
})
