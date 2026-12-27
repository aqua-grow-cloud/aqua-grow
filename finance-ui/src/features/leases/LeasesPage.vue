<template>
  <v-container fluid>
    <PageHeader title="Leases">
      <template #actions>
        <v-btn data-test="add-lease" color="primary" variant="flat" prepend-icon="mdi-plus" size="small" to="/leases/new">
          Add lease
        </v-btn>
      </template>
    </PageHeader>

    <v-alert
      v-for="(write, index) in unanswered"
      :key="write.scope"
      :data-test="`unanswered-${index}`"
      type="warning"
      variant="tonal"
      class="mb-4"
    >
      Finance did not answer when you confirmed the lease from {{ write.lease.owner }}, {{ rupees(write.lease.total) }}.
      It may have been recorded. Finish it here rather than entering it again.
      <template #append>
        <v-btn size="small" variant="outlined" :to="formOf(write.scope)">Finish</v-btn>
      </template>
    </v-alert>

    <v-alert v-if="error" type="error" variant="tonal" class="mb-4">{{ errorMessage(error) }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="isFetching" indeterminate color="primary" />
      <p v-if="leases?.length === 0" class="text-center text-grey py-6">No leases yet</p>
      <template v-else-if="smAndDown">
        <div v-for="lease in leases ?? []" :key="lease.id" :data-test="`row-${lease.id}`" class="pa-3 border-b">
          <div class="d-flex justify-space-between ga-2 font-weight-medium">
            <span>{{ lease.owner }}</span>
            <span class="text-no-wrap">{{ rupees(lease.total) }}</span>
          </div>
          <div class="d-flex justify-space-between align-start ga-2 text-body-2 text-grey-darken-1">
            <span>{{ pondNames(lease) }}</span>
            <LeaseStatusChip :lease="lease" />
          </div>
          <div class="text-body-2">{{ formatDay(lease.start) }} to {{ formatDay(lease.end) }}</div>
          <div class="text-body-2">{{ rupees(lease.settled) }} paid, {{ rupees(lease.due) }} left</div>
          <div class="d-flex flex-wrap justify-end">
            <v-btn :data-test="`renew-${lease.id}`" size="small" variant="text" :to="renewalForm(lease.id)">Renew</v-btn>
            <v-btn :data-test="`open-${lease.id}`" size="small" variant="tonal" color="primary" :to="`/leases/${lease.id}`">
              Open
            </v-btn>
          </div>
        </div>
      </template>
      <v-table v-else-if="leases" density="comfortable">
        <thead>
          <tr>
            <th>Owner</th>
            <th>Ponds</th>
            <th>Dates</th>
            <th class="text-right">Total</th>
            <th class="text-right">Paid</th>
            <th class="text-right">Left</th>
            <th>Status</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="lease in leases" :key="lease.id" :data-test="`row-${lease.id}`">
            <td>{{ lease.owner }}</td>
            <td>{{ pondNames(lease) }}</td>
            <td>{{ formatDay(lease.start) }} to {{ formatDay(lease.end) }}</td>
            <td class="text-right text-no-wrap">{{ rupees(lease.total) }}</td>
            <td class="text-right text-no-wrap">{{ rupees(lease.settled) }}</td>
            <td class="text-right text-no-wrap">{{ rupees(lease.due) }}</td>
            <td><LeaseStatusChip :lease="lease" /></td>
            <td class="text-right text-no-wrap">
              <v-btn :data-test="`renew-${lease.id}`" size="small" variant="text" :to="renewalForm(lease.id)">Renew</v-btn>
              <v-btn :data-test="`open-${lease.id}`" size="small" variant="tonal" color="primary" :to="`/leases/${lease.id}`">
                Open
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>
  </v-container>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useDisplay } from 'vuetify'

import { errorMessage } from '@/api/client'
import { formatDay, rupees } from '@/api/format'
import type { LeaseRequest } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { CONFIRM, useLeases } from './api/leasesApi'
import LeaseStatusChip from './components/LeaseStatusChip.vue'
import { formOf, pondNames, renewalForm } from './leaseForm'

/** Too narrow for the table */
const { smAndDown } = useDisplay()

const { data: leases, error, isFetching } = useLeases()

/** Leases that were sent and may or may not be recorded. */
const listUnanswered = () => unansweredWrites(CONFIRM)
  .map(({ scope, body }) => ({ scope, lease: body as LeaseRequest }))
const unanswered = ref(listUnanswered())
// An answer that comes after all refreshes the leases
watch(isFetching, () => { unanswered.value = listUnanswered() })
</script>
