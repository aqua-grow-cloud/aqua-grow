<template>
  <v-row dense>
    <v-col cols="12" sm="6">
      <v-text-field v-model="form.date" label="Date" type="date" :max="today()" variant="outlined" density="compact" />
    </v-col>
    <v-col cols="12" sm="6">
      <AmountField v-model="form.amount" :error="amountError(form.amount, mayBeNegative)" />
    </v-col>
    <v-col cols="12" sm="6">
      <v-select v-model="form.type" :items="TYPE_OPTIONS" label="Type" variant="outlined" density="compact" />
    </v-col>
    <v-col cols="12" sm="6">
      <v-text-field v-model="form.detail" label="Detail" :maxlength="255" variant="outlined" density="compact" />
    </v-col>
    <v-col v-if="hint" cols="12">
      <v-alert data-test="type-hint" type="info" variant="tonal" density="compact" class="mb-4">
        Normally created from <router-link :to="hint.to">{{ hint.page }}</router-link>. Entering it here too would count
        it twice.
      </v-alert>
    </v-col>
    <v-col cols="12" sm="6">
      <v-select
        v-model="form.batch"
        :items="batchOptions"
        label="Belongs to"
        :error-messages="batches.isError.value ? 'Batches could not be loaded' : []"
        variant="outlined"
        density="compact"
      />
    </v-col>
    <v-col cols="12" sm="6">
      <v-text-field v-model="form.payee" label="Paid to" :maxlength="255" variant="outlined" density="compact" />
    </v-col>
    <v-col cols="12">
      <v-text-field v-model="form.description" label="Description" variant="outlined" density="compact" />
    </v-col>
  </v-row>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { useBatches } from '@/api/batches'
import { today } from '@/api/format'
import { EXPENSE_TYPES, type ExpenseType } from '@/api/types'
import { keycloak } from '@/plugins/keycloak'
import { isBranch } from '@/plugins/roles'
import { amountError, type BatchChoice, type ExpenseForm } from '../expenseForm'
import AmountField from './AmountField.vue'

defineProps<{ mayBeNegative?: boolean }>()
const form = defineModel<ExpenseForm>({ required: true })

const TYPE_OPTIONS = Object.entries(EXPENSE_TYPES).map(([value, title]) => ({ value, title }))

const batches = useBatches()
const batchOptions = computed(() => {
  const choices: BatchChoice[] = (batches.data.value ?? []).map(({ id, name }) => ({ id, name }))
  const chosen = form.value.batch
  // A batch that is not in the list, such as one from a file, stays available
  if (chosen && !choices.some(({ id, name }) => id === chosen.id && name === chosen.name)) {
    choices.unshift(chosen)
  }
  return [
    { title: 'Whole farm', value: null },
    ...choices.map((batch) => ({ title: batch.name, value: batch })),
  ]
})

/** The pages that make these expenses; a branch has no pay pages. */
const NORMALLY_FROM: Partial<Record<ExpenseType, { page: string; to: string; mainAccountOnly?: boolean }>> = {
  LEASE: { page: 'Leases', to: '/leases' },
  SALARY: { page: 'Employees and pay', to: '/pay', mainAccountOnly: true },
  SERVICE_COMPANY: { page: 'Service companies', to: '/service-companies', mainAccountOnly: true },
}
const hint = computed(() => {
  const from = form.value.type ? NORMALLY_FROM[form.value.type] : undefined
  return from?.mainAccountOnly && isBranch(keycloak.tokenParsed) ? undefined : from
})
</script>
