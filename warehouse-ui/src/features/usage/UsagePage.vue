<template>
  <v-container fluid>
    <PageHeader title="Feed usage" />

    <v-row dense class="mb-2">
      <v-col cols="12" sm="4" md="3">
        <v-select
          v-model="feedType"
          :items="feedTypeOptions"
          label="Feed type"
          variant="outlined"
          density="compact"
          hide-details
        />
      </v-col>
      <v-col cols="6" sm="3" md="2">
        <v-text-field v-model="from" label="From" type="month" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" sm="3" md="2">
        <v-text-field v-model="to" label="To" type="month" variant="outlined" density="compact" hide-details />
      </v-col>
    </v-row>
    <p class="text-caption text-grey mb-4">Net kg by feeding date: feed issued less feed returned.</p>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table density="compact" class="usage-table">
        <thead>
          <tr>
            <th>Company</th>
            <th v-for="month in months" :key="month" class="text-right">{{ formatMonth(month) }}</th>
            <th class="text-right font-weight-bold">Total</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!isLoading && pivot.companies.length === 0">
            <td :colspan="months.length + 2" class="text-center text-grey py-6">No feed issued in these months</td>
          </tr>
          <template v-for="company in pivot.companies" :key="company.companyId">
            <tr :data-test="`company-${company.companyId}`" class="company-row" @click="toggle(company.companyId)">
              <td class="text-no-wrap">
                <v-icon size="small" class="mr-1">
                  {{ open.has(company.companyId) ? 'mdi-chevron-down' : 'mdi-chevron-right' }}
                </v-icon>
                <span class="font-weight-medium">{{ company.name }}</span>
              </td>
              <td v-for="(kg, index) in company.byMonth" :key="index" class="text-right">{{ cell(kg) }}</td>
              <td class="text-right font-weight-bold">{{ formatKg(company.total) }}</td>
            </tr>
            <template v-if="open.has(company.companyId)">
              <tr
                v-for="batch in company.batches"
                :key="batch.batchId"
                :data-test="`batch-${batch.batchId}`"
                class="batch-row"
              >
                <td class="pl-10 text-grey-darken-1">{{ batch.name }}</td>
                <td v-for="(kg, index) in batch.byMonth" :key="index" class="text-right text-grey-darken-1">
                  {{ cell(kg) }}
                </td>
                <td class="text-right text-grey-darken-1">{{ formatKg(batch.total) }}</td>
              </tr>
            </template>
          </template>
        </tbody>
        <tfoot v-if="pivot.companies.length > 0">
          <tr class="font-weight-bold">
            <td>Total</td>
            <td v-for="(kg, index) in pivot.totals" :key="index" class="text-right">{{ cell(kg) }}</td>
            <td data-test="grand-total" class="text-right">{{ formatKg(pivot.grandTotal) }}</td>
          </tr>
        </tfoot>
      </v-table>
    </v-card>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatKg, formatMonth } from '@/api/format'
import PageHeader from '@/components/PageHeader.vue'
import { useStock } from '@/features/stock/api/stockApi'
import { useUsage, type UsageQuery } from './api/usageApi'
import { currentMonth, monthsBefore, monthsBetween, pivotUsage } from './pivot'

const ALL_FEED_TYPES = 'All feed types'

const to = ref(currentMonth())
const from = ref(monthsBefore(to.value, 11))
const feedType = ref<string | null>(null)

const { data: stock } = useStock()
const feedTypeOptions = computed(() => [
  { title: ALL_FEED_TYPES, value: null },
  ...(stock.value ?? []).map((item) => ({ title: item.feedType, value: item.feedType })),
])

const query = computed<UsageQuery>(() => ({ from: from.value, to: to.value, feedType: feedType.value }))
const { data, isLoading, error } = useUsage(query)

const months = computed(() => (from.value && to.value ? monthsBetween(from.value, to.value) : []))
const pivot = computed(() => pivotUsage(data.value ?? [], months.value))
const loadError = computed(() => (error.value ? errorMessage(error.value) : null))

const open = ref(new Set<string>())

function toggle(companyId: string) {
  const next = new Set(open.value)
  if (!next.delete(companyId)) {
    next.add(companyId)
  }
  open.value = next
}

function cell(kg: number): string {
  return kg === 0 ? '-' : formatKg(kg)
}
</script>

<style scoped>
.company-row {
  cursor: pointer;
}
.batch-row td {
  font-size: 0.8rem;
}
</style>
