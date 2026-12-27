<template>
  <WriteDialog
    title="Write off advance"
    action="Write off"
    done="Advance written off"
    :write="write"
    :valid="amount.trim() !== '' && error === null && reason.trim() !== ''"
    :body="() => ({ amount: parseRupees(amount), reason: reason.trim() })"
    :request="writeOffAdvance(employee.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      {{ employee.name }} owes {{ rupees(employee.advanceBalance) }}. What you write off is not asked for any more.
    </p>
    <AmountField v-model="amount" :error="error" />
    <v-text-field v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { parseRupees, rupees } from '@/api/format'
import type { Employee, WriteOffRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import { amountError, amountText } from '../../expenses/expenseForm'
import { writeOffAdvance } from '../api/payApi'

const props = defineProps<{ employee: Employee }>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite('advances.write-off')
write.begin(props.employee.id)
const unanswered = write.frozenRequest() as WriteOffRequest | null
const amount = ref(amountText(unanswered?.amount ?? props.employee.advanceBalance))
const reason = ref(unanswered?.reason ?? '')

const error = computed(() => amountError(amount.value)
  ?? ((parseRupees(amount.value) ?? 0) > props.employee.advanceBalance
    ? `Only ${rupees(props.employee.advanceBalance)} is owed` : null))
</script>
