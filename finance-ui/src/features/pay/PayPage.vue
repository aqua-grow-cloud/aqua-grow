<template>
  <v-container fluid>
    <PageHeader title="Employees and pay">
      <template #actions>
        <v-btn data-test="add-employee" variant="text" size="small" @click="dialog = { kind: 'add' }">Add employee</v-btn>
        <v-btn data-test="pay-run" color="primary" variant="flat" size="small" to="/pay/run">Pay run</v-btn>
      </template>
    </PageHeader>

    <v-alert
      v-for="(month, index) in unanswered"
      :key="month"
      :data-test="`unanswered-${index}`"
      type="warning"
      variant="tonal"
      class="mb-4"
    >
      Finance did not answer when you confirmed the pay for {{ formatMonth(month) }}. It may have been recorded. Finish it
      here rather than entering it again.
      <template #append><v-btn size="small" variant="outlined" :to="payRun(month)">Finish</v-btn></template>
    </v-alert>

    <v-alert v-if="error" type="error" variant="tonal" class="mb-4">{{ errorMessage(error) }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="isFetching" indeterminate color="primary" />
      <p v-if="employees?.length === 0" class="text-center text-grey py-6">No employees yet</p>
      <div v-for="employee in shown" :key="employee.id" :data-test="`row-${employee.id}`" class="pa-3 border-b">
        <v-row dense align="center">
          <v-col cols="12" md="4">
            <span class="font-weight-medium">{{ employee.name }}</span>
            <span class="d-block text-body-2 text-grey-darken-1">
              {{ [employee.role, leaving(employee)].filter(Boolean).join(', ') }}
            </span>
          </v-col>
          <v-col cols="7" md="3" class="text-body-2">{{ arrangementText(employee) }}</v-col>
          <v-col cols="5" md="2" class="text-right">
            {{ rupees(employee.monthlySalary) }}
            <span v-if="employee.advanceBalance !== 0" class="d-block text-caption text-warning-darken-2">
              {{ rupees(employee.advanceBalance) }} advance
            </span>
          </v-col>
          <v-col cols="12" md="3" class="text-right">
            <v-btn :data-test="`advance-${employee.id}`" size="small" variant="text" @click="dialog = { kind: 'advance', employee }">
              Give advance
            </v-btn>
            <v-btn :data-test="`open-${employee.id}`" size="small" variant="tonal" color="primary" :to="`/pay/employees/${employee.id}`">
              Open
            </v-btn>
          </v-col>
        </v-row>
      </div>
    </v-card>
    <v-switch
      v-if="hasLeft"
      v-model="showLeft"
      data-test="show-left"
      label="Show those who left"
      color="primary"
      density="compact"
      hide-details
    />

    <EmployeeDialog v-if="dialog?.kind === 'add'" @close="finish()" @saved="finish()" />
    <AdvanceDialog v-else-if="dialog?.kind === 'advance'" :employee="dialog.employee" @close="finish()" @saved="finish()" />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDay, formatMonth, rupees, today } from '@/api/format'
import type { Employee } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { useRefreshExpenses } from '../expenses/api/expensesApi'
import { CONFIRM, useEmployees } from './api/payApi'
import AdvanceDialog from './components/AdvanceDialog.vue'
import EmployeeDialog from './components/EmployeeDialog.vue'
import { arrangementText, payRun } from './payForm'

const { data: employees, error, isFetching } = useEmployees()

// Someone who left but still owes an advance must not be forgotten
const isPast = (employee: Employee) =>
  employee.leftOn !== null && employee.leftOn < today() && employee.advanceBalance === 0
const showLeft = ref(false)
const hasLeft = computed(() => employees.value?.some(isPast) ?? false)
const shown = computed(() => employees.value?.filter((employee) => showLeft.value || !isPast(employee)) ?? [])

const leaving = ({ leftOn }: Employee) =>
  leftOn && `${leftOn < today() ? 'Left' : 'Leaves'} ${formatDay(leftOn)}`

/** The months of runs that were sent and may or may not be recorded. */
const listUnanswered = () => unansweredWrites(CONFIRM).map(({ scope }) => scope)
const unanswered = ref(listUnanswered())
// An answer that comes after all refreshes the employees
watch(isFetching, () => { unanswered.value = listUnanswered() })

const dialog = ref<{ kind: 'add' } | { kind: 'advance'; employee: Employee } | null>(null)
const refresh = useRefreshExpenses()

/** After a write, or a form closed without an answer: shows fresh figures. */
async function finish() {
  dialog.value = null
  await refresh()
}
</script>
