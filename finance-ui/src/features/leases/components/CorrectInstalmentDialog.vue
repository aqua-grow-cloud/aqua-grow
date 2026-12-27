<template>
  <WriteDialog
    title="Correct instalment"
    action="Correct instalment"
    done="Instalment corrected"
    :write="write"
    :valid="form.dueDate !== '' && form.amount.trim() !== '' && error === null && reason.trim() !== ''"
    :body="() => ({ expenseId: expense.id, instalment: toInstalmentRequest(form), reason: reason.trim() })"
    :request="correctInstalment(instalment.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      The lease's total changes with it, and its payments stay. Enter 0 if nothing is owed.
    </p>
    <v-text-field v-model="form.dueDate" label="Due on" type="date" max="9999-12-31" variant="outlined" density="compact" />
    <AmountField v-model="form.amount" :error="error" />
    <BatchSelect v-model="form.batch" />
    <v-text-field v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { parseRupees, rupees } from '@/api/format'
import type { Instalment, InstalmentCorrectionRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import BatchSelect from '../../expenses/components/BatchSelect.vue'
import { amountError } from '../../expenses/expenseForm'
import { correctInstalment } from '../api/leasesApi'
import { type InstalmentForm, toInstalmentForm, toInstalmentRequest } from '../leaseForm'

const props = defineProps<{ instalment: Instalment }>()
defineEmits<{ close: []; saved: [] }>()

const { expense } = props.instalment

const write = useIdempotentWrite('leases.correct-instalment')
write.begin(props.instalment.id)
const unanswered = write.frozenRequest() as InstalmentCorrectionRequest | null
const form = ref<InstalmentForm>(toInstalmentForm(unanswered?.instalment ?? { ...expense, dueDate: expense.date }))
const reason = ref(unanswered?.reason ?? '')

const error = computed(() => {
  const amount = parseRupees(form.value.amount)
  if (amount !== null && amount >= 0 && amount < expense.settled) {
    return `${rupees(expense.settled)} is already paid`
  }
  return amount === 0 ? null : amountError(form.value.amount)
})
</script>
