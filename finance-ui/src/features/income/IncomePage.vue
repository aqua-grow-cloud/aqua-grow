<template>
  <v-container fluid>
    <PageHeader title="Income" />

    <v-row dense class="mb-2">
      <v-col cols="6" md="3">
        <v-text-field v-model="from" label="From" type="date" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" md="3">
        <v-text-field v-model="to" label="To" type="date" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" md="3">
        <v-select
          v-model="batchId"
          :items="batchOptions"
          label="Batch"
          :error-messages="batches.isError.value ? 'Batches could not be loaded' : []"
          hide-details="auto"
          variant="outlined"
          density="compact"
        />
      </v-col>
      <v-col cols="6" md="3">
        <v-text-field
          v-model="buyer"
          label="Buyer"
          clearable
          variant="outlined"
          density="compact"
          hide-details
        />
      </v-col>
    </v-row>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">
      {{ loadError }}
      <template #append>
        <v-btn data-test="retry" size="small" variant="outlined" @click="list.refetch()">Try again</v-btn>
      </template>
    </v-alert>

    <!-- Nothing read earlier stays beside an error -->
    <template v-else>
      <v-card v-if="shown" data-test="sold" variant="outlined" class="rounded-lg mb-3 pa-3">
        <div class="text-caption text-grey-darken-1">Sold</div>
        <div class="text-h6 font-weight-bold">{{ rupees(shown.totals.sold) }}</div>
      </v-card>

      <v-card variant="outlined" class="rounded-lg">
        <v-progress-linear v-if="list.isFetching.value" indeterminate color="primary" />
        <template v-if="smAndDown">
          <p v-if="shown?.items.length === 0" class="text-center text-grey py-6">No sales match</p>
          <div
            v-for="item in shown?.items ?? []"
            :key="item.id"
            :data-test="`row-${item.id}`"
            class="pa-3 border-b"
          >
            <div class="d-flex justify-space-between ga-2">
              <span class="font-weight-medium">{{ buyerName(item) }}</span>
              <span class="font-weight-medium text-no-wrap">{{ rupees(item.amount) }}</span>
            </div>
            <div class="text-body-2 text-grey-darken-1">
              {{ day(item) }}, {{ batchName(item) }}, {{ weight(item) }}
            </div>
            <div class="d-flex justify-end">
              <v-btn :data-test="`details-${item.id}`" size="small" variant="text" @click="opened = item">
                Details
              </v-btn>
            </div>
          </div>
        </template>
        <v-table v-else density="comfortable">
          <thead>
            <tr>
              <th>Date</th>
              <th>Buyer</th>
              <th>Batch</th>
              <th class="text-right">Weight</th>
              <th class="text-right">Amount</th>
              <th class="text-right">Actions</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="shown?.items.length === 0">
              <td colspan="6" class="text-center text-grey py-6">No sales match</td>
            </tr>
            <tr v-for="item in shown?.items ?? []" :key="item.id" :data-test="`row-${item.id}`">
              <td class="text-no-wrap">{{ day(item) }}</td>
              <td>{{ buyerName(item) }}</td>
              <td>{{ batchName(item) }}</td>
              <td class="text-right text-no-wrap">{{ weight(item) }}</td>
              <td class="text-right text-no-wrap">{{ rupees(item.amount) }}</td>
              <td class="text-right">
                <v-btn :data-test="`details-${item.id}`" size="small" variant="text" @click="opened = item">
                  Details
                </v-btn>
              </td>
            </tr>
          </tbody>
        </v-table>
      </v-card>
      <v-pagination v-if="pages > 1 || page > 1" v-model="page" :length="pages" density="comfortable" class="mt-2" />
    </template>

    <SaleDetails
      v-if="opened"
      :sale="opened"
      :buyer="buyerName(opened)"
      :batch="batchName(opened)"
      :weight="weight(opened)"
      @close="opened = null"
    />
  </v-container>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useDisplay } from 'vuetify'

import { errorMessage } from '@/api/client'
import { useBatches } from '@/api/farm'
import { formatDay, rupees } from '@/api/format'
import type { Sale } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { type SaleQuery, useSales } from './api/salesApi'
import SaleDetails from './components/SaleDetails.vue'

const PAGE_SIZE = 50
/** How long typing has to stop before the buyer is asked for */
const TYPING_PAUSE_MS = 300

/** Too narrow for the table */
const { smAndDown } = useDisplay()

// --- Filters ---

const from = ref('')
const to = ref('')
const batchId = ref<string | null>(null)
/** As typed; clearing the field makes it null */
const buyer = ref<string | null>('')
const soughtBuyer = ref('')
const page = ref(1)

let typing: ReturnType<typeof setTimeout> | undefined
watch(buyer, (typed) => {
  clearTimeout(typing)
  typing = setTimeout(() => { soughtBuyer.value = (typed ?? '').trim() }, TYPING_PAUSE_MS)
})
onUnmounted(() => clearTimeout(typing))

const query = computed<SaleQuery>(() => ({
  from: from.value || undefined,
  to: to.value || undefined,
  batchId: batchId.value ?? undefined,
  buyer: soughtBuyer.value || undefined,
  page: page.value - 1,
  size: PAGE_SIZE,
}))
watch([from, to, batchId, soughtBuyer], () => { page.value = 1 }, { flush: 'sync' })

const batches = useBatches()
const batchOptions = computed(() => [
  { value: null, title: 'All batches' },
  ...(batches.data.value ?? []).map(({ id, name }) => ({ value: id, title: name })),
])

const list = useSales(query)
const loadError = computed(() => (list.error.value ? errorMessage(list.error.value) : null))
const shown = computed(() => (loadError.value === null ? list.data.value : undefined))
const pages = computed(() => Math.ceil((shown.value?.total ?? 0) / PAGE_SIZE))

// --- A sale's words ---

const day = (sale: Sale) => (sale.date ? formatDay(sale.date) : 'No date')
const buyerName = (sale: Sale) => sale.buyer?.trim() || 'No buyer name'
const weight = (sale: Sale) => (sale.weightKg === null ? 'No weight' : `${sale.weightKg.toLocaleString('en-IN')} kg`)

function batchName(sale: Sale): string {
  if (!sale.batchId) {
    return 'No batch'
  }
  return batches.data.value?.find((batch) => batch.id === sale.batchId)?.name ?? 'Unknown batch'
}

const opened = ref<Sale | null>(null)
</script>
