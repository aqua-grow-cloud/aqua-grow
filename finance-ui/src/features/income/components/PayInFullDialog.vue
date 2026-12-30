<template>
  <WriteDialog
    title="Mark as paid in full"
    action="Mark as paid in full"
    done="Payments recorded"
    :write="write"
    :valid="sales.length > 0 && method !== null && (ownDate || date !== '')"
    :body="() => ({ harvestIds: sales.map((sale) => sale.id), method, date: ownDate ? null : date })"
    :request="payInFull"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="mb-4">{{ chosen }}</p>
    <v-select v-model="method" :items="METHOD_OPTIONS" label="Method" variant="outlined" density="compact" />
    <v-radio-group v-model="ownDate" aria-label="Date of the payments" density="compact" hide-details class="mb-3">
      <v-radio label="One date for all" :value="false" />
      <v-radio label="Each harvest's own date" :value="true" data-test="own-date" />
    </v-radio-group>
    <v-text-field
      v-if="!ownDate"
      v-model="date"
      label="Paid on"
      type="date"
      :max="today()"
      variant="outlined"
      density="compact"
    />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { rupees, sumRupees, today } from '@/api/format'
import { PAYMENT_METHODS, type PayInFullRequest, type PaymentMethod, type Sale } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { PAY_IN_FULL, payInFull } from '../api/salesApi'

/** The ticked harvests, all with money owed */
const props = defineProps<{ sales: Sale[] }>()
defineEmits<{ close: []; saved: [] }>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite(PAY_IN_FULL)
write.begin()
const unanswered = write.frozenRequest() as PayInFullRequest | null
const method = ref<PaymentMethod | null>(unanswered?.method ?? null)
const ownDate = ref(unanswered !== null && unanswered.date === null)
const date = ref(unanswered?.date ?? today())

/** How many harvests, and their sum where it is known: an unanswered group may not be the one ticked now. */
const chosen = computed(() => {
  const ids = unanswered?.harvestIds ?? props.sales.map((sale) => sale.id)
  const known = props.sales.length === ids.length && props.sales.every((sale) => ids.includes(sale.id))
  const count = `${ids.length} ${ids.length === 1 ? 'harvest' : 'harvests'}`
  return known ? `${count}, ${rupees(sumRupees(...props.sales.map((sale) => sale.due)))} in all` : count
})
</script>
