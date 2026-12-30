<template>
  <v-container fluid>
    <PageHeader title="Income" />

    <v-row dense class="mb-2">
      <v-col cols="6" md="2">
        <v-text-field v-model="from" label="From" type="date" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" md="2">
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
      <v-col cols="12" md="2">
        <v-select
          v-model="state"
          :items="STATE_OPTIONS"
          label="Status"
          variant="outlined"
          density="compact"
          hide-details
        />
      </v-col>
    </v-row>

    <v-alert v-if="unansweredGroup" type="warning" variant="tonal" density="compact" class="mb-4">
      Finance did not answer when you marked harvests as paid in full. The payments may have been recorded. Finish it
      here rather than ticking them again.
      <template #append>
        <v-btn data-test="finish-pay-all" size="small" variant="outlined" @click="dialog = { kind: 'payAll' }">Finish</v-btn>
      </template>
    </v-alert>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">
      {{ loadError }}
      <template #append>
        <v-btn data-test="retry" size="small" variant="outlined" @click="list.refetch()">Try again</v-btn>
      </template>
    </v-alert>

    <!-- Nothing read earlier stays beside an error -->
    <template v-else>
      <v-row v-if="shown" dense class="mb-1">
        <v-col v-for="card in cards" :key="card.name" cols="12" sm="4">
          <v-card :data-test="card.name" variant="outlined" class="rounded-lg pa-3 fill-height">
            <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
            <div class="text-subtitle-1 text-sm-h6 font-weight-bold">{{ rupees(card.value) }}</div>
          </v-card>
        </v-col>
      </v-row>

      <div v-if="owing.length > 0" class="d-flex align-center flex-wrap ga-2 mb-2">
        <v-checkbox-btn
          data-test="tick-all"
          :model-value="allTicked"
          :indeterminate="!allTicked && chosen.length > 0"
          label="Tick all that are owed on this page"
          class="flex-0-0"
          @update:model-value="tickAll"
        />
        <v-spacer />
        <v-btn
          v-if="chosen.length > 0"
          data-test="pay-all"
          color="primary"
          variant="flat"
          size="small"
          @click="dialog = { kind: 'payAll' }"
        >
          Mark as paid in full ({{ chosen.length }})
        </v-btn>
      </div>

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
            <div class="d-flex align-center ga-2">
              <v-checkbox-btn
                v-if="item.due > 0"
                :model-value="ticked.has(item.id)"
                :disabled="mayNotTick(item)"
                :aria-label="tickLabel(item)"
                class="flex-0-0"
                @update:model-value="tick(item)"
              />
              <span class="font-weight-medium flex-grow-1">{{ buyerName(item) }}</span>
              <span class="font-weight-medium text-no-wrap">{{ rupees(item.amount) }}</span>
            </div>
            <div class="text-body-2 text-grey-darken-1">
              {{ day(item) }}, {{ batchName(item) }}, {{ weight(item) }}
            </div>
            <div v-if="item.paid !== 0" class="text-body-2 text-grey-darken-1">Paid {{ rupees(item.paid) }}</div>
            <div class="d-flex justify-space-between align-center ga-2">
              <SaleStatusChip :sale="item" />
              <v-btn :data-test="`details-${item.id}`" size="small" variant="text" @click="openSale(item)">
                Details
              </v-btn>
            </div>
          </div>
        </template>
        <v-table v-else density="comfortable">
          <thead>
            <tr>
              <th><span class="d-sr-only">Tick</span></th>
              <th>Date</th>
              <th>Buyer</th>
              <th>Batch</th>
              <th class="text-right">Weight</th>
              <th class="text-right">Sold</th>
              <th class="text-right">Paid</th>
              <th class="text-right">Owed</th>
              <th>Status</th>
              <th class="text-right">Actions</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="shown?.items.length === 0">
              <td colspan="10" class="text-center text-grey py-6">No sales match</td>
            </tr>
            <tr v-for="item in shown?.items ?? []" :key="item.id" :data-test="`row-${item.id}`">
              <td>
                <v-checkbox-btn
                  v-if="item.due > 0"
                  :model-value="ticked.has(item.id)"
                  :disabled="mayNotTick(item)"
                  :aria-label="tickLabel(item)"
                  @update:model-value="tick(item)"
                />
              </td>
              <td class="text-no-wrap">{{ day(item) }}</td>
              <td>{{ buyerName(item) }}</td>
              <td>{{ batchName(item) }}</td>
              <td class="text-right text-no-wrap">{{ weight(item) }}</td>
              <td class="text-right text-no-wrap">{{ rupees(item.amount) }}</td>
              <td class="text-right text-no-wrap">{{ rupees(item.paid) }}</td>
              <td class="text-right text-no-wrap">{{ rupees(Math.max(item.due, 0)) }}</td>
              <td><SaleStatusChip :sale="item" /></td>
              <td class="text-right">
                <v-btn :data-test="`details-${item.id}`" size="small" variant="text" @click="openSale(item)">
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
      v-if="dialog?.kind === 'details'"
      :key="dialog.sale.id"
      :sale="dialog.sale"
      :buyer="buyerName(dialog.sale)"
      :batch="batchName(dialog.sale)"
      :weight="weight(dialog.sale)"
      @close="dialog = null"
      @pay="(sale) => dialog = { kind: 'pay', sale }"
      @reverse="(payment) => dialog = { kind: 'reverse', sale: openedSale!, payment }"
    />
    <SalePaymentDialog
      v-else-if="dialog?.kind === 'pay'"
      :sale="dialog.sale"
      :buyer="buyerName(dialog.sale)"
      @close="finish({ kind: 'details', sale: dialog.sale })"
      @saved="finish({ kind: 'details', sale: openedSale! })"
    />
    <SaleReversalDialog
      v-else-if="dialog?.kind === 'reverse'"
      :payment="dialog.payment"
      @done="finish({ kind: 'details', sale: openedSale! })"
    />
    <PayInFullDialog
      v-else-if="dialog?.kind === 'payAll'"
      :sales="chosen"
      @refused="refresh()"
      @close="finish()"
      @saved="paidAll()"
    />
  </v-container>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useDisplay } from 'vuetify'

