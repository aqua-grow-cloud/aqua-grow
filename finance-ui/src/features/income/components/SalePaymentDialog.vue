<template>
  <WriteDialog
    :title="givingBack ? 'Record money given back' : 'Record payment'"
    :action="givingBack ? 'Record money given back' : 'Record payment'"
    :done="givingBack ? 'Money given back recorded' : 'Payment recorded'"
    :write="write"
    :valid="date !== '' && method !== null && amount.trim() !== '' && error === null"
    :body="() => ({ date, method, amount: parseRupees(amount) })"
    :request="paySale(sale.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="mb-4">{{ facts }}</p>
    <AmountField v-model="amount" :error="error" />
    <v-select v-model="method" :items="METHOD_OPTIONS" label="Method" variant="outlined" density="compact" />
    <v-text-field
      v-model="date"
      :label="givingBack ? 'Given back on' : 'Paid on'"
      type="date"
      :max="today()"
      variant="outlined"
      density="compact"
    />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { formatDay, parseRupees, rupees, today } from '@/api/format'
import { PAYMENT_METHODS, type PaymentMethod, type PaymentRequest, type Sale } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import { amountError, amountText } from '../../expenses/expenseForm'
import { paySale, SALE_PAYMENT } from '../api/salesApi'

const props = defineProps<{ sale: Sale; buyer: string }>()
defineEmits<{ close: []; saved: [] }>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite(SALE_PAYMENT)
write.begin(props.sale.id)
const unanswered = write.frozenRequest() as PaymentRequest | null
const date = ref(unanswered?.date ?? today())
const method = ref<PaymentMethod | null>(unanswered?.method ?? null)
const amount = ref(amountText(unanswered?.amount ?? props.sale.due))

/** An unanswered write says which it was, whatever is owed by now */
const givingBack = (unanswered?.amount ?? props.sale.due) < 0

const facts = computed(() => {
  const { date: sold, due } = props.sale
  const who = sold ? `${props.buyer}, ${formatDay(sold)}` : props.buyer
  // An unanswered write shows what was sent: what is owed by now says nothing about it
  if (write.frozen.value) {
    return who
  }
  return `${who}: ${due < 0 ? `${rupees(-due)} overpaid` : `${rupees(due)} owed`}`
})

const error = computed(() => {
  if (write.frozen.value) {
    return null
  }
  const { due } = props.sale
  const wrong = amountError(amount.value, givingBack)
  const typed = parseRupees(amount.value)
  if (wrong || typed === null) {
    return wrong
  }
  if (givingBack && typed >= 0) {
    return 'This harvest is overpaid, so the amount must be less than zero'
  }
  if (Math.abs(typed) <= Math.abs(due)) {
    return null
  }
  return givingBack ? `Only ${rupees(-due)} can be given back` : `Only ${rupees(due)} is owed`
})
</script>
