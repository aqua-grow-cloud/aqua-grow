<template>
  <v-row v-if="enrolled" class="mt-4">
    <v-col cols="12">
      <v-card class="rounded-lg" elevation="2">
        <v-card-title class="py-4 px-6">Warehouse feed access</v-card-title>
        <v-divider></v-divider>
        <v-card-text>
          <v-alert v-if="!reachable" type="warning" variant="tonal" density="compact" class="mb-4">
            The feed warehouse cannot be reached.
          </v-alert>
          <v-alert v-else-if="companyStatus === 'SUSPENDED'" type="info" variant="tonal" density="compact" class="mb-4">
            Your company's warehouse feeding is suspended.
          </v-alert>
          <p v-else-if="accesses.length === 0" class="mb-4">This batch has not asked the warehouse for feed yet.</p>

          <v-table v-if="accesses.length" density="compact" class="mb-4">
            <thead>
              <tr>
                <th>Status</th>
                <th>Feed types</th>
                <th>Daily maximum</th>
                <th>Valid</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="access in accesses" :key="access.id">
                <td>
                  <v-chip size="x-small" variant="tonal" :color="stateOf(access).color">{{ stateOf(access).label }}</v-chip>
                  <span v-if="access.closing" class="ml-2 text-caption">closing</span>
                </td>
                <td>{{ (access.feedTypes?.length ? access.feedTypes : access.requestedFeedTypes).join(', ') }}</td>
                <td>{{ access.maxKgPerDay ?? access.expectedKgPerDay }} kg{{ access.maxKgPerDay == null ? ' asked' : '' }}</td>
                <td>{{ access.validFrom ?? access.requestedFrom }} to {{ access.validTo ?? access.requestedTo }}</td>
              </tr>
            </tbody>
          </v-table>

          <v-btn v-if="canRequest" color="primary" @click="openDialog">Request feed access</v-btn>
        </v-card-text>
      </v-card>
    </v-col>

    <v-dialog v-model="dialog" max-width="520px">
      <v-card>
        <v-card-title>Request feed access</v-card-title>
        <v-card-text>
          <v-alert v-if="refusal" type="error" variant="tonal" density="compact" class="mb-4">{{ refusal }}</v-alert>
          <v-form @submit.prevent="submit">
            <v-combobox
              v-model="form.feedTypes"
              :items="availability.map(a => a.feedType)"
              label="Feed types"
              multiple
              chips
              variant="outlined"
              density="compact"
            ></v-combobox>
            <v-text-field
              v-model.number="form.expectedKgPerDay"
              label="Expected kg per day"
              type="number"
              variant="outlined"
              density="compact"
            ></v-text-field>
            <v-text-field v-model="form.validFrom" label="From" type="date" variant="outlined" density="compact"></v-text-field>
            <v-text-field v-model="form.validTo" label="To" type="date" variant="outlined" density="compact"></v-text-field>
            <v-card-actions>
              <v-spacer></v-spacer>
              <v-btn variant="text" type="button" @click="dialog = false">Cancel</v-btn>
              <v-btn color="primary" type="submit" :disabled="!isValid">Send request</v-btn>
            </v-card-actions>
          </v-form>
        </v-card-text>
      </v-card>
    </v-dialog>
  </v-row>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useActionKey } from '@/composables/useActionKey'
import { useApiAction } from '@/composables/useApiAction'
import { useFeedAccess, useRequestFeedAccess, type FeedAccess, type FeedAccessRequest } from '../api/feedAccess'

const props = defineProps<{ batchId: string; batchStatus?: string }>()

const { enrolled, reachable, companyStatus, availability, accesses } = useFeedAccess(props.batchId)

// The warehouse takes one open request per batch
const canRequest = computed(() =>
  reachable.value && companyStatus.value !== 'SUSPENDED' && props.batchStatus !== 'Completed'
  && !accesses.value.some(a => a.status === 'PENDING' || (a.status === 'APPROVED' && !a.expired)))

const STATES: Record<FeedAccess['status'], { label: string; color: string }> = {
  PENDING: { label: 'Pending', color: 'warning' },
  APPROVED: { label: 'Approved', color: 'success' },
  REJECTED: { label: 'Rejected', color: 'error' },
  REVOKED: { label: 'Revoked', color: 'error' },
  CLOSED: { label: 'Closed', color: 'grey' },
}
const stateOf = (access: FeedAccess) =>
  access.status === 'APPROVED' && access.expired ? { label: 'Expired', color: 'grey' } : STATES[access.status]

const dialog = ref(false)
const form = ref({ feedTypes: [] as string[], expectedKgPerDay: 0, validFrom: '', validTo: '' })
const isValid = computed(() =>
  form.value.feedTypes.length > 0 && form.value.expectedKgPerDay > 0 && !!form.value.validFrom && !!form.value.validTo)

const requestMutation = useRequestFeedAccess()
const requestKey = useActionKey()
const { execute: submit, error } = useApiAction(
  async () => {
    const data: FeedAccessRequest = { batchId: props.batchId, ...form.value }
    await requestKey.send(data, idempotencyKey => requestMutation.mutateAsync({ data, idempotencyKey }))
    dialog.value = false
  },
  { successMessage: 'Feed access requested' },
)
const refusal = computed(() => error.value?.response?.data?.message)

function openDialog() {
  error.value = null
  dialog.value = true
}
</script>
