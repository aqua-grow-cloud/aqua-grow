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
                <td>{{ access.maxKgPerDay ?? access.expectedKgPerDay }} kg {{ access.maxKgPerDay == null ? 'asked' : `(${bagsText(access.maxKgPerDay)})` }}</td>
                <td>
                  {{ formatDay(access.validFrom ?? access.requestedFrom) }} to {{ formatDay(access.validTo ?? access.requestedTo) }}
                  <span v-if="endsSoon(access)" class="ml-2 text-warning font-weight-medium">{{ endsSoon(access) }}</span>
                </td>
              </tr>
            </tbody>
          </v-table>

          <template v-if="newest">
            <p v-for="note in notesOn(newest)" :key="note" class="mb-4">{{ note }}</p>
          </template>

          <v-btn v-if="toChange" color="primary" @click="openChange(toChange)">Extend or change</v-btn>
          <v-btn v-if="canRequest" color="primary" @click="openDialog">Request feed access</v-btn>
        </v-card-text>
      </v-card>
    </v-col>

    <ChangeAccessDialog
      v-if="changing"
      v-model="changeDialog"
      :access="changing"
      :feed-types="availability.map(a => a.feedType)"
    />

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
import { daysUntil, formatDay } from '../feedDates'
import { bagsText } from '../feedUnits'
import ChangeAccessDialog from './ChangeAccessDialog.vue'

const props = defineProps<{ batchId: string; batchStatus?: string }>()

const { enrolled, reachable, companyStatus, availability, accesses } = useFeedAccess(props.batchId)

// The one the batch feeds from: the api lists the newest first
const newest = computed(() => accesses.value[0])

const canAsk = computed(() =>
  reachable.value && companyStatus.value !== 'SUSPENDED' && props.batchStatus !== 'Completed')

// The warehouse takes one open request per batch, and none while the current access can still be extended
const canRequest = computed(() => canAsk.value
  && !accesses.value.some(a => a.status === 'PENDING')
  && !(newest.value?.status === 'APPROVED' && (!newest.value.expired || newest.value.changeable)))

/** The access to extend or change, if there is one. */
const toChange = computed(() => canAsk.value && newest.value?.changeable && !newest.value.closing ? newest.value : undefined)
const changeDialog = ref(false)
// Kept from opening on: when the warehouse goes away the list is empty, and the open form must stay to be sent again
const changing = ref<FeedAccess | null>(null)

function openChange(access: FeedAccess) {
  changing.value = access
  changeDialog.value = true
}

/** 'Ends in 6 days' in the last week. */
function endsSoon(access: FeedAccess): string | null {
  if (access.id !== newest.value?.id || access.status !== 'APPROVED' || access.expired || !access.validTo) return null
  const days = daysUntil(access.validTo)
  if (days > 7) return null
  return days <= 0 ? 'Ends today' : `Ends in ${days} ${days === 1 ? 'day' : 'days'}`
}

/** What the farm should know about an approved access beyond its terms. */
function notesOn(access: FeedAccess): string[] {
  if (access.status !== 'APPROVED') return []
  const notes: string[] = []
  if (access.expired && access.drawable && access.validTo && access.lateEntryUntil) {
    const end = formatDay(access.validTo)
    notes.push(`Ended ${end}. You can enter feeding up to ${end} until ${formatDay(access.lateEntryUntil)}.`)
  }
  const change = access.latestChange
  if (change?.status === 'PENDING') {
    const added = change.askedFeedTypes.filter(type => !access.feedTypes?.includes(type))
    notes.push(`Change requested: ${change.askedMaxKgPerDay} kg a day (${bagsText(change.askedMaxKgPerDay)}), `
      + `to ${formatDay(change.askedValidTo)}${added.length ? `, with ${added.join(', ')}` : ''}. `
      + 'Waiting for the warehouse.'
      + (access.drawable && !access.expired && access.maxKgPerDay != null
        ? ` You can keep collecting ${bagsText(access.maxKgPerDay)} a day.` : ''))
  }
  if (change?.status === 'DECLINED' && change.decidedAt) {
    notes.push(`Change declined on ${formatDay(change.decidedAt)}. Your access is unchanged.`)
  }
  return notes
}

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
