<template>
  <v-container fluid>
    <PageHeader title="Feed access requests" />

    <v-btn-toggle v-model="status" mandatory density="compact" variant="outlined" color="primary" class="mb-4">
      <v-btn value="PENDING">Pending</v-btn>
      <v-btn value="APPROVED">Approved</v-btn>
      <v-btn value="REVOKED">Revoked</v-btn>
      <v-btn value="ALL">All</v-btn>
    </v-btn-toggle>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="loading" indeterminate color="primary" />
      <v-table density="comfortable">
        <thead>
          <tr>
            <th>Company, batch</th>
            <th>Feed</th>
            <th class="text-right">Max per day</th>
            <th class="text-right">Valid until</th>
            <th>Status</th>
            <th>Action</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!loading && rows.length === 0 && changes.length === 0">
            <td colspan="6" class="text-center text-grey py-6">No requests</td>
          </tr>
          <!-- Before the new requests: these batches are already feeding -->
          <AccessChangeRow
            v-for="change in changes"
            :key="change.id"
            :change="change"
            :busy="busy"
            @approve="changeId = change.id"
            @decline="decline(change)"
          />
          <!-- Pending rows show what was asked; decided rows what was granted -->
          <tr v-for="item in rows" :key="item.id" :data-test="`row-${item.id}`">
            <td>
              <div class="font-weight-medium">{{ item.companyName || item.companyId }}, {{ item.batchName }}</div>
              <div class="text-caption text-grey">{{ item.pondNames.join(', ') }}</div>
            </td>
            <td>{{ shown(item).feedTypes.join(', ') }}</td>
            <td class="text-right">{{ formatKg(shown(item).maxKgPerDay) }} kg</td>
            <td class="text-right text-no-wrap">{{ formatDay(shown(item).validTo) }}</td>
            <td>
              <v-chip data-test="status" :color="statusColor(item)" size="small" label>{{ statusLabel(item) }}</v-chip>
              <div v-if="item.status === 'APPROVED' && !item.expired" class="text-caption text-grey mt-1">
                {{ item.tokenIssued ? 'Collected by Aqua Grow' : 'Not yet collected' }}
              </div>
            </td>
            <td :data-test="`actions-${item.id}`" class="text-no-wrap">
              <template v-if="item.status === 'PENDING'">
                <v-btn
                  :data-test="`approve-${item.id}`"
                  size="small"
                  color="success"
                  variant="flat"
                  class="mr-2"
                  :disabled="busy"
                  @click="openApprove(item)"
                >
                  Approve
                </v-btn>
                <v-btn
                  :data-test="`reject-${item.id}`"
                  icon="mdi-close"
                  aria-label="Reject"
                  title="Reject"
                  size="small"
                  color="error"
                  variant="outlined"
                  :disabled="busy"
                  @click="reject(item)"
                />
              </template>
              <v-btn
                v-else-if="item.status === 'APPROVED' && (!item.expired || item.changeable)"
                :data-test="`revoke-${item.id}`"
                size="small"
                color="error"
                variant="outlined"
                :disabled="busy"
                @click="revoke(item)"
              >
                Revoke
              </v-btn>
              <span v-else class="text-grey">None</span>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <ApproveChangeDialog
      v-if="selectedChange"
      :key="selectedChange.id"
      :change="selectedChange"
      :busy="busy"
      @close="changeId = null"
      @approve="approveSelectedChange"
    />

    <v-dialog v-model="approveDialog" max-width="520">
      <v-card v-if="selected">
        <v-card-title>Approve feed for {{ selected.batchName }}</v-card-title>
        <v-card-subtitle>{{ selected.companyName || selected.companyId }}</v-card-subtitle>
        <v-card-text>
          <p class="text-body-2 mb-4">
            Asked for {{ formatKg(selected.expectedKgPerDay) }} kg/day from {{ selected.requestedFrom }}
            to {{ selected.requestedTo }}. You may grant less, not more.
          </p>
          <v-select
            v-model="form.feedTypes"
            :items="selected.requestedFeedTypes"
            label="Feed types"
            multiple
            chips
            variant="outlined"
            density="compact"
          />
          <v-text-field
            v-model="form.maxKgPerDay"
            label="Maximum kg per feeding date"
            type="number"
            min="0"
            variant="outlined"
            density="compact"
          />
          <v-row dense>
            <v-col cols="6">
              <v-text-field
                v-model="form.validFrom"
                label="Valid from"
                type="date"
                :min="selected.requestedFrom"
                :max="selected.requestedTo"
                variant="outlined"
                density="compact"
              />
            </v-col>
            <v-col cols="6">
              <v-text-field
                v-model="form.validTo"
                label="Valid to"
                type="date"
                :min="selected.requestedFrom"
                :max="selected.requestedTo"
                variant="outlined"
                density="compact"
              />
            </v-col>
          </v-row>
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" :disabled="approveAction.pending.value" @click="approveDialog = false">Cancel</v-btn>
          <v-btn
            data-test="confirm-approve"
            color="success"
            variant="flat"
            :loading="approveAction.pending.value"
            :disabled="approveAction.pending.value || !canApprove"
            @click="approve"
          >
            Approve
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDay, formatKg, parseNumber } from '@/api/format'
import type { Access, AccessChange, AccessChangeApproval, AccessStatus } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import { approveAccess, rejectAccess, revokeAccess, useAccessList, useRefreshAccess } from './api/accessApi'
import { approveChange, declineChange, useAccessChanges } from './api/accessChangesApi'
import AccessChangeRow from './components/AccessChangeRow.vue'
import ApproveChangeDialog from './components/ApproveChangeDialog.vue'

