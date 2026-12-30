<template>
  <WriteDialog
    title="Mark as paid in full"
    action="Mark as paid in full"
    done="Payments recorded"
    :write="write"
    :valid="sales.length > 0 && method !== null && (ownDate || date !== '')"
    :body="() => ({ ...shown, method, date: ownDate ? null : date })"
    :request="send"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="mb-4">{{ summary }}</p>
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

import { isUnknownOutcome } from '@/api/client'
import { rupees, sumRupees, today } from '@/api/format'
import { PAYMENT_METHODS, type PayInFullRequest, type PaymentMethod, type Sale } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { PAY_IN_FULL, payInFull } from '../api/salesApi'

/** The ticked harvests, all with money owed, as the list has them now */
const props = defineProps<{ sales: Sale[] }>()
/** Refused: what is owed may no longer be what the list says */
const emit = defineEmits<{ close: []; saved: []; refused: [] }>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite(PAY_IN_FULL)
write.begin()
const unanswered = write.frozenRequest() as PayInFullRequest | null
const method = ref<PaymentMethod | null>(unanswered?.method ?? null)
const ownDate = ref(unanswered !== null && unanswered.date === null)
const date = ref(unanswered?.date ?? today())

/** What the dialog speaks of: an unanswered group, which may not be the one ticked now, else the ticked harvests. */
const shown = computed(() => {
  if (write.frozen.value) {
    const { harvestIds, expectedTotal } = write.frozenRequest() as PayInFullRequest
    return { harvestIds, expectedTotal }
  }
  return {
    harvestIds: props.sales.map((sale) => sale.id),
    expectedTotal: sumRupees(...props.sales.map((sale) => sale.due)),
  }
})

const summary = computed(() => {
  const { harvestIds: { length }, expectedTotal } = shown.value
  return `${length} ${length === 1 ? 'harvest' : 'harvests'}, ${rupees(expectedTotal)} in all`
})

async function send(key: string, body: string) {
  try {
    return await payInFull(key, body)
  } catch (error) {
    if (!isUnknownOutcome(error)) {
      emit('refused')
    }
    throw error
  }
}
</script>
