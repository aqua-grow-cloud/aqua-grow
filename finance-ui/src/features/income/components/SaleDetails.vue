<template>
  <v-dialog :model-value="true" max-width="560" scrollable @update:model-value="$emit('close')">
    <v-card>
      <v-card-title>Sale, {{ rupees(sale.amount) }}</v-card-title>
      <v-card-text>
        <p v-for="[label, value] in facts" :key="label" class="mb-1">
          <span class="text-grey-darken-1">{{ label }}:</span> {{ value }}
        </p>
      </v-card-text>
      <v-card-actions>
        <v-btn data-test="correct-sale" variant="text" color="primary" :href="farmHarvestLink(sale.id)">
          Correct in the farm app
        </v-btn>
        <v-spacer />
        <v-btn variant="text" @click="$emit('close')">Close</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { usePonds } from '@/api/farm'
import { formatDay, rupees } from '@/api/format'
import type { Sale } from '@/api/types'
import { farmHarvestLink } from '../api/salesApi'

const props = defineProps<{ sale: Sale; buyer: string; batch: string; weight: string }>()
defineEmits<{ close: [] }>()

const ponds = usePonds()

/** What is known about the sale. A pond that cannot be named is left out. */
const facts = computed(() => [
  ['Date', props.sale.date ? formatDay(props.sale.date) : null],
  ['Buyer', props.buyer],
  ['Batch', props.batch],
  ['Pond', ponds.data.value?.find((pond) => pond.id === props.sale.pondId)?.name],
  ['Weight', props.weight],
].filter((fact): fact is [string, string] => Boolean(fact[1])))
</script>
