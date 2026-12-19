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
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table density="comfortable">
        <thead>
          <tr>
            <th>Company</th>
            <th>Batch</th>
            <th>Asked for</th>
            <th>Granted</th>
            <th>Status</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!isLoading && rows.length === 0">
            <td colspan="6" class="text-center text-grey py-6">No requests</td>
          </tr>
          <tr v-for="item in rows" :key="item.id">
            <td>
              <div class="font-weight-medium">{{ item.companyName || item.companyId }}</div>
              <div class="text-caption text-grey">{{ item.companyId }}</div>
            </td>
            <td>
              <div>{{ item.batchName }}</div>
              <div class="text-caption text-grey">{{ item.pondNames.join(', ') }}</div>
            </td>
            <td>
              <div>{{ item.requestedFeedTypes.join(', ') }}</div>
              <div class="text-caption">
                {{ formatKg(item.expectedKgPerDay) }} kg/day, {{ item.requestedFrom }} to {{ item.requestedTo }}
              </div>
            </td>
            <td>
              <template v-if="item.maxKgPerDay !== null">
                <div>{{ item.feedTypes.join(', ') }}</div>
                <div class="text-caption">
                  up to {{ formatKg(item.maxKgPerDay) }} kg/day, {{ item.validFrom }} to {{ item.validTo }}
                </div>
              </template>
              <span v-else class="text-grey">-</span>
            </td>
            <td>
              <v-chip :color="statusColor(item)" size="small" label>{{ statusLabel(item) }}</v-chip>
              <div v-if="item.status === 'APPROVED'" class="text-caption text-grey mt-1">
                {{ item.tokenIssued ? 'Collected by Aqua Grow' : 'Not yet collected' }}
              </div>
            </td>
            <td class="text-right text-no-wrap">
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
                  size="small"
                  color="error"
                  variant="outlined"
                  :disabled="busy"
                  @click="reject(item)"
                >
                  Reject
                </v-btn>
              </template>
              <v-btn
                v-if="item.status === 'APPROVED' && !item.expired"
                :data-test="`revoke-${item.id}`"
                size="small"
                color="error"
                variant="outlined"
                :disabled="busy"
                @click="revoke(item)"
              >
                Revoke
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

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
import { formatKg, parseNumber } from '@/api/format'
import type { Access, AccessStatus } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import { approveAccess, rejectAccess, revokeAccess, useAccessList, useRefreshAccess } from './api/accessApi'

const status = ref<AccessStatus | 'ALL'>('PENDING')
const filter = computed<AccessStatus | null>(() => (status.value === 'ALL' ? null : status.value))

const { data, isLoading, error } = useAccessList(filter)
const refresh = useRefreshAccess()

const rows = computed(() => data.value ?? [])
const loadError = computed(() => (error.value ? errorMessage(error.value) : null))

const approveAction = useApiAction(approveAccess, { successMessage: 'Access approved' })
const rejectAction = useApiAction(rejectAccess, { successMessage: 'Request rejected' })
const revokeAction = useApiAction(revokeAccess, { successMessage: 'Access revoked' })
const busy = computed(() => approveAction.pending.value || rejectAction.pending.value || revokeAction.pending.value)

const approveDialog = ref(false)
const selected = ref<Access | null>(null)
const form = ref({ feedTypes: [] as string[], maxKgPerDay: '' as string | number, validFrom: '', validTo: '' })

const canApprove = computed(() => form.value.feedTypes.length > 0
  && (parseNumber(form.value.maxKgPerDay) ?? 0) > 0
  && Boolean(form.value.validFrom) && Boolean(form.value.validTo))

function statusLabel(item: Access): string {
  return item.status === 'APPROVED' && item.expired ? 'EXPIRED' : item.status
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
