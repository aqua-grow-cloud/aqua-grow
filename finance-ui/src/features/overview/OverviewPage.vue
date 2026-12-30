<template>
  <v-container fluid>
    <PageHeader :title="formatMonth(month)">
      <template #actions>
        <v-btn color="primary" variant="flat" prepend-icon="mdi-plus" size="small" to="/expenses/new">Add expense</v-btn>
      </template>
    </PageHeader>

    <v-row dense class="mb-2">
      <v-col v-for="card in cards" :key="card.name" cols="6" md="3">
        <v-card :data-test="card.name" variant="flat" class="rounded-lg pa-3 fill-height">
          <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
          <div class="text-h6">{{ card.value === undefined ? '-' : rupees(card.value) }}</div>
          <div v-if="card.note" class="text-caption text-grey-darken-1">{{ card.note }}</div>
        </v-card>
      </v-col>
    </v-row>
    <SummaryCards :summary="summary.data.value" without-spent />

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg mb-3">
      <v-card-title class="text-subtitle-1">To do</v-card-title>
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-list v-if="waiting.length + lost.length > 0" density="comfortable">
        <v-list-item
          v-for="task in waiting"
          :key="task.to"
          :title="task.title"
          :to="task.to"
          append-icon="mdi-chevron-right"
        />
        <v-list-item
          v-for="payment in lost"
          :key="payment.id"
          :data-test="`lost-${payment.id}`"
          :disabled="checking === payment.id"
          @click="offerReversal(payment.id)"
        >
          <v-list-item-title class="text-wrap">{{ lostTitle(payment) }}</v-list-item-title>
          <v-list-item-subtitle class="text-wrap">
            {{ formatDay(payment.date) }}, {{ PAYMENT_METHODS[payment.method] }}
          </v-list-item-subtitle>
          <template #append>
            <v-progress-circular v-if="checking === payment.id" indeterminate size="20" width="2" />
            <v-icon v-else icon="mdi-chevron-right" />
          </template>
        </v-list-item>
      </v-list>
      <v-card-text v-else-if="!isLoading && !loadError && !owing.error.value" class="text-grey-darken-1">
        Nothing is waiting
      </v-card-text>
    </v-card>

    <v-alert v-if="sourceError" type="error" variant="tonal" class="mb-3">
      {{ sourceError }}
      <template #append>
        <v-btn data-test="retry-money" size="small" variant="outlined" @click="retry">Try again</v-btn>
      </template>
    </v-alert>
    <MoneyCharts v-if="money" v-bind="money" />
    <v-progress-linear v-else-if="!moneyError" indeterminate color="primary" />

    <SaleReversalDialog v-if="reversing" :payment="reversing" @done="reversed()" />
  </v-container>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDay, formatMonth, lastDayOf, rupees, today } from '@/api/format'
import { PAYMENT_METHODS, type SalePayment, type Todo } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { billForm } from '../companies/billForm'
import { type ExpenseQuery, useExpenses, useSummary } from '../expenses/api/expensesApi'
import SummaryCards from '../expenses/components/SummaryCards.vue'
import { useRefreshSales, useSaleSummary, useSaleTodo } from '../income/api/salesApi'
import SaleReversalDialog from '../income/components/SaleReversalDialog.vue'
import { renewalForm } from '../leases/leaseForm'
import { payRun } from '../pay/payForm'
import { useTodos } from './api/todosApi'
import { useMoneySources } from './useMoneySources'

/** Loaded apart from the page, so that the chart library comes only with the charts. */
const MoneyCharts = defineAsyncComponent(() => import('./components/MoneyCharts.vue'))

const month = today().slice(0, 7)
const thisMonth = ref({ from: `${month}-01`, to: lastDayOf(month) })
const summary = useSummary(thisMonth)
const saleSummary = useSaleSummary(thisMonth)
const owing = useSaleTodo()

const { money, error: moneyError, retry: retryMoney } = useMoneySources()

/** A figure that could not be read is left out, never shown as nothing */
const cards = computed(() => {
  const sales = saleSummary.error.value ? undefined : saleSummary.data.value
  return [
    { name: 'sold', label: 'Sold', value: sales?.sold },
    { name: 'spent', label: 'Spent', value: summary.data.value?.spent },
    { name: 'received', label: 'Received', value: sales?.received },
    { name: 'owed', label: 'Owed by buyers', value: sales?.owed, note: 'For harvests of every date' },
  ]
})

