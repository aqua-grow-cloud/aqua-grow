<template>
  <v-container fluid>
    <PageHeader title="Stock and reservations" />

    <p class="text-body-2 text-grey-darken-1 mb-4">
      A company can draw what is reserved for it plus the unreserved stock. New feed types arrive with an order's
      receipt.
    </p>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>
    <v-progress-linear v-if="stockLoading" indeterminate color="primary" class="mb-4" />

    <v-row>
      <v-col v-if="!stockLoading && items.length === 0" cols="12">
        <v-card variant="outlined" class="rounded-lg pa-6 text-center text-grey">
          No stock yet. Receive an order to add a feed type.
        </v-card>
      </v-col>
      <v-col v-for="item in items" :key="item.id" cols="12" md="6" lg="4">
        <v-card :data-test="`stock-${item.id}`" variant="outlined" class="rounded-lg h-100">
          <v-card-title class="d-flex align-center">
            <span>{{ item.feedType }}</span>
            <v-spacer />
            <v-chip v-if="isLow(item)" color="warning" size="small" label>Low stock</v-chip>
          </v-card-title>
          <v-card-text>
            <div class="text-h6 mb-1">{{ formatKg(item.onHandKg) }} kg on hand</div>
            <v-progress-linear
              :model-value="reservedShare(item)"
              color="primary"
              bg-color="grey-lighten-2"
              height="10"
              rounded
              class="mb-1"
            />
            <div class="d-flex text-caption mb-3">
              <span>{{ formatKg(reservedOf(item)) }} kg reserved</span>
              <v-spacer />
              <span>{{ formatKg(unreservedOf(item)) }} kg unreserved</span>
            </div>

            <div v-for="reservation in reservationsOf(item)" :key="reservation.companyId" class="mb-2">
              <div class="d-flex text-body-2">
                <span>{{ reservation.companyName || reservation.companyId }}</span>
                <v-spacer />
                <span>{{ formatKg(reservation.reservedKg) }} kg</span>
              </div>
              <v-progress-linear
                :model-value="share(reservation.reservedKg, item.onHandKg)"
                color="secondary"
                bg-color="grey-lighten-3"
                height="4"
                rounded
              />
            </div>

            <div class="text-caption text-grey-darken-1 mt-3">
              Selling price: {{ item.sellingPrice === null ? 'not set (draws are refused)' : formatMoney(item.sellingPrice) + ' per kg' }}
              · Low below: {{ item.threshold === null ? 'not set' : formatKg(item.threshold) + ' kg' }}
            </div>
          </v-card-text>
          <v-card-actions>
            <v-btn :data-test="`adjust-${item.id}`" size="small" variant="text" color="primary" @click="openAdjust(item)">
              Adjust
            </v-btn>
            <v-btn :data-test="`reserve-${item.id}`" size="small" variant="text" color="primary" @click="openReserve(item)">
              Reserve
            </v-btn>
            <v-btn
              :data-test="`settings-${item.id}`"
              size="small"
              variant="text"
              color="primary"
              @click="openSettings(item)"
            >
              Price
            </v-btn>
            <v-spacer />
            <v-btn size="small" variant="text" @click="historyFeedType = item.feedType">History</v-btn>
          </v-card-actions>
        </v-card>
      </v-col>
    </v-row>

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
            <td><v-chip :color="movementColor(movement.type)" size="x-small" label>{{ movement.type }}</v-chip></td>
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
          <v-btn variant="text" :disabled="adjustWrite.pending.value" @click="adjustDialog = false">Cancel</v-btn>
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
        <v-card-title>Reserve {{ selected.feedType }}</v-card-title>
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
import { formatDateTime, formatKg, formatMoney, parseNumber } from '@/api/format'
import type { MovementType, StockItem } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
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
  .filter((company) => company.status !== 'SUSPENDED')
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

function share(part: number, whole: number): number {
  return whole > 0 ? Math.min(100, (part / whole) * 100) : 0
}

function reservedShare(item: StockItem): number {
  return share(reservedOf(item), item.onHandKg)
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
const adjustWrite = useIdempotentWrite()
const canAdjust = computed(() => (parseNumber(adjustForm.value.deltaKg) ?? 0) !== 0
  && adjustForm.value.reason.trim().length > 0)

function openAdjust(item: StockItem) {
  selected.value = item
  adjustForm.value = { deltaKg: '', reason: '' }
  adjustWrite.begin()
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
