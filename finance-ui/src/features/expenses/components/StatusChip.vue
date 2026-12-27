<template>
  <v-chip :color="COLORS[expense.status]" size="small" label class="flex-shrink-0">{{ text }}</v-chip>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { rupees } from '@/api/format'
import { type Expense, EXPENSE_STATUSES, type ExpenseStatus } from '@/api/types'

const props = defineProps<{ expense: Expense }>()

const COLORS: Record<ExpenseStatus, string> = {
  UNPAID: 'error', PART_PAID: 'warning', PAID: 'success', UPCOMING: 'info', CANCELLED: 'grey',
}

const text = computed(() => (props.expense.status === 'PART_PAID'
  ? `${rupees(props.expense.due)} due` : EXPENSE_STATUSES[props.expense.status]))
</script>
