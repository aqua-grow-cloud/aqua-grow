<template>
  <v-container fluid>
    <PageHeader :title="formatMonth(month)">
      <template #actions>
        <v-btn color="primary" variant="flat" prepend-icon="mdi-plus" size="small" to="/expenses/new">Add expense</v-btn>
      </template>
    </PageHeader>

    <v-row dense class="mb-2">
      <v-col cols="6" md="3">
        <v-card data-test="sold" variant="flat" class="rounded-lg pa-3 fill-height">
          <div class="text-caption text-grey-darken-1">Sold</div>
          <div class="text-h6">{{ sold === undefined ? '-' : rupees(sold) }}</div>
        </v-card>
      </v-col>
    </v-row>
    <SummaryCards :summary="summary.data.value" />

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg mb-3">
      <v-card-title class="text-subtitle-1">To do</v-card-title>
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-list v-if="waiting.length > 0" density="comfortable">
        <v-list-item
          v-for="task in waiting"
          :key="task.to"
          :title="task.title"
          :to="task.to"
          append-icon="mdi-chevron-right"
        />
      </v-list>
      <v-card-text v-else-if="!isLoading && !loadError" class="text-grey-darken-1">Nothing is waiting</v-card-text>
    </v-card>

    <v-alert v-if="moneyError" type="error" variant="tonal">
      {{ moneyError }}
      <template #append>
        <v-btn data-test="retry-money" size="small" variant="outlined" @click="retry">Try again</v-btn>
      </template>
    </v-alert>
    <MoneyCharts v-else-if="money" v-bind="money" />
    <v-progress-linear v-else indeterminate color="primary" />
  </v-container>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDay, formatMonth, lastDayOf, rupees, today } from '@/api/format'
import type { Todo } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { billForm } from '../companies/billForm'
import { type ExpenseQuery, useExpenses, useSummary } from '../expenses/api/expensesApi'
import SummaryCards from '../expenses/components/SummaryCards.vue'
import { renewalForm } from '../leases/leaseForm'
import { payRun } from '../pay/payForm'
import { useTodos } from './api/todosApi'
import { moneyByMonth } from './money'
import { useMoneySources } from './useMoneySources'

/** Loaded apart from the page, so that the chart library comes only with the charts. */
const MoneyCharts = defineAsyncComponent(() => import('./components/MoneyCharts.vue'))

const month = today().slice(0, 7)
const summary = useSummary(ref({ from: `${month}-01`, to: lastDayOf(month) }))

const { sales, money, error: moneyError, retry } = useMoneySources()
/** What this month's harvests sold for; unknown unless the sales were read */
const sold = computed(() =>
  sales.data.value && !sales.error.value ? moneyByMonth(sales.data.value, [], [month])[0]!.sold : undefined)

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
].filter((task) => task.total > 0)])

const queries = [summary, todos, review, unpaid, partPaid]
const isLoading = computed(() => queries.some((query) => query.isLoading.value))
const loadError = computed(() => {
  const failed = queries.find((query) => query.error.value)
  return failed ? errorMessage(failed.error.value) : null
})
</script>
