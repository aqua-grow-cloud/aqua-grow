<template>
  <WriteDialog
    title="Add expense"
    action="Add expense"
    done="Expense added"
    :write="write"
    :valid="isComplete(form)"
    :body="() => toRequest(form)"
    :request="enterExpense"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <ExpenseFields v-model="form" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import type { ExpenseRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { ENTER, enterExpense } from '../api/expensesApi'
import { emptyForm, type ExpenseForm, isComplete, toForm, toRequest } from '../expenseForm'
import ExpenseFields from './ExpenseFields.vue'

const props = defineProps<{
  /** What a link filled in */
  prefilled?: ExpenseForm
  /** The unanswered expense to finish */
  scope?: string
}>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite(ENTER)
// Each link is its own form: an unanswered one must not stand in for another
write.begin(props.scope ?? (props.prefilled ? JSON.stringify(props.prefilled) : 'new'))
const unanswered = write.frozenRequest() as ExpenseRequest | null
const form = ref<ExpenseForm>(unanswered ? toForm(unanswered) : props.prefilled ?? emptyForm())
</script>
