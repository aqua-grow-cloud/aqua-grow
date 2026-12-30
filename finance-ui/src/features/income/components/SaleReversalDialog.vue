<template>
  <ReasonDialog
    :id="payment.id"
    name="salePayments.reverse"
    title="Reverse payment"
    :text="text"
    action="Reverse payment"
    done="Payment reversed"
    :request="reverseSalePayment(payment.id)"
    @close="$emit('done')"
    @saved="$emit('done')"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { formatDay, rupees } from '@/api/format'
import type { SalePayment } from '@/api/types'
import ReasonDialog from '../../expenses/components/ReasonDialog.vue'
import { reverseSalePayment } from '../api/salesApi'

const props = defineProps<{ payment: SalePayment }>()
/** Closed, whether or not the payment was reversed */
defineEmits<{ done: [] }>()

const text = computed(() => {
  const { amount, date } = props.payment
  return amount < 0
    ? `${rupees(-amount)} given back on ${formatDay(date)} is taken back.`
    : `${rupees(amount)} paid on ${formatDay(date)} no longer counts as paid.`
})
</script>
