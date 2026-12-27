<template>
  <v-card data-test="bill" variant="outlined" class="rounded-lg pa-4">
    <UnansweredAlert :write="write" />
    <v-form :disabled="write.frozen.value || write.pending.value" @submit.prevent="submit">
      <v-row dense>
        <v-col cols="12" sm="6" md="4">
          <!-- Another company's bill is another bill -->
          <v-select
            v-model="companyId"
            :items="companyOptions"
            label="Service company"
            :disabled="bill !== undefined"
            :error-messages="companies.isError.value ? 'Service companies could not be loaded' : []"
            variant="outlined"
            density="compact"
          />
        </v-col>
        <v-col cols="12" sm="6" md="4"><MonthSelect v-model="month" label="Month worked" /></v-col>
        <v-col cols="12" sm="6" md="4"><BatchSelect v-model="batch" /></v-col>
      </v-row>

      <h2 class="text-subtitle-1 mt-2 mb-2">Workers</h2>
      <v-progress-linear v-if="lines.isLoading.value" indeterminate color="primary" />
      <v-alert v-if="lines.error.value" type="error" variant="tonal" class="mb-4">{{ errorMessage(lines.error.value) }}</v-alert>
      <p v-if="companyId === null" class="text-grey-darken-1 mb-4">Choose the company to see its workers</p>
      <p v-else-if="lines.data.value && workers.length === 0" class="text-grey-darken-1 mb-4">
        Nobody was paid through this company in {{ formatMonth(month) }}. Choose who is under
        <router-link to="/pay">Employees and pay</router-link>.
      </p>
      <v-row
        v-for="{ line, row, open } in workers"
        :key="line.employeeId"
        :data-test="`worker-${line.employeeId}`"
        dense
        class="border-b mb-2"
      >
        <template v-if="open">
          <v-col cols="6" md="8">
            <v-checkbox v-model="row.chosen" density="compact" hide-details :label="nameOf(line)" />
          </v-col>
          <v-col cols="6" md="4">
            <AmountField v-if="row.chosen" v-model="row.amount" :error="amountError(row.amount)" />
          </v-col>
        </template>
        <v-col v-else cols="12" class="d-flex justify-space-between align-center py-3">
          {{ nameOf(line) }} <v-chip size="small" label color="success">Already billed</v-chip>
        </v-col>
      </v-row>

      <v-row dense class="mt-2">
        <v-col cols="12" sm="6" md="4"><AmountField v-model="fee" label="Company fee" :error="notNegativeError(fee)" /></v-col>
        <v-col cols="12" sm="6" md="8" class="text-right">
          <div class="text-caption text-grey-darken-1">Farm expense</div>
          <div data-test="total" class="text-h6">{{ rupees(total) }}</div>
          <div v-if="bill && total < bill.expense.settled" class="text-error">
            {{ rupees(bill.expense.settled) }} is already paid
          </div>
        </v-col>
      </v-row>

      <v-row v-if="!bill" dense data-test="paid-now">
        <v-col cols="12" sm="6" md="3"><AmountField v-model="paid" label="Paid now" :error="paidError" /></v-col>
        <v-col cols="12" sm="6" md="3">
          <v-select v-model="method" :items="METHOD_OPTIONS" label="Method" variant="outlined" density="compact" />
        </v-col>
        <v-col cols="12" sm="6" md="3">
          <v-text-field v-model="date" label="Paid on" type="date" :max="today()" variant="outlined" density="compact" />
        </v-col>
        <v-col cols="12" sm="6" md="3" class="text-right">
          <div class="text-caption text-grey-darken-1">Still due</div>
          <div data-test="still-due" class="font-weight-medium">{{ rupees(sumRupees(total, -paidNow)) }}</div>
        </v-col>
      </v-row>
      <v-text-field v-else v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />

      <p v-if="stillNeeded.length > 0" class="text-right text-body-2 text-grey-darken-1 mb-2">
        Still needed: {{ stillNeeded.join(', ') }}
      </p>
      <div class="d-flex justify-end">
        <v-btn
          data-test="confirm"
          color="primary"
          variant="flat"
          :loading="write.pending.value"
          :disabled="write.pending.value || (!write.frozen.value && !valid)"
          @click="submit"
        >
          {{ write.frozen.value ? 'Retry' : bill ? 'Correct bill' : 'Confirm bill' }}
        </v-btn>
      </div>
    </v-form>
  </v-card>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatMonth, parseRupees, rupees, sumRupees, today } from '@/api/format'
import {
  type BillCorrectionRequest, PAYMENT_METHODS, type PaymentMethod, type PayMonthLine, type ServiceBill,
  type ServiceBillRequest,
} from '@/api/types'
import MonthSelect from '@/components/MonthSelect.vue'
import UnansweredAlert from '@/components/UnansweredAlert.vue'
import { useFormPage } from '@/composables/useFormPage'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import BatchSelect from '../../expenses/components/BatchSelect.vue'
import { amountError, amountText, type BatchChoice, notNegativeError } from '../../expenses/expenseForm'
import { usePayMonth } from '../../pay/api/payApi'
import { useWorkerRows } from '../../pay/useWorkerRows'
import { CONFIRM, confirmBill, correctBill, useCompanies } from '../api/companiesApi'

