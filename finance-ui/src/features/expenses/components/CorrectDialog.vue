<template>
  <WriteDialog
    title="Correct expense"
    action="Correct"
    done="Expense corrected"
    :write="write"
    :valid="isComplete(form, mayBeNegative) && reason.trim() !== ''"
    :body="() => ({ expense: toRequest(form), reason: reason.trim() })"
    :request="correctExpense(expense.id)"
    @close="$emit('close')"
    @saved="$emit('saved', $event)"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      The entry stays in the history. Its payments move to the corrected one.
    </p>
    <ExpenseFields v-model="form" :may-be-negative="mayBeNegative" />
    <v-text-field v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import type { CorrectionRequest, Expense, ExpenseDetail } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { correctExpense } from '../api/expensesApi'
import { isComplete, toForm, toRequest } from '../expenseForm'
import ExpenseFields from './ExpenseFields.vue'

const props = defineProps<{ expense: Expense }>()
defineEmits<{ close: []; saved: [detail: ExpenseDetail] }>()

// Old records from the farm app or a file can be negative; typed ones cannot
const mayBeNegative = props.expense.source === 'IMPORT'

const write = useIdempotentWrite('expenses.correct')
write.begin(props.expense.id)
const unanswered = write.frozenRequest() as CorrectionRequest | null
const form = ref(toForm(unanswered?.expense ?? props.expense))
const reason = ref(unanswered?.reason ?? '')
</script>
