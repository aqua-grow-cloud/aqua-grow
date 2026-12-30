<template>
  <v-row dense class="mb-2">
    <v-col v-for="card in cards" :key="card.label" cols="6" md="3">
      <v-card variant="flat" class="rounded-lg pa-3 fill-height">
        <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
        <div class="text-h6">{{ card.value === undefined ? '-' : rupees(card.value) }}</div>
        <div v-if="card.note" class="text-caption text-grey-darken-1">{{ card.note }}</div>
      </v-card>
    </v-col>
  </v-row>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { rupees } from '@/api/format'
import type { ExpenseSummary } from '@/api/types'

const props = defineProps<{
  summary: ExpenseSummary | undefined
  /** Where Spent is shown already */
  withoutSpent?: boolean
}>()

const cards = computed(() => [
  ...(props.withoutSpent ? [] : [{ label: 'Spent', value: props.summary?.spent }]),
  { label: 'Settled', value: props.summary?.settled },
  { label: 'Due', value: props.summary?.due },
  { label: 'Upcoming lease', value: props.summary?.upcoming, note: 'Dated after today, paid or not' },
])
</script>
