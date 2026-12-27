<template>
  <v-container fluid>
    <PageHeader :title="renewed ? 'Renew lease' : 'New lease'"><template #actions /></PageHeader>
    <v-progress-linear v-if="old.isLoading.value" indeterminate color="primary" />
    <v-alert v-if="old.error.value" type="error" variant="tonal">{{ errorMessage(old.error.value) }}</v-alert>
    <LeaseForm
      v-if="!needsOld || old.data.value"
      :scope="scope"
      :prefilled="old.data.value ? renewalOf(old.data.value) : emptyLease()"
    />
  </v-container>
</template>

<script setup lang="ts">
import { useRoute } from 'vue-router'

import { errorMessage } from '@/api/client'
import PageHeader from '@/components/PageHeader.vue'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { CONFIRM, useLease } from './api/leasesApi'
import LeaseForm from './components/LeaseForm.vue'
import { emptyLease, renewalOf, scopeOf } from './leaseForm'

const { renew } = useRoute().query
const renewed = typeof renew === 'string' ? renew : null
// Each renewal is its own form: an unanswered lease must not stand in for another
const scope = scopeOf(renewed)
/** An unanswered lease is filled in from what was sent */
const needsOld = renewed !== null && !unansweredWrites(CONFIRM).some((write) => write.scope === scope)
const old = useLease(renewed ?? '', needsOld)
</script>
