<template>
  <v-container fluid>
    <PageHeader title="Stock and reservations" />

    <p class="text-body-2 text-grey-darken-1 mb-4">
      A company can draw what is reserved for it plus the unreserved stock. New feed types arrive with an order's
      receipt.
    </p>

    <UnansweredWrite
      v-for="write in unanswered"
      :key="write.itemId"
      :data-test="`unanswered-${write.itemId}`"
      :disabled="!write.item"
      @finish="write.item && openAdjust(write.item)"
    >
      changed {{ write.request.feedType }} by
      {{ write.request.deltaKg > 0 ? '+' : '' }}{{ formatKg(write.request.deltaKg) }} kg ({{ write.request.reason }})
    </UnansweredWrite>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>
    <v-progress-linear v-if="stockLoading" indeterminate color="primary" class="mb-4" />

    <v-card v-if="!stockLoading && items.length === 0" variant="outlined" class="rounded-lg pa-6 text-center text-grey">
      No stock yet. Receive an order to add a feed type.
    </v-card>
    <v-card v-else variant="outlined" class="rounded-lg pa-4">
      <div
        v-for="(item, index) in items"
        :key="item.id"
        :data-test="`stock-${item.id}`"
        :class="{ 'mt-6': index > 0 }"
      >
        <div class="d-flex align-center flex-wrap ga-2">
          <span class="text-subtitle-1 font-weight-medium">{{ item.feedType }}</span>
          <span class="text-body-2 text-grey-darken-1">{{ formatKg(item.onHandKg) }} kg in stock</span>
          <v-chip v-if="isLow(item)" color="warning" size="small" label>Low</v-chip>
          <v-spacer />
          <v-btn :data-test="`reserve-${item.id}`" size="small" variant="outlined" @click="openReserve(item)">
            Edit reservations
          </v-btn>
          <v-btn :data-test="`adjust-${item.id}`" size="small" variant="text" color="primary" @click="openAdjust(item)">
            Adjust
          </v-btn>
          <v-btn :data-test="`settings-${item.id}`" size="small" variant="text" color="primary" @click="openSettings(item)">
            Price
          </v-btn>
          <v-btn size="small" variant="text" @click="historyFeedType = item.feedType">History</v-btn>
        </div>

        <!-- One stacked bar: a segment per company's reservation, then the shared (unreserved) rest -->
        <div data-test="bar" class="stock-bar my-1" role="img" :aria-label="legend(item)">
          <div
            v-for="segment in segmentsOf(item)"
            :key="segment.key"
            :style="{ width: `${segment.width}%`, background: segment.color }"
          />
        </div>
        <div data-test="legend" class="text-caption text-grey-darken-1">
          <template v-for="(segment, position) in segmentsOf(item)" :key="segment.key">
            <span v-if="position > 0"> · </span>
            <span class="text-no-wrap"><span class="swatch" :style="{ background: segment.color }" />{{ segment.label }} {{ formatKg(segment.kg) }} kg</span>
          </template>
        </div>
        <div class="text-caption text-grey mt-1">
          Selling price: {{ item.sellingPrice === null ? 'not set, so draws are refused' : `${formatMoney(item.sellingPrice)} per kg` }}
          <span class="mx-1">·</span>
          Low below: {{ item.threshold === null ? 'not set' : `${formatKg(item.threshold)} kg` }}
        </div>
      </div>
    </v-card>

    <div class="d-flex align-center mt-8 mb-2">
      <h2 class="text-h6">History</h2>
      <v-spacer />
      <div style="width: 240px">
        <v-select
          v-model="historyFeedType"
          :items="historyOptions"
          label="Feed type"
          variant="outlined"
          density="compact"
          hide-details
        />
      </div>
    </div>
    <v-card data-test="history" variant="outlined" class="rounded-lg">
      <v-table density="compact">
        <thead>
          <tr>
            <th>When</th>
            <th>Feed type</th>
            <th>Change</th>
            <th class="text-right">kg</th>
            <th class="text-right">Balance</th>
            <th>Reference</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="movements.length === 0">
            <td colspan="6" class="text-center text-grey py-4">No stock changes</td>
          </tr>
          <tr v-for="movement in movements" :key="movement.id">
            <td class="text-no-wrap">{{ formatDateTime(movement.createdAt) }}</td>
            <td>{{ movement.feedType }}</td>
            <td><v-chip :color="movementColor(movement.type)" size="x-small" label>{{ sentenceCase(movement.type) }}</v-chip></td>
            <td class="text-right" :class="movement.deltaKg < 0 ? 'text-error' : 'text-success'">
              {{ movement.deltaKg > 0 ? '+' : '' }}{{ formatKg(movement.deltaKg) }}
            </td>
            <td class="text-right">{{ formatKg(movement.balanceKg) }}</td>
            <td class="text-grey-darken-1">{{ movement.reference || '-' }}</td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <!-- Adjustment: takes an Idempotency-Key, made when the dialog opens -->
    <v-dialog v-model="adjustDialog" max-width="480" :persistent="adjustWrite.pending.value">
      <v-card v-if="selected">
        <v-card-title>Adjust {{ selected.feedType }}</v-card-title>
        <v-card-text>
          <v-alert v-if="adjustWrite.frozen.value" type="warning" variant="tonal" density="compact" class="mb-4">
            The warehouse did not answer, so this may have been saved. Retry sends the same request and cannot
            count it twice.
          </v-alert>
          <v-text-field
            v-model="adjustForm.deltaKg"
            label="Change (kg)"
            type="number"
            hint="Negative to take stock away"
            persistent-hint
            :disabled="adjustWrite.frozen.value"
            variant="outlined"
            density="compact"
            class="mb-3"
          />
          <v-text-field
            v-model="adjustForm.reason"
            label="Reason"
            :disabled="adjustWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn data-test="dismiss-adjust" variant="text" :disabled="adjustWrite.pending.value" @click="adjustDialog = false">
            Cancel
          </v-btn>
          <v-btn
            data-test="confirm-adjust"
            color="primary"
            variant="flat"
            :loading="adjustWrite.pending.value"
            :disabled="adjustWrite.pending.value || (!adjustWrite.frozen.value && !canAdjust)"
            @click="adjust"
          >
            {{ adjustWrite.frozen.value ? 'Retry' : 'Save' }}
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-dialog v-model="settingsDialog" max-width="480">
      <v-card v-if="selected">
        <v-card-title>{{ selected.feedType }}: price and low-stock level</v-card-title>
        <v-card-text>
          <v-text-field
            v-model="settingsForm.sellingPrice"
            label="Selling price per kg"
            type="number"
            min="0"
            hint="Recorded on every issue; a feed type without a price cannot be drawn"
            persistent-hint
            variant="outlined"
            density="compact"
            class="mb-3"
          />
          <v-text-field
            v-model="settingsForm.threshold"
            label="Low stock below (kg)"
            type="number"
            min="0"
            variant="outlined"
            density="compact"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" @click="settingsDialog = false">Cancel</v-btn>
          <v-btn
            data-test="confirm-settings"
            color="primary"
            variant="flat"
            :loading="settingsAction.pending.value"
            :disabled="settingsAction.pending.value"
            @click="saveSettings"
          >
            Save
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-dialog v-model="reserveDialog" max-width="480">
      <v-card v-if="selected">
        <v-card-title>Edit reservations: {{ selected.feedType }}</v-card-title>
        <v-card-text>
          <p class="text-body-2 mb-4">
            {{ formatKg(unreservedOf(selected)) }} kg unreserved. Zero releases the company's reservation.
          </p>
          <v-select
            v-model="reserveForm.companyId"
            :items="companyOptions"
            label="Company"
            variant="outlined"
            density="compact"
            class="mb-3"
          />
          <v-text-field
            v-model="reserveForm.kg"
            label="Reserved (kg)"
            type="number"
            min="0"
            variant="outlined"
            density="compact"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" @click="reserveDialog = false">Cancel</v-btn>
          <v-btn
            data-test="confirm-reserve"
            color="primary"
            variant="flat"
            :loading="reserveAction.pending.value"
            :disabled="reserveAction.pending.value || !canReserve"
            @click="reserve"
          >
            Save
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDateTime, formatKg, formatMoney, parseNumber, sentenceCase } from '@/api/format'
import type { MovementType, StockAdjustmentRequest, StockItem } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import UnansweredWrite from '@/components/UnansweredWrite.vue'
import { useApiAction } from '@/composables/useApiAction'
import { unansweredWrites, useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { useCompanies } from '@/features/companies/api/companiesApi'
import { useNotifyStore } from '@/stores/useNotifyStore'
import {
  adjustStock,
  setReservation,
  updateStockSettings,
  useMovements,
  useRefreshStock,
  useReservations,
  useStock,
} from './api/stockApi'

const notifyStore = useNotifyStore()

const { data: stock, isLoading: stockLoading, error: stockError } = useStock()
const { data: reservationData } = useReservations()
const { data: companyData } = useCompanies()
const refresh = useRefreshStock()

const historyFeedType = ref<string | null>(null)
const { data: movementData, refetch: refetchMovements } = useMovements(historyFeedType)

const items = computed(() => stock.value ?? [])
const movements = computed(() => movementData.value ?? [])
const loadError = computed(() => (stockError.value ? errorMessage(stockError.value) : null))

const historyOptions = computed(() => [
  { title: 'All feed types', value: null },
  ...items.value.map((item) => ({ title: item.feedType, value: item.feedType })),
])

const companyOptions = computed(() => (companyData.value ?? [])
  .filter((company) => company.status === 'ENROLLED' || company.status === 'ACTIVE')
  .map((company) => ({ title: company.name, value: company.companyId })))

function reservationsOf(item: StockItem) {
  return (reservationData.value ?? []).filter((reservation) => reservation.stockItemId === item.id)
}

function reservedOf(item: StockItem): number {
  return Math.round(reservationsOf(item).reduce((total, r) => total + r.reservedKg, 0) * 1000) / 1000
}

function unreservedOf(item: StockItem): number {
  return Math.round((item.onHandKg - reservedOf(item)) * 1000) / 1000
}

/** Company colours, kept per company across feed types; the shared rest is grey. */
const COMPANY_COLORS = ['#534AB7', '#AFA9EC', '#0F6E56', '#5DCAA5', '#993C1D', '#F0997B', '#185FA5', '#85B7EB']
const SHARED_COLOR = '#E2E8F0'

const colorOf = computed(() => {
  const ids = [...new Set((reservationData.value ?? []).map((reservation) => reservation.companyId))].sort()
  return new Map(ids.map((id, index) => [id, COMPANY_COLORS[index % COMPANY_COLORS.length]!]))
})

interface Segment {
  key: string
  label: string
  kg: number
  width: number
  color: string
}

function percent(part: number, whole: number): number {
  return whole > 0 ? Math.round(Math.max(0, part / whole) * 100000) / 1000 : 0
}

function segmentsOf(item: StockItem): Segment[] {
  const companies = reservationsOf(item)
    .filter((reservation) => reservation.reservedKg > 0)
    .map((reservation) => ({
      key: reservation.companyId,
      label: reservation.companyName || reservation.companyId,
      kg: reservation.reservedKg,
      width: percent(reservation.reservedKg, item.onHandKg),
      color: colorOf.value.get(reservation.companyId) ?? COMPANY_COLORS[0]!,
    }))
  const shared = Math.max(0, unreservedOf(item))
  return [
    ...companies,
    { key: 'shared', label: 'Shared', kg: shared, width: percent(shared, item.onHandKg), color: SHARED_COLOR },
  ]
}

function legend(item: StockItem): string {
  return segmentsOf(item).map((segment) => `${segment.label} ${formatKg(segment.kg)} kg`).join(', ')
}

function isLow(item: StockItem): boolean {
  return item.threshold !== null && item.onHandKg < item.threshold
}

function movementColor(type: MovementType): string {
  switch (type) {
    case 'RECEIPT': return 'success'
    case 'ISSUE': return 'primary'
    case 'RETURN': return 'info'
    default: return 'warning'
  }
}

async function afterWrite() {
  await refresh()
  await refetchMovements()
}

const selected = ref<StockItem | null>(null)

// --- Adjustment ---

const adjustDialog = ref(false)
const adjustForm = ref({ deltaKg: '' as string | number, reason: '' })
const adjustWrite = useIdempotentWrite('stock.adjust')
const canAdjust = computed(() => (parseNumber(adjustForm.value.deltaKg) ?? 0) !== 0
  && adjustForm.value.reason.trim().length > 0)
/** Adjustments that may have been saved; the dialog says so itself while it is open. */
const unanswered = computed(() => (adjustDialog.value ? [] : unansweredWrites('stock.adjust').map((write) => ({
  itemId: write.scope,
  item: items.value.find((item) => item.id === write.scope),
  request: write.body as StockAdjustmentRequest,
}))))

function openAdjust(item: StockItem) {
  selected.value = item
  adjustWrite.begin(item.id)
  // An adjustment that may have been saved comes back as it was sent, to retry
  const frozen = adjustWrite.frozenRequest() as StockAdjustmentRequest | null
  adjustForm.value = frozen ? { deltaKg: frozen.deltaKg, reason: frozen.reason } : { deltaKg: '', reason: '' }
  adjustDialog.value = true
}

async function adjust() {
  const item = selected.value
  const deltaKg = parseNumber(adjustForm.value.deltaKg)
  if (!item || deltaKg === null) {
    return
  }
  try {
    const result = await adjustWrite.send(
      { feedType: item.feedType, deltaKg, reason: adjustForm.value.reason.trim() },
      adjustStock,
    )
    if (result) {
      notifyStore.notify('Stock adjusted')
      adjustDialog.value = false
      await afterWrite()
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  }
}

// --- Price and threshold ---

const settingsDialog = ref(false)
const settingsForm = ref({ sellingPrice: '' as string | number, threshold: '' as string | number })
const settingsAction = useApiAction(updateStockSettings, { successMessage: 'Saved' })

function openSettings(item: StockItem) {
  selected.value = item
  settingsForm.value = { sellingPrice: item.sellingPrice ?? '', threshold: item.threshold ?? '' }
  settingsDialog.value = true
}

async function saveSettings() {
  const item = selected.value
  if (!item) {
    return
  }
  // The warehouse replaces both: a field left empty clears it
  const result = await settingsAction.execute(item.id, {
    sellingPrice: parseNumber(settingsForm.value.sellingPrice),
    threshold: parseNumber(settingsForm.value.threshold),
  })
  if (result) {
    settingsDialog.value = false
    await refresh()
  }
}

// --- Reservations ---

const reserveDialog = ref(false)
const reserveForm = ref({ companyId: null as string | null, kg: '' as string | number })
const reserveAction = useApiAction(setReservation, { successMessage: 'Reservation saved' })
const canReserve = computed(() => Boolean(reserveForm.value.companyId)
  && (parseNumber(reserveForm.value.kg) ?? -1) >= 0)

function openReserve(item: StockItem) {
  selected.value = item
  reserveForm.value = { companyId: null, kg: '' }
  reserveDialog.value = true
}

// Choosing a company shows what is held for it now
watch(() => reserveForm.value.companyId, (companyId) => {
  const item = selected.value
  if (!item || !companyId) {
    return
  }
  const current = reservationsOf(item).find((reservation) => reservation.companyId === companyId)
  reserveForm.value.kg = current?.reservedKg ?? 0
})

async function reserve() {
  const item = selected.value
  const kg = parseNumber(reserveForm.value.kg)
  if (!item || !reserveForm.value.companyId || kg === null) {
    return
  }
  const result = await reserveAction.execute({ companyId: reserveForm.value.companyId, feedType: item.feedType, kg })
  if (result) {
    reserveDialog.value = false
    await refresh()
  }
}
</script>

<style scoped>
.stock-bar {
  display: flex;
  height: 22px;
  border-radius: 6px;
  overflow: hidden;
  background: #E2E8F0;
}
.swatch {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 2px;
  margin-right: 4px;
  vertical-align: -1px;
}
</style>