const status = ref<AccessStatus | 'ALL'>('PENDING')
const filter = computed<AccessStatus | null>(() => (status.value === 'ALL' ? null : status.value))

const { data, isLoading, error } = useAccessList(filter)
const refresh = useRefreshAccess()

const rows = computed(() => data.value ?? [])

// Only the Pending tab lists changes: decided ones show in the access itself
const listsChanges = computed(() => status.value === 'PENDING')
const { data: waiting, isLoading: changesLoading, error: changesError } = useAccessChanges(listsChanges)
const changes = computed(() => (listsChanges.value ? waiting.value ?? [] : []))

const loading = computed(() => isLoading.value || changesLoading.value)
const loadError = computed(() => {
  const failure = error.value ?? (listsChanges.value ? changesError.value : null)
  return failure ? errorMessage(failure) : null
})

const approveAction = useApiAction(approveAccess, { successMessage: 'Access approved' })
const rejectAction = useApiAction(rejectAccess, { successMessage: 'Request rejected' })
const revokeAction = useApiAction(revokeAccess, { successMessage: 'Access revoked' })
const approveChangeAction = useApiAction(approveChange, { successMessage: 'Change approved' })
const declineChangeAction = useApiAction(declineChange, { successMessage: 'Change declined' })
const busy = computed(() => [approveAction, rejectAction, revokeAction, approveChangeAction, declineChangeAction]
  .some((action) => action.pending.value))

// Looked up in the list, so that the dialog closes when the change is no longer waiting
const changeId = ref<string | null>(null)
const selectedChange = computed(() => changes.value.find((change) => change.id === changeId.value))

const approveDialog = ref(false)
const selected = ref<Access | null>(null)
const form = ref({ feedTypes: [] as string[], maxKgPerDay: '' as string | number, validFrom: '', validTo: '' })

const canApprove = computed(() => form.value.feedTypes.length > 0
  && (parseNumber(form.value.maxKgPerDay) ?? 0) > 0
  && Boolean(form.value.validFrom) && Boolean(form.value.validTo))

const STATUS_LABELS: Record<Access['status'], string> = {
  PENDING: 'Pending',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  REVOKED: 'Revoked',
  CLOSED: 'Closed',
}

function statusLabel(item: Access): string {
  return item.status === 'APPROVED' && item.expired ? 'Expired' : STATUS_LABELS[item.status]
}

/** What a row shows: the request while pending or refused, the grant once approved. */
function shown(item: Access) {
  return item.maxKgPerDay === null
    ? { feedTypes: item.requestedFeedTypes, maxKgPerDay: item.expectedKgPerDay, validTo: item.requestedTo }
    : { feedTypes: item.feedTypes, maxKgPerDay: item.maxKgPerDay, validTo: item.validTo }
}

function statusColor(item: Access): string {
  if (item.status === 'APPROVED') {
    return item.expired ? 'grey' : 'success'
  }
  switch (item.status) {
    case 'PENDING': return 'warning'
    case 'REJECTED': return 'error'
    case 'REVOKED': return 'error'
    default: return 'grey'
  }
}

function openApprove(item: Access) {
  selected.value = item
  form.value = {
    feedTypes: [...item.requestedFeedTypes],
    maxKgPerDay: item.expectedKgPerDay,
    validFrom: item.requestedFrom,
    validTo: item.requestedTo,
  }
  approveDialog.value = true
}

async function approve() {
  const item = selected.value
  const maxKgPerDay = parseNumber(form.value.maxKgPerDay)
  if (!item || maxKgPerDay === null) {
    return
  }
  const result = await approveAction.execute(item.id, {
    feedTypes: form.value.feedTypes,
    maxKgPerDay,
    validFrom: form.value.validFrom,
    validTo: form.value.validTo,
  })
  if (result) {
    approveDialog.value = false
    await refresh()
  }
}

async function reject(item: Access) {
  if (rejectAction.pending.value || !confirm(`Reject the request for ${item.batchName}?`)) {
    return
  }
  if (await rejectAction.execute(item.id)) {
    await refresh()
  }
}

async function approveSelectedChange(approval: AccessChangeApproval) {
  if (changeId.value === null || approveChangeAction.pending.value) {
    return
  }
  if (await approveChangeAction.execute(changeId.value, approval)) {
    changeId.value = null
  }
  // After a refusal too: the farm may have replaced the change
  await refresh()
}

async function decline(change: AccessChange) {
  if (declineChangeAction.pending.value
    || !confirm(`Decline the change for ${change.batchName}? Its access stays as it is.`)) {
    return
  }
  await declineChangeAction.execute(change.id)
  await refresh()
}

async function revoke(item: Access) {
  if (revokeAction.pending.value
    || !confirm(`Revoke ${item.batchName}'s access? It cannot draw feed again until a new request is approved.`)) {
    return
  }
  if (await revokeAction.execute(item.id)) {
    await refresh()
  }
}
</script>
