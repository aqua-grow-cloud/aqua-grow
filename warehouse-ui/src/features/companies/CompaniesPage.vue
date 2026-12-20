<template>
  <v-container fluid>
    <PageHeader title="Companies">
      <template #actions>
        <v-btn
          data-test="enrol"
          color="primary"
          variant="flat"
          prepend-icon="mdi-plus"
          size="small"
          class="text-capitalize font-weight-bold"
          @click="openEnrol()"
        >
          Enrol company
        </v-btn>
      </template>
    </PageHeader>

    <p class="text-body-2 text-grey-darken-1 mb-4">
      An enrolled company may ask for feed access while it still feeds from its own stock. Switched on, it feeds
      from the warehouse. Suspended, it is back on its own stock and its requests are refused. A company that asked
      to enrol waits until you approve or reject it.
    </p>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table>
        <thead>
          <tr>
            <th>Name</th>
            <th>Tenant id</th>
            <th>Status</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!isLoading && companies.length === 0">
            <td colspan="4" class="text-center text-grey py-6">No companies enrolled</td>
          </tr>
          <tr v-for="company in companies" :key="company.companyId">
            <td class="font-weight-medium">{{ company.name }}</td>
            <td class="text-grey-darken-1">{{ company.companyId }}</td>
            <td>
              <v-chip :color="statusColor(company.status)" size="small" label>{{ statusLabel(company.status) }}</v-chip>
            </td>
            <td class="text-right text-no-wrap">
              <template v-if="company.status === 'REQUESTED'">
                <v-btn
                  :data-test="`approve-${company.companyId}`"
                  size="small"
                  color="success"
                  variant="flat"
                  class="mr-2"
                  :disabled="busy"
                  @click="approve(company)"
                >
                  Approve
                </v-btn>
                <v-btn
                  :data-test="`reject-${company.companyId}`"
                  size="small"
                  color="error"
                  variant="outlined"
                  :disabled="busy"
                  @click="reject(company)"
                >
                  Reject
                </v-btn>
              </template>
              <v-btn
                v-if="company.status === 'ENROLLED'"
                :data-test="`switch-on-${company.companyId}`"
                size="small"
                color="success"
                variant="flat"
                class="mr-2"
                :disabled="busy"
                @click="switchOn(company)"
              >
                Switch on
              </v-btn>
              <v-btn
                v-if="company.status === 'ENROLLED' || company.status === 'ACTIVE'"
                :data-test="`suspend-${company.companyId}`"
                size="small"
                color="error"
                variant="outlined"
                :disabled="busy"
                @click="suspend(company)"
              >
                Suspend
              </v-btn>
              <v-btn
                v-else-if="company.status === 'SUSPENDED' || company.status === 'REJECTED'"
                :data-test="`re-enrol-${company.companyId}`"
                size="small"
                color="primary"
                variant="outlined"
                :disabled="busy"
                @click="openEnrol(company)"
              >
                Re-enrol
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <v-dialog v-model="enrolDialog" max-width="480">
      <v-card>
        <v-card-title>{{ reEnrolling ? 'Re-enrol company' : 'Enrol company' }}</v-card-title>
        <v-card-text>
          <p v-if="reEnrolling" class="text-body-2 mb-4">
            It comes back as enrolled, on its own stock, until you switch it on again.
          </p>
          <v-text-field
            v-model="form.companyId"
            label="Tenant id"
            hint="The company's tenant id in Aqua Grow (its parent tenant, if it has one)"
            persistent-hint
            :readonly="reEnrolling"
            variant="outlined"
            density="compact"
            class="mb-3"
          />
          <v-text-field v-model="form.name" label="Name" variant="outlined" density="compact" />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" :disabled="enrolAction.pending.value" @click="enrolDialog = false">Cancel</v-btn>
          <v-btn
            data-test="confirm-enrol"
            color="primary"
            variant="flat"
            :loading="enrolAction.pending.value"
            :disabled="enrolAction.pending.value || !form.companyId.trim() || !form.name.trim()"
            @click="enrol"
          >
            {{ reEnrolling ? 'Re-enrol' : 'Enrol' }}
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import type { Company, CompanyStatus } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import {
  approveCompany, enrolCompany, rejectCompany, suspendCompany, switchOnCompany, useCompanies, useRefreshCompanies,
} from './api/companiesApi'

const { data, isLoading, error } = useCompanies()
const refresh = useRefreshCompanies()
const companies = computed(() => data.value ?? [])
const loadError = computed(() => (error.value ? errorMessage(error.value) : null))

const enrolAction = useApiAction(enrolCompany, { successMessage: 'Company enrolled' })
const switchOnAction = useApiAction(switchOnCompany, { successMessage: 'Company switched on' })
const suspendAction = useApiAction(suspendCompany, { successMessage: 'Company suspended' })
const approveAction = useApiAction(approveCompany, { successMessage: 'Company enrolled' })
const rejectAction = useApiAction(rejectCompany, { successMessage: 'Request rejected' })
const busy = computed(() => switchOnAction.pending.value || suspendAction.pending.value
  || approveAction.pending.value || rejectAction.pending.value)

const enrolDialog = ref(false)
const reEnrolling = ref(false)
const form = ref({ companyId: '', name: '' })

function statusLabel(status: CompanyStatus): string {
  switch (status) {
    case 'ACTIVE': return 'Switched on'
    case 'ENROLLED': return 'Enrolled'
    case 'REQUESTED': return 'Requested'
    case 'REJECTED': return 'Rejected'
    default: return 'Suspended'
  }
}

function statusColor(status: CompanyStatus): string {
  switch (status) {
    case 'ACTIVE': return 'success'
    case 'ENROLLED': return 'info'
    case 'REQUESTED': return 'warning'
    case 'REJECTED': return 'grey'
    default: return 'error'
  }
}

function openEnrol(company?: Company) {
  reEnrolling.value = Boolean(company)
  form.value = { companyId: company?.companyId ?? '', name: company?.name ?? '' }
  enrolDialog.value = true
}

async function enrol() {
  const result = await enrolAction.execute({ companyId: form.value.companyId.trim(), name: form.value.name.trim() })
  if (result) {
    enrolDialog.value = false
    await refresh()
  }
}

async function approve(company: Company) {
  if (busy.value || !confirm(`Approve ${company.name}? It may then ask for feed access.`)) {
    return
  }
  if (await approveAction.execute(company.companyId)) {
    await refresh()
  }
}

async function reject(company: Company) {
  if (busy.value || !confirm(`Reject the request from ${company.name}?`)) {
    return
  }
  if (await rejectAction.execute(company.companyId)) {
    await refresh()
  }
}

async function switchOn(company: Company) {
  if (switchOnAction.pending.value
    || !confirm(`Switch ${company.name} on? Its farms will draw feed from the warehouse instead of their own stock.`)) {
    return
  }
  if (await switchOnAction.execute(company.companyId)) {
    await refresh()
  }
}

async function suspend(company: Company) {
  if (suspendAction.pending.value
    || !confirm(`Suspend ${company.name}? It goes back to its own stock and its requests are refused.`)) {
    return
  }
  if (await suspendAction.execute(company.companyId)) {
    await refresh()
  }
}
</script>
