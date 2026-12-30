<template>
  <v-container fluid>
    <PageHeader title="Reports">
      <template #actions>
        <v-btn
          data-test="export"
          variant="text"
          size="small"
          :disabled="rangeError !== null"
          :loading="exporting.pending.value"
          @click="exporting.execute(period, `expenses-${from}-to-${to}.csv`)"
        >
          Export
        </v-btn>
      </template>
    </PageHeader>

    <v-row dense class="mb-2">
      <v-col cols="6" sm="4" md="3">
        <v-text-field v-model="from" label="From" type="month" placeholder="2026-01" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" sm="4" md="3">
        <v-text-field v-model="to" label="To" type="month" placeholder="2026-12" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="12" sm="4" md="3">
        <v-select v-model="by" :items="GROUPINGS" label="Rows" variant="outlined" density="compact" hide-details />
      </v-col>
    </v-row>
    <p class="text-caption text-grey-darken-1 mb-4">Expenses up to today, by the date they belong to.</p>

    <v-alert v-if="rangeError" type="warning" variant="tonal" class="mb-4">{{ rangeError }}</v-alert>
    <v-alert v-else-if="error" type="error" variant="tonal" class="mb-4">{{ errorMessage(error) }}</v-alert>
    <v-card v-else variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table v-if="pivot" density="compact">
        <thead>
          <tr>
            <th>{{ by === 'batch' ? 'Batch' : 'Type' }}</th>
            <th v-for="month in months" :key="month" class="text-right text-no-wrap">{{ monthHeader(month) }}</th>
            <th class="text-right font-weight-bold">Total</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="pivot.groups.length === 0">
            <td :colspan="months.length + 2" class="text-center text-grey py-6">No expenses in these months</td>
          </tr>
          <template v-for="(group, index) in pivot.groups" :key="index">
            <tr>
              <td class="text-no-wrap">
                <button
                  type="button"
                  :data-test="`group-${group.name}`"
                  :aria-expanded="open.has(index)"
                  @click="toggle(index)"
                >
                  <v-icon size="small">{{ open.has(index) ? 'mdi-chevron-down' : 'mdi-chevron-right' }}</v-icon>
                  {{ group.name }}
                </button>
              </td>
              <td v-for="(amount, column) in group.byMonth" :key="column" class="text-right">{{ cell(amount) }}</td>
              <td class="text-right font-weight-bold">{{ rupees(group.total) }}</td>
            </tr>
            <template v-if="open.has(index)">
              <tr v-for="(part, partIndex) in group.parts" :key="partIndex" class="text-grey-darken-1">
                <td class="pl-10">{{ part.name }}</td>
                <td v-for="(amount, column) in part.byMonth" :key="column" class="text-right">{{ cell(amount) }}</td>
                <td class="text-right">{{ rupees(part.total) }}</td>
              </tr>
            </template>
          </template>
        </tbody>
        <tfoot v-if="pivot.groups.length > 0">
          <tr class="font-weight-bold">
            <td>Total</td>
            <td v-for="(amount, column) in pivot.totals" :key="column" class="text-right">{{ cell(amount) }}</td>
            <td data-test="grand-total" class="text-right">{{ rupees(pivot.grandTotal) }}</td>
          </tr>
        </tfoot>
      </v-table>
    </v-card>

    <BatchBalance />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { errorMessage } from '@/api/client'
import { lastDayOf, rupees, today } from '@/api/format'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import { downloadExpenses, type Period, useEntries } from '../expenses/api/expensesApi'
import BatchBalance from './components/BatchBalance.vue'
import { type GroupBy, monthsAfter, monthsBetween, pivotExpenses } from './pivot'

const MAX_MONTHS = 60
const GROUPINGS = [
  { value: 'batch', title: 'Batches, then types' },
  { value: 'type', title: 'Types, then batches' },
]

const thisMonth = today().slice(0, 7)
const to = ref(thisMonth)
const from = ref(monthsAfter(thisMonth, -11))
const by = ref<GroupBy>('batch')

const isMonth = (text: string | null) => /^2\d{3}-(0[1-9]|1[0-2])$/.test(text ?? '')
const rangeError = computed(() => {
  if (!isMonth(from.value) || !isMonth(to.value)) {
    return 'Choose the first and last month, written as 2026-12.'
  }
  if (from.value > to.value) {
    return 'From must not be after To.'
  }
  return monthsAfter(from.value, MAX_MONTHS) <= to.value ? `Choose at most ${MAX_MONTHS} months.` : null
})
const months = computed(() => (rangeError.value === null ? monthsBetween(from.value, to.value) : []))

const period = computed<Period>(() => ({ from: `${from.value}-01`, to: isMonth(to.value) ? lastDayOf(to.value) : '' }))
const { data, isLoading, error } = useEntries(period, computed(() => rangeError.value === null))
const pivot = computed(() => (data.value ? pivotExpenses(data.value, months.value, by.value) : null))

const exporting = useApiAction(downloadExpenses)

const oneYear = computed(() => new Set(months.value.map((month) => month.slice(0, 4))).size === 1)

function monthHeader(month: string): string {
  const [year, number] = month.split('-').map(Number) as [number, number]
  const name = new Date(year, number - 1, 1)
    .toLocaleDateString('en-US', oneYear.value ? { month: 'short' } : { month: 'short', year: 'numeric' })
  return month === thisMonth ? `${name} to date` : name
}

const cell = (amount: number) => (amount === 0 ? '-' : rupees(amount))

/** The groups that show their parts, by position: a new grouping or period closes them */
const open = ref(new Set<number>())
watch([by, data], () => { open.value = new Set() })

function toggle(index: number) {
  const next = new Set(open.value)
  if (!next.delete(index)) {
    next.add(index)
  }
  open.value = next
}
</script>
