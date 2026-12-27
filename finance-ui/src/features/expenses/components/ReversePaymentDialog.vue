<template>
  <ReasonDialog
    :id="payment.id"
    name="payments.reverse"
    title="Reverse payment"
    :text="`${rupees(payment.amount)} paid on ${formatDay(payment.date)} becomes due again.`"
    action="Reverse payment"
    done="Payment reversed"
    :request="reversePayment(payment.id)"
    @close="$emit('done')"
    @saved="$emit('done')"
  />
</template>

<script setup lang="ts">
import { formatDay, rupees } from '@/api/format'
import type { Payment } from '@/api/types'
import { reversePayment } from '../api/expensesApi'
import ReasonDialog from './ReasonDialog.vue'

defineProps<{ payment: Payment }>()
/** Closed, whether or not the payment was reversed */
defineEmits<{ done: [] }>()
</script>
