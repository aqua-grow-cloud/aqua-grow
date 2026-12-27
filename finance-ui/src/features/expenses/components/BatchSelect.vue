<template>
  <v-select
    v-model="batch"
    :items="options"
    label="Belongs to"
    :error-messages="batches.isError.value ? 'Batches could not be loaded' : []"
    variant="outlined"
    density="compact"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { useBatches } from '@/api/farm'
import type { BatchChoice } from '../expenseForm'

/** Null for the whole farm */
const batch = defineModel<BatchChoice | null>({ required: true })

const batches = useBatches()
const options = computed(() => {
  const choices: BatchChoice[] = (batches.data.value ?? []).map(({ id, name }) => ({ id, name }))
  const chosen = batch.value
  // A batch that is not in the list, such as one from a file, stays available
  if (chosen && !choices.some(({ id, name }) => id === chosen.id && name === chosen.name)) {
    choices.unshift(chosen)
  }
  return [
    { title: 'Whole farm', value: null },
    ...choices.map((choice) => ({ title: choice.name, value: choice })),
  ]
})
</script>