/** Why something of the sales or the charts is missing */
const sourceError = computed(() => {
  const failed = [saleSummary, owing].find((query) => query.error.value)
  return moneyError.value ?? (failed ? errorMessage(failed.error.value) : null)
})

function retry() {
  retryMoney()
  const failed = [saleSummary, owing].filter((query) => query.isError.value)
  failed.forEach((query) => query.refetch())
}

/** How many expenses match, of every month. */
const count = (filter: Partial<ExpenseQuery>) => useExpenses(ref({ ...filter, page: 0, size: 1 }))
const review = count({ needsReview: true })
const unpaid = count({ status: 'UNPAID' })
const partPaid = count({ status: 'PART_PAID' })

const words = (total: number, one: string, many: string) => `${total} ${total === 1 ? one : many}`

const todos = useTodos()

function describe(todo: Todo): { title: string; to: string } {
  switch (todo.kind) {
    case 'LEASE_ENDING': return {
      title: `Lease for ${todo.ponds.join(', ')} ends ${formatDay(todo.endsOn)}. Renew it?`,
      to: renewalForm(todo.leaseId),
    }
    case 'BILL_MISSING': return {
      title: `Bill from ${todo.companyName} for ${formatMonth(todo.month)} is not entered`,
      to: billForm(todo.companyId, todo.month),
    }
    case 'PAY_NOT_CONFIRMED': return {
      title: `${words(todo.workers, 'worker is', 'workers are')} not paid for ${formatMonth(todo.month)}`,
      to: payRun(todo.month),
    }
  }
}

const openSales = computed(() => (owing.error.value ? 0 : owing.data.value?.open ?? 0))
const lost = computed(() => (owing.error.value ? [] : owing.data.value?.withoutHarvest ?? []))

const reversing = ref<SalePayment | null>(null)
const refreshSales = useRefreshSales()

const notifyStore = useNotifyStore()
/** The payment being looked up again */
const checking = ref<string | null>(null)

/** Money given back is a negative payment. */
const lostTitle = ({ amount }: SalePayment) => (amount < 0
  ? `${rupees(-amount)} given back has lost its harvest`
  : `A payment of ${rupees(amount)} has lost its harvest`)

/** The list can be a moment old, so it is asked again before a reversal is offered. */
async function offerReversal(id: string) {
  if (checking.value !== null) {
    return
  }
  checking.value = id
  const fresh = await owing.refetch()
  checking.value = null
  if (fresh.isError) {
    return
  }
  reversing.value = fresh.data?.withoutHarvest.find((payment) => payment.id === id) ?? null
  if (reversing.value === null) {
    notifyStore.notify('This payment is no longer waiting')
  }
}

async function reversed() {
  reversing.value = null
  await refreshSales()
}

const waiting = computed(() => [...(todos.data.value ?? []).map(describe), ...[
  {
    total: review.data.value?.total ?? 0,
    title: words(review.data.value?.total ?? 0, 'copied expense needs a type', 'copied expenses need a type'),
    to: '/expenses?needsReview=true',
  },
  {
    total: unpaid.data.value?.total ?? 0,
    title: words(unpaid.data.value?.total ?? 0, 'unpaid expense', 'unpaid expenses'),
    to: '/expenses?status=UNPAID',
  },
  {
    total: partPaid.data.value?.total ?? 0,
    title: words(partPaid.data.value?.total ?? 0, 'part-paid expense', 'part-paid expenses'),
    to: '/expenses?status=PART_PAID',
  },
  {
    total: openSales.value,
    title: words(openSales.value, 'harvest is not fully paid', 'harvests are not fully paid'),
    to: '/income?open=true',
  },
].filter((task) => task.total > 0)])

const queries = [summary, todos, review, unpaid, partPaid]
const isLoading = computed(() => [...queries, owing].some((query) => query.isLoading.value))
const loadError = computed(() => {
  const failed = queries.find((query) => query.error.value)
  return failed ? errorMessage(failed.error.value) : null
})
</script>
