<template>
  <WriteDialog
    :title="`Give an advance to ${employee.name}`"
    action="Give advance"
    done="Advance recorded"
    :write="write"
    :valid="date !== '' && method !== null && amount.trim() !== '' && amountError(amount) === null"
    :body="() => ({ date, method, amount: parseRupees(amount) })"
    :request="giveAdvance(employee.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      {{ rupees(employee.advanceBalance) }} is owed so far. An advance is not an expense: it is kept back from later pay.
    </p>
    <AmountField v-model="amount" :error="amountError(amount)" />
    <v-select v-model="method" :items="METHOD_OPTIONS" label="Method" variant="outlined" density="compact" />
    <v-text-field v-model="date" label="Given on" type="date" :max="today()" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import { parseRupees, rupees, today } from '@/api/format'
import { type Employee, PAYMENT_METHODS, type PaymentMethod, type PaymentRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import { amountError, amountText } from '../../expenses/expenseForm'
import { giveAdvance } from '../api/payApi'

const props = defineProps<{ employee: Employee }>()
defineEmits<{ close: []; saved: [] }>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite('advances.give')
write.begin(props.employee.id)
const unanswered = write.frozenRequest() as PaymentRequest | null
const amount = ref(unanswered ? amountText(unanswered.amount) : '')
const method = ref<PaymentMethod | null>(unanswered?.method ?? null)
const date = ref(unanswered?.date ?? today())
</script>
