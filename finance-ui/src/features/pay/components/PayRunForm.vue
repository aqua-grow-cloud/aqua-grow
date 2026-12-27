<template>
  <v-form data-test="pay-run" :disabled="locked" @submit.prevent="submit">
    <UnansweredAlert :write="write" />
    <v-row dense class="mb-2">
      <v-col v-for="card in cards" :key="card.label" cols="6" md="4">
        <v-card :data-test="`card-${card.label}`" variant="flat" class="rounded-lg pa-3 fill-height">
          <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
          <div class="text-h6">{{ rupees(card.value) }}</div>
        </v-card>
      </v-col>
    </v-row>

    <v-card variant="outlined" class="rounded-lg pa-4 mb-4">
      <p v-if="shown.length === 0" class="text-grey-darken-1">Nobody is left to pay directly for {{ formatMonth(month) }}</p>
      <v-row
        v-for="{ line, row, errors } in shown"
        :key="line.employeeId"
        :data-test="`worker-${line.employeeId}`"
        dense
        class="border-b mb-2"
      >
        <v-col cols="12" md="4">
          <v-checkbox v-model="row.chosen" density="compact" hide-details>
            <template #label>
              <span>
                {{ line.name }}
                <span class="d-block text-caption">
                  {{ [line.role, line.advanceBalance > 0 && `${rupees(line.advanceBalance)} advance`].filter(Boolean).join(', ') }}
                </span>
              </span>
            </template>
          </v-checkbox>
        </v-col>
        <template v-if="row.chosen">
          <v-col cols="6" md="2"><AmountField v-model="row.base" label="Base" :error="errors.base" /></v-col>
          <v-col cols="6" md="2"><AmountField v-model="row.bonus" label="Bonus" :error="errors.bonus" /></v-col>
          <v-col cols="6" md="2">
            <AmountField v-model="row.recover" label="Advance back" :error="errors.recover" />
          </v-col>
          <v-col :data-test="`hand-over-${line.employeeId}`" cols="6" md="2" class="text-right">
            <div class="text-caption text-grey-darken-1">Hand over</div>
            <div class="font-weight-medium">{{ rupees(handOver(line.employeeId, row)) }}</div>
          </v-col>
        </template>
      </v-row>

      <v-row v-if="shown.length > 0" dense class="mt-2">
        <v-col cols="12" sm="6" md="4"><BatchSelect v-model="batch" /></v-col>
        <v-col cols="12" sm="6" md="4">
          <v-select v-model="method" :items="METHOD_OPTIONS" label="Paid by" variant="outlined" density="compact" />
        </v-col>
        <v-col v-if="method !== null" cols="12" sm="6" md="4">
          <v-text-field v-model="date" label="Paid on" type="date" :max="today()" variant="outlined" density="compact" />
        </v-col>
      </v-row>
      <div class="d-flex justify-end">
        <v-btn
          data-test="confirm"
          color="primary"
          variant="flat"
          :loading="write.pending.value"
          :disabled="write.pending.value || (!write.frozen.value && !valid)"
          @click="submit"
        >
          {{ write.frozen.value ? 'Retry' : 'Confirm pay' }}
        </v-btn>
      </div>
    </v-card>

    <v-card v-if="others.length > 0" variant="outlined" class="rounded-lg pa-4">
      <h2 class="text-subtitle-1 mb-2">Not paid here</h2>
      <div
        v-for="line in others"
        :key="line.employeeId"
        :data-test="`other-${line.employeeId}`"
        class="d-flex justify-space-between align-center ga-2 py-1"
      >
        <span>{{ line.name }}{{ line.companyName ? `, through ${line.companyName}` : '' }}</span>
        <v-chip size="small" label :color="line.covered ? 'success' : 'warning'">{{ stateOf(line) }}</v-chip>
      </div>
    </v-card>
  </v-form>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { formatMonth, rupees, sumRupees, today } from '@/api/format'
