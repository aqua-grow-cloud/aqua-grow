<template>
  <v-dialog :model-value="true" max-width="640" scrollable @update:model-value="$emit('close')">
    <v-card>
      <v-progress-linear v-if="isFetching" indeterminate color="primary" />
      <v-card-title class="d-flex align-center flex-wrap ga-2">
        Sale, {{ rupees(shown.amount) }}
        <SaleStatusChip v-if="detail" :sale="detail.sale" />
      </v-card-title>
      <v-card-text>
        <p v-for="[label, value] in facts" :key="label" class="mb-1">
          <span class="text-grey-darken-1">{{ label }}:</span> {{ value }}
        </p>

        <v-alert v-if="error" type="error" variant="tonal" class="mt-4">
          {{ errorMessage(error) }}
          <template #append>
            <v-btn data-test="retry-sale" size="small" variant="outlined" @click="refetch()">Try again</v-btn>
          </template>
        </v-alert>
        <template v-else-if="detail">
          <h3 class="text-subtitle-1 mt-4">Payments</h3>
          <p v-if="detail.payments.length === 0" class="text-grey">No payments</p>
          <div
            v-for="payment in detail.payments"
            :key="payment.id"
            :data-test="`payment-${payment.id}`"
            class="d-flex flex-wrap align-center ga-2 py-2 border-b"
          >
            <span class="text-no-wrap">{{ formatDay(payment.date) }}</span>
            <span>
              {{ PAYMENT_METHODS[payment.method] }}
              <span v-if="payment.reversalOf" class="text-grey-darken-1">taken back: {{ payment.reason }}</span>
            </span>
            <v-spacer />
            <span class="text-no-wrap font-weight-medium">{{ rupees(payment.amount) }}</span>
            <span class="text-caption text-grey-darken-1">
              {{ payment.createdBy }}, {{ formatDateTime(payment.createdAt) }}
            </span>
            <v-btn
              v-if="!payment.reversed && !payment.reversalOf"
              :data-test="`reverse-${payment.id}`"
              :aria-label="`Reverse ${rupees(payment.amount)} of ${formatDay(payment.date)}`"
              size="small"
              variant="text"
              @click="$emit('reverse', payment)"
            >
              Reverse
            </v-btn>
          </div>
        </template>
      </v-card-text>
      <v-card-actions class="flex-wrap">
        <v-btn data-test="correct-sale" variant="text" color="primary" :href="farmHarvestLink(sale.id)">
          Correct in the farm app
        </v-btn>
        <v-spacer />
        <v-btn variant="text" @click="$emit('close')">Close</v-btn>
        <v-btn
          v-if="detail && !error && (detail.sale.due !== 0 || unanswered)"
          data-test="record-payment"
          color="primary"
          variant="flat"
          :disabled="isFetching"
          @click="$emit('pay', detail.sale)"
        >
          {{ detail.sale.due < 0 ? 'Record money given back' : 'Record payment' }}
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { errorMessage } from '@/api/client'
import { usePonds } from '@/api/farm'
import { formatDateTime, formatDay, rupees } from '@/api/format'
import { PAYMENT_METHODS, type Sale, type SalePayment } from '@/api/types'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { farmHarvestLink, SALE_PAYMENT, useSale } from '../api/salesApi'
import SaleStatusChip from './SaleStatusChip.vue'

/** The sale as the list has it; its amounts and payments are read afresh */
const props = defineProps<{ sale: Sale; buyer: string; batch: string; weight: string }>()
defineEmits<{ close: []; pay: [sale: Sale]; reverse: [payment: SalePayment] }>()

const { data: detail, error, isFetching, refetch } = useSale(props.sale.id)
const shown = computed(() => detail.value?.sale ?? props.sale)
/** A payment that was sent and may or may not be recorded stays within reach, whatever is owed now */
const unanswered = unansweredWrites(SALE_PAYMENT).some(({ scope }) => scope === props.sale.id)

const ponds = usePonds()

/** What is known about the sale. A pond that cannot be named is left out. */
const facts = computed(() => [
  ['Date', props.sale.date ? formatDay(props.sale.date) : null],
  ['Buyer', props.buyer],
  ['Batch', props.batch],
  ['Pond', ponds.data.value?.find((pond) => pond.id === props.sale.pondId)?.name],
  ['Weight', props.weight],
  ['Paid', detail.value && !error.value ? rupees(detail.value.sale.paid) : null],
  [(detail.value?.sale.due ?? 0) < 0 ? 'Overpaid' : 'Owed',
    detail.value && !error.value ? rupees(Math.abs(detail.value.sale.due)) : null],
].filter((fact): fact is [string, string] => Boolean(fact[1])))
</script>
