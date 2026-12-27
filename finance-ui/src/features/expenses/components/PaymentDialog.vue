<template>
  <WriteDialog
    title="Record payment"
    action="Record payment"
    done="Payment recorded"
    :write="write"
    :valid="date !== '' && method !== null && amount.trim() !== '' && error === null"
    :body="() => ({ date, method, amount: parseRupees(amount) })"
    :request="payExpense(expense.id)"
    @close="$emit('close')"
    @saved="$emit('saved', $event)"
  >
    <p class="mb-4">{{ EXPENSE_TYPES[expense.type] }}, {{ formatDay(expense.date) }}: {{ rupees(expense.due) }} due</p>
    <AmountField v-model="amount" :error="error" />
    <v-select v-model="method" :items="METHOD_OPTIONS" label="Method" variant="outlined" density="compact" />
    <v-text-field v-model="date" label="Paid on" type="date" :max="today()" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { formatDay, parseRupees, rupees, today } from '@/api/format'
import {
  type Expense, EXPENSE_TYPES, type ExpenseDetail, PAYMENT_METHODS, type PaymentMethod, type PaymentRequest,
} from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { payExpense } from '../api/expensesApi'
import { amountError, amountText } from '../expenseForm'
import AmountField from './AmountField.vue'

const props = defineProps<{ expense: Expense }>()
defineEmits<{ close: []; saved: [detail: ExpenseDetail] }>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite('expenses.pay')
write.begin(props.expense.id)
const unanswered = write.frozenRequest() as PaymentRequest | null
const date = ref(unanswered?.date ?? today())
const method = ref<PaymentMethod | null>(unanswered?.method ?? null)
const amount = ref(amountText(unanswered?.amount ?? props.expense.due))

const error = computed(() => {
  const { due } = props.expense
  const wrong = amountError(amount.value, due < 0)
  const typed = parseRupees(amount.value)
  if (wrong || typed === null) {
    return wrong
  }
  if (due < 0 && typed >= 0) {
    return 'This expense is negative, so its payment must be negative too'
  }
  return Math.abs(typed) > Math.abs(due) ? `Only ${rupees(due)} is due` : null
})
</script>