import { PAYMENT_METHODS, type PayMonthLine, type PaymentMethod, type PayRunRequest } from '@/api/types'
import UnansweredAlert from '@/components/UnansweredAlert.vue'
import { useFormPage } from '@/composables/useFormPage'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import BatchSelect from '../../expenses/components/BatchSelect.vue'
import type { BatchChoice } from '../../expenses/expenseForm'
import { CONFIRM, confirmPayRun } from '../api/payApi'
import { errorsOf, isRight, newRow, type PayRow, sentRow, toLine } from '../payForm'

const props = defineProps<{
  month: string
  /** Everyone who worked in the month */
  lines: PayMonthLine[]
}>()

const METHOD_OPTIONS = [
  { value: null, title: 'Not paid yet' },
  ...Object.entries(PAYMENT_METHODS).map(([value, title]) => ({ value, title })),
]

const write = useIdempotentWrite(CONFIRM)
write.begin(props.month)
const unanswered = write.frozenRequest() as PayRunRequest | null
const locked = computed(() => write.frozen.value || write.pending.value)

/** What is typed, by worker. Fresh figures from the service leave it alone. */
const typed = ref<Record<string, PayRow>>(
  Object.fromEntries((unanswered?.lines ?? []).map((line) => [line.employeeId, sentRow(line)])))
watch(() => props.lines, (lines) => {
  for (const line of lines) {
    typed.value[line.employeeId] ??= { ...newRow(line), chosen: unanswered === null }
  }
}, { immediate: true })

const batch = ref<BatchChoice | null>(
  unanswered?.batchName ? { id: unanswered.batchId, name: unanswered.batchName } : null)
const method = ref<PaymentMethod | null>(unanswered?.paid?.method ?? null)
const date = ref(unanswered?.paid?.date ?? today())

const wasSent = ({ employeeId }: PayMonthLine) =>
  unanswered?.lines.some((line) => line.employeeId === employeeId) ?? false
/** While a run is unanswered its workers are shown as they were sent, whether or not they are paid by now. */
const isPaidHere = (line: PayMonthLine) =>
  (write.frozen.value ? wasSent(line) : line.companyId === null && !line.covered)

const shown = computed(() => props.lines.filter(isPaidHere).flatMap((line) => {
  const row = typed.value[line.employeeId]
  return row ? [{ line, row, errors: errorsOf(row, line.advanceBalance) }] : []
}))
const others = computed(() => props.lines.filter((line) => !isPaidHere(line) && (line.companyId !== null || line.covered)))
const chosen = computed(() => shown.value.filter(({ row }) => row.chosen))

function handOver(employeeId: string, row: PayRow): number {
  const { base, bonus, recover } = toLine(employeeId, row)
  return sumRupees(base, bonus, -recover)
}

const cards = computed(() => {
  const lines = chosen.value.map(({ line, row }) => toLine(line.employeeId, row))
  const cost = sumRupees(...lines.flatMap(({ base, bonus }) => [base, bonus]))
  const keptBack = sumRupees(...lines.map(({ recover }) => recover))
  return [
    { label: 'Farm expense', value: cost },
    { label: 'Cash to hand over', value: sumRupees(cost, -keptBack) },
    { label: 'Advance left', value: sumRupees(...chosen.value.map(({ line }) => line.advanceBalance), -keptBack) },
  ]
})

const stateOf = (line: PayMonthLine) => {
  if (line.companyId === null) {
    return 'Already paid'
  }
  return line.covered ? 'Already billed' : 'Bill not entered'
}

const valid = computed(() => chosen.value.length > 0 && (method.value === null || date.value !== '')
  && chosen.value.every(({ line, row }) => isRight(row, line.advanceBalance)))

const toRequest = (): PayRunRequest => ({
  month: props.month,
  lines: chosen.value.map(({ line, row }) => toLine(line.employeeId, row)),
  batchId: batch.value?.id ?? null,
  batchName: batch.value?.name ?? null,
  paid: method.value === null ? null : { date: date.value, method: method.value },
})

const send = useFormPage(write, 'Pay recorded', '/pay')
async function submit() {
  if (write.frozen.value || valid.value) {
    await send(toRequest, confirmPayRun)
  }
}
</script>
