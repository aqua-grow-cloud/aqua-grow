<template>
  <v-app>
    <template v-if="mayUse">
      <v-navigation-drawer v-model="drawer" color="#0F172A" theme="dark" :mobile-breakpoint="960" width="240">
        <v-list-item class="py-4 px-4">
          <template #prepend>
            <v-avatar color="primary" size="32" class="mr-2">
              <span class="text-white font-weight-bold">AG</span>
            </v-avatar>
          </template>
          <v-list-item-title class="text-subtitle-1 font-weight-bold text-white">Finance</v-list-item-title>
        </v-list-item>

        <v-divider class="border-opacity-10 mb-4" />

        <v-list density="compact" nav class="px-2">
          <v-list-item
            v-for="screen in screens"
            :key="screen.to"
            rounded="lg"
            :prepend-icon="screen.icon"
            :title="screen.title"
            :to="screen.to"
            :exact="screen.to === '/'"
            :active="route.path.startsWith(`${screen.to}/`) || undefined"
            active-class="bg-primary text-white"
          />
        </v-list>

        <template #append>
          <v-divider class="border-opacity-10" />
          <v-list-item class="pa-4">
            <v-list-item-title class="text-body-2 text-white">{{ userName }}</v-list-item-title>
            <template #append>
              <v-btn data-test="sign-out" icon="mdi-logout" variant="text" size="small" color="grey" title="Sign out" aria-label="Sign out" @click="logout" />
            </template>
          </v-list-item>
        </template>
      </v-navigation-drawer>

      <v-app-bar color="surface" elevation="0" class="border-b">
        <v-app-bar-nav-icon color="grey-darken-1" @click="drawer = !drawer" />
        <v-app-bar-title class="text-body-1">Aqua Grow Finance</v-app-bar-title>
      </v-app-bar>

      <v-main>
        <router-view v-if="!hidden" />
      </v-main>
    </template>

    <v-main v-else-if="authState.failed">
      <v-container class="fill-height justify-center">
        <v-card variant="outlined" class="pa-8 text-center" max-width="480">
          <v-icon size="48" color="error" class="mb-4">mdi-alert-circle-outline</v-icon>
          <div class="text-h6 mb-2">Sign-in failed</div>
          <p class="text-body-2 text-grey-darken-1 mb-6">The sign-in service could not be reached. Try again.</p>
          <v-btn variant="outlined" @click="retrySignIn">Try again</v-btn>
        </v-card>
      </v-container>
    </v-main>

    <v-main v-else>
      <v-container class="fill-height justify-center">
        <v-card variant="outlined" class="pa-8 text-center" max-width="480">
          <v-icon size="48" color="grey" class="mb-4">mdi-lock-outline</v-icon>
          <div class="text-h6 mb-2">You don't have access to finance.</div>
          <p class="text-body-2 text-grey-darken-1 mb-6">Finance is for the farm's managers. Ask an administrator for the Manager role.</p>
          <v-btn variant="outlined" @click="logout">Sign out</v-btn>
        </v-card>
      </v-container>
    </v-main>

    <v-snackbar
      v-model="notifyStore.visible"
      :color="notifyStore.type === 'error' ? 'error' : 'success'"
      location="top right"
      :timeout="notifyStore.type === 'error' ? 8000 : 3000"
    >
      {{ notifyStore.message }}
      <template #actions>
        <v-btn variant="text" @click="notifyStore.clear">Close</v-btn>
      </template>
    </v-snackbar>
  </v-app>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { clearFrozenWrites } from '@/composables/useIdempotentWrite'
import { authState, keycloak } from '@/plugins/keycloak'
import { isBranch, mayUseFinance } from '@/plugins/roles'
import { useNotifyStore } from '@/stores/useNotifyStore'

const notifyStore = useNotifyStore()
const drawer = ref(true)

const route = useRoute()
const router = useRouter()

const mayUse = computed(() => !authState.failed && mayUseFinance(keycloak.tokenParsed))
const userName = computed(() => {
  const name = keycloak.tokenParsed?.preferred_username
  return typeof name === 'string' ? name : ''
})

const allScreens = [
  { title: 'Overview', icon: 'mdi-view-dashboard-outline', to: '/' },
  { title: 'Income', icon: 'mdi-cash-plus', to: '/income' },
  { title: 'Expenses', icon: 'mdi-receipt-text-outline', to: '/expenses' },
  { title: 'Leases', icon: 'mdi-file-sign', to: '/leases' },
  { title: 'Employees and pay', icon: 'mdi-account-cash-outline', to: '/pay', mainAccountOnly: true },
  { title: 'Service companies', icon: 'mdi-account-hard-hat-outline', to: '/service-companies', mainAccountOnly: true },
  { title: 'Reports', icon: 'mdi-table-large', to: '/reports' },
]

const screens = computed(() => allScreens.filter((screen) => !screen.mainAccountOnly || !isBranch(keycloak.tokenParsed)))

/** Whether this address belongs to a screen the user does not have. */
const hidden = computed(() => allScreens.some((screen) => !screens.value.includes(screen)
  && (screen.to === route.path || route.path.startsWith(`${screen.to}/`))))

watch(hidden, (isHidden) => {
  if (mayUse.value && isHidden) {
    router.replace('/')
  }
}, { immediate: true })

function retrySignIn() {
  window.location.reload()
}

function logout() {
  // Unanswered writes are this user's: the next user starts clean
  clearFrozenWrites()
  // Never the current URL: after login it carries the callback fragment, which Keycloak refuses as a redirect
  keycloak.logout({ redirectUri: `${window.location.origin}/` })
}
</script>
