<template>
  <WriteDialog
    title="Review copied expense"
    action="Save type"
    done="Type saved"
    :write="write"
    :valid="type !== null"
    :body="() => ({ type, detail: detail.trim() || null })"
    :request="reviewExpense(expense.id)"
    @close="$emit('close')"
    @saved="$emit('saved', $event)"
  >
    <p class="mb-1">{{ formatDay(expense.date) }}, {{ rupees(expense.amount) }}</p>
    <p v-if="expense.description" class="mb-1">{{ expense.description }}</p>
    <p class="text-body-2 text-grey-darken-1 mb-4">Labels in the farm app: {{ oldLabels(expense) || 'none' }}</p>
    <v-select v-model="type" :items="TYPE_OPTIONS" label="Type" variant="outlined" density="compact" />
    <v-text-field v-model="detail" label="Detail" :maxlength="255" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import { formatDay, rupees } from '@/api/format'
import { type Expense, EXPENSE_TYPES, type ExpenseDetail, type ExpenseType, type ReviewRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { reviewExpense } from '../api/expensesApi'
import { oldLabels } from '../expenseForm'

const props = defineProps<{ expense: Expense }>()
defineEmits<{ close: []; saved: [detail: ExpenseDetail] }>()

const TYPE_OPTIONS = Object.entries(EXPENSE_TYPES).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite('expenses.review')
write.begin(props.expense.id)
const unanswered = write.frozenRequest() as ReviewRequest | null
const type = ref<ExpenseType | null>(unanswered?.type ?? props.expense.type)
const detail = ref(unanswered?.detail ?? props.expense.detail ?? '')
</script>
