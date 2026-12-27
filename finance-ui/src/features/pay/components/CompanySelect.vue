<template>
  <v-select
    v-model="companyId"
    :items="options"
    label="Paid through"
    :error-messages="companies.isError.value ? 'Service companies could not be loaded' : []"
    variant="outlined"
    density="compact"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { useCompanies } from '../../companies/api/companiesApi'

/** Null for a worker paid directly */
const companyId = defineModel<string | null>({ required: true })

const companies = useCompanies()
const options = computed(() => [
  { value: null, title: 'Paid directly' },
  ...(companies.data.value ?? []).map(({ id, name }) => ({ value: id, title: name })),
])
</script>