const props = defineProps<{
  /** The bill to correct, or none for a new one */
  bill?: ServiceBill
  /** Where a new one starts */
  companyId: string | null
  month: string
}>()

const METHOD_OPTIONS = Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title }))

const write = useIdempotentWrite(props.bill ? 'service-bills.correct' : CONFIRM)
write.begin(props.bill?.id)
const frozen = write.frozenRequest()
const correction = props.bill ? frozen as BillCorrectionRequest | null : null
const unanswered = props.bill ? correction?.bill ?? null : frozen as ServiceBillRequest | null
/** What the form starts from: what was sent, or the bill as it is. */
const known = unanswered ?? (props.bill && {
  ...props.bill, batchId: props.bill.expense.batchId, batchName: props.bill.expense.batchName, paid: null,
})

const companyId = ref(known?.companyId ?? props.companyId)
const month = ref(known?.month ?? props.month)
const batch = ref<BatchChoice | null>(known?.batchName ? { id: known.batchId, name: known.batchName } : null)
const fee = ref(known?.fee ? amountText(known.fee) : '')
const paid = ref(known?.paid ? amountText(known.paid.amount) : '')
const method = ref<PaymentMethod | null>(known?.paid?.method ?? null)
const date = ref(known?.paid?.date ?? today())
const reason = ref(correction?.reason ?? '')

const companies = useCompanies()
const companyOptions = computed(() => (companies.data.value ?? []).map(({ id, name }) => ({ value: id, title: name })))

// --- Workers: whoever the company pays in the month ---

const lines = usePayMonth(month)
const typed = useWorkerRows(() => lines.data.value,
  (line) => ({ chosen: !known, amount: amountText(line.monthlySalary) }), Object.fromEntries(
    (known?.lines ?? []).map(({ employeeId, amount }) => [employeeId, { chosen: true, amount: amountText(amount) }])))

/** The bill whose answer is missing, also when it was lost while this form was open. */
const frozenBill = computed(() => {
  if (!write.frozen.value) {
    return null
  }
  const sent = write.frozenRequest()
  return props.bill ? (sent as BillCorrectionRequest).bill : sent as ServiceBillRequest
})

const isOn = (bill: Pick<ServiceBillRequest, 'lines'> | null | undefined, { employeeId }: PayMonthLine) =>
  bill?.lines.some((line) => line.employeeId === employeeId) ?? false
/** Whether the worker can be on this bill: not on another one, or sent with this one and maybe recorded. */
const isOpen = (line: PayMonthLine) => !line.covered
  || isOn(frozenBill.value, line)
  || (month.value === props.bill?.month && isOn(props.bill, line))

const workers = computed(() => (lines.data.value ?? [])
  .filter((line) => line.companyId !== null && line.companyId === companyId.value)
  .flatMap((line) => {
    const row = typed.value[line.employeeId]
    return row ? [{ line, row, open: isOpen(line) }] : []
  }))
const chosen = computed(() => workers.value.filter(({ row, open }) => open && row.chosen))
const nameOf = ({ name, role }: PayMonthLine) => [name, role].filter(Boolean).join(', ')

// --- Amounts ---

const total = computed(() => sumRupees(
  ...chosen.value.map(({ row }) => parseRupees(row.amount) ?? 0), parseRupees(fee.value) ?? 0))
const paidNow = computed(() => parseRupees(paid.value) ?? 0)
const paidError = computed(() => notNegativeError(paid.value)
  ?? (paidNow.value > total.value ? 'This is more than the bill' : null))

const stillNeeded = computed(() => {
  const needed: string[] = []
  if (companyId.value === null) {
    needed.push('service company')
  }
  if (chosen.value.length === 0) {
    needed.push('a worker')
  }
  if (chosen.value.some(({ row }) => !row.amount.trim())) {
    needed.push('an amount for each worker')
  }
  if (paidNow.value > 0 && method.value === null) {
    needed.push('how it was paid')
  }
  if (paidNow.value > 0 && !date.value) {
    needed.push('when it was paid')
  }
  if (props.bill && !reason.value.trim()) {
    needed.push('reason')
  }
  return needed
})
const valid = computed(() => stillNeeded.value.length === 0 && notNegativeError(fee.value) === null
  && paidError.value === null && chosen.value.every(({ row }) => amountError(row.amount) === null)
  && total.value >= (props.bill?.expense.settled ?? 0))

const toBill = (): ServiceBillRequest => ({
  companyId: companyId.value!,
  month: month.value,
  lines: chosen.value.map(({ line, row }) => ({ employeeId: line.employeeId, amount: parseRupees(row.amount)! })),
  fee: parseRupees(fee.value),
  batchId: batch.value?.id ?? null,
  batchName: batch.value?.name ?? null,
  paid: paidNow.value > 0 ? { date: date.value, method: method.value!, amount: paidNow.value } : null,
})

// The bill as it was when the form opened: a correction made meanwhile must not be undone
const shownExpenseId = props.bill?.expense.id
const send = useFormPage(write, props.bill ? 'Bill corrected' : 'Bill recorded', '/service-companies')
async function submit() {
  if (!write.frozen.value && !valid.value) {
    return
  }
  await (props.bill
    ? send(() => ({ expenseId: shownExpenseId, bill: toBill(), reason: reason.value.trim() }), correctBill(props.bill.id))
    : send(toBill, confirmBill))
}
</script>