import { errorMessage } from '@/api/client'
import { useBatches } from '@/api/farm'
import { formatDay, rupees } from '@/api/format'
import { type Sale, type SalePayment, SALE_STATUSES, type SaleStatus } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { PAY_IN_FULL, type SaleQuery, useRefreshSales, useSales } from './api/salesApi'
import PayInFullDialog from './components/PayInFullDialog.vue'
import SaleDetails from './components/SaleDetails.vue'
import SalePaymentDialog from './components/SalePaymentDialog.vue'
import SaleReversalDialog from './components/SaleReversalDialog.vue'
import SaleStatusChip from './components/SaleStatusChip.vue'

const PAGE_SIZE = 50
/** How long typing has to stop before the buyer is asked for */
const TYPING_PAUSE_MS = 300
/** The service takes no more at once */
const MAX_AT_ONCE = 100

/** 'OPEN' is what is unpaid or part-paid */
type State = SaleStatus | 'OPEN' | null

const STATE_OPTIONS = [
  { value: null, title: 'Any status' },
  { value: 'OPEN', title: 'Not fully paid' },
  ...Object.entries(SALE_STATUSES).map(([value, title]) => ({ value, title })),
]

/** Too narrow for the table */
const { smAndDown } = useDisplay()

// --- Filters ---

const from = ref('')
const to = ref('')
const batchId = ref<string | null>(null)
/** As typed; clearing the field makes it null */
const buyer = ref<string | null>('')
const soughtBuyer = ref('')
/** A link to what is not fully paid shows it whatever its date */
const state = ref<State>(useRoute().query.open === 'true' ? 'OPEN' : null)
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
  status: state.value === 'OPEN' ? undefined : state.value ?? undefined,
  open: state.value === 'OPEN' || undefined,
  page: page.value - 1,
  size: PAGE_SIZE,
}))
watch([from, to, batchId, soughtBuyer, state], () => { page.value = 1 }, { flush: 'sync' })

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

// --- Ticks, of harvests with money owed on the page shown ---

const ticked = ref(new Set<string>())
watch([from, to, batchId, soughtBuyer, state, page], () => ticked.value.clear())

const owing = computed(() => (shown.value?.items ?? []).filter((item) => item.due > 0))
const chosen = computed(() => owing.value.filter((item) => ticked.value.has(item.id)))
// A harvest no longer owed leaves the ticks, or a reversal would bring it back ticked. An unread list says nothing.
watch(shown, (listed) => {
  if (listed) {
    const owed = new Set(owing.value.map((item) => item.id))
    ticked.value.forEach((id) => owed.has(id) || ticked.value.delete(id))
  }
})
const allTicked = computed(() => chosen.value.length > 0
  && chosen.value.length === Math.min(owing.value.length, MAX_AT_ONCE))

const mayNotTick = (sale: Sale) => !ticked.value.has(sale.id) && chosen.value.length >= MAX_AT_ONCE
const tickLabel = (sale: Sale) => `Tick ${buyerName(sale)}, ${day(sale)}, ${rupees(sale.due)} owed`

function tick(sale: Sale) {
  if (ticked.value.has(sale.id)) {
    ticked.value.delete(sale.id)
  } else if (!mayNotTick(sale)) {
    ticked.value.add(sale.id)
  }
}

function tickAll() {
  ticked.value = new Set(allTicked.value ? [] : owing.value.slice(0, MAX_AT_ONCE).map((item) => item.id))
}

const cards = computed(() => (shown.value ? [
  { name: 'sold', label: 'Sold', value: shown.value.totals.sold },
  { name: 'paid', label: 'Paid', value: shown.value.totals.paid },
  { name: 'owed', label: 'Owed', value: shown.value.totals.owed },
] : []))

// --- Dialogs, one at a time ---

type Dialog =
  | { kind: 'details' | 'pay'; sale: Sale }
  | { kind: 'reverse'; sale: Sale; payment: SalePayment }
  | { kind: 'payAll' }

const dialog = ref<Dialog | null>(null)
/** The sale whose dialog is open */
const openedSale = computed(() => (dialog.value && dialog.value.kind !== 'payAll' ? dialog.value.sale : null))

const openSale = (sale: Sale) => { dialog.value = { kind: 'details', sale } }

const groupUnanswered = () => unansweredWrites(PAY_IN_FULL).length > 0
const unansweredGroup = ref(groupUnanswered())
watch(dialog, () => { unansweredGroup.value = groupUnanswered() })

const refresh = useRefreshSales()

/** After a write, or a form closed without an answer: shows what is next, with fresh figures. */
async function finish(next: Dialog | null = null) {
  dialog.value = next
  await refresh()
}

async function paidAll() {
  ticked.value.clear()
  await finish()
}
</script>
