<template>
  <v-dialog :model-value="true" max-width="760" scrollable @update:model-value="$emit('close')">
    <v-card>
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-card-text v-if="error">
        <v-alert type="error" variant="tonal">{{ errorMessage(error) }}</v-alert>
      </v-card-text>
      <template v-if="data">
        <v-card-title class="d-flex align-center flex-wrap ga-2">
          {{ EXPENSE_TYPES[data.expense.type] }}, {{ rupees(data.expense.amount) }}
          <StatusChip :expense="data.expense" />
        </v-card-title>
        <v-card-text>
          <p v-for="[label, value] in facts" :key="label" class="mb-1">
            <span class="text-grey-darken-1">{{ label }}:</span> {{ value }}
          </p>

          <h3 class="text-subtitle-1 mt-4">Payments</h3>
          <p v-if="data.payments.length === 0" class="text-grey">No payments</p>
          <v-table v-else density="compact">
            <tbody>
              <tr v-for="payment in data.payments" :key="payment.id">
                <td class="text-no-wrap">{{ formatDay(payment.date) }}</td>
                <td>
                  {{ PAYMENT_METHODS[payment.method] }}
                  <span v-if="payment.reversalOf" class="text-grey-darken-1">taken back: {{ payment.reason }}</span>
                </td>
                <td class="text-right text-no-wrap">{{ rupees(payment.amount) }}</td>
                <td class="text-grey-darken-1">{{ payment.createdBy }}, {{ formatDateTime(payment.createdAt) }}</td>
                <td class="text-right">
                  <v-btn
                    v-if="live && !payment.reversed && !payment.reversalOf"
                    :data-test="`reverse-${payment.id}`"
                    size="small"
                    variant="text"
                    @click="$emit('reverse', payment)"
                  >
                    Reverse
                  </v-btn>
                </td>
              </tr>
            </tbody>
          </v-table>

          <h3 class="text-subtitle-1 mt-4">History</h3>
          <v-table density="compact">
            <tbody>
              <tr v-for="entry in data.history" :key="entry.id">
                <td>{{ KINDS[entry.kind] }}</td>
                <td>{{ EXPENSE_TYPES[entry.type] }}, {{ formatDay(entry.date) }}</td>
                <td class="text-right text-no-wrap">{{ rupees(entry.amount) }}</td>
                <td>{{ entry.reason }}</td>
                <td class="text-grey-darken-1">{{ entry.createdBy }}, {{ formatDateTime(entry.createdAt) }}</td>
              </tr>
            </tbody>
          </v-table>
        </v-card-text>
      </template>
      <v-card-actions>
        <template v-if="data && live && !madeBy(data.expense)">
          <v-btn
            data-test="cancel-expense"
            color="error"
            variant="text"
            :disabled="data.expense.settled !== 0"
            @click="$emit('cancel', data.expense)"
          >
            Cancel expense
          </v-btn>
          <span v-if="data.expense.settled !== 0" class="text-caption text-grey-darken-1">
            Reverse its payments before cancelling
          </span>
        </template>
        <v-spacer />
        <v-btn variant="text" @click="$emit('close')">Close</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDateTime, formatDay, rupees } from '@/api/format'
import { type Expense, EXPENSE_TYPES, type HistoryEntry, type Payment, PAYMENT_METHODS } from '@/api/types'
import { useExpenseDetail } from '../api/expensesApi'
import { madeBy, oldLabels } from '../expenseForm'
import StatusChip from './StatusChip.vue'

const props = defineProps<{ expenseId: string }>()
defineEmits<{ close: []; reverse: [payment: Payment]; cancel: [expense: Expense] }>()

const KINDS: Record<HistoryEntry['kind'], string> = {
  ORIGINAL: 'Entered', REVERSAL: 'Reversed', REPLACEMENT: 'Corrected to',
}

const { data, error, isLoading } = useExpenseDetail(props.expenseId)
const live = computed(() => data.value !== undefined && data.value.expense.status !== 'CANCELLED')

/** What is known about the expense, without the empty fields. */
const facts = computed(() => {
  const expense = data.value?.expense
  if (!expense) {
    return []
  }
  return [
    ['Date', formatDay(expense.date)],
    ['Belongs to', expense.batchName ?? 'Whole farm'],
    ['Detail', expense.detail],
    ['Description', expense.description],
    ['Paid to', expense.payee],
    ['Labels in the farm app', oldLabels(expense)],
  ].filter((fact): fact is [string, string] => Boolean(fact[1]))
})
</script>
