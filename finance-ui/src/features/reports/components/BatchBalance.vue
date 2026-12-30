<template>
  <h2 class="text-subtitle-1 font-weight-bold mt-6">Balance per batch</h2>
  <p class="text-caption text-grey-darken-1 mb-2">All months: every harvest, and expenses up to today.</p>

  <v-alert v-if="error" type="error" variant="tonal">
    {{ error }}
    <template #append>
      <v-btn data-test="retry-money" size="small" variant="outlined" @click="retry">Try again</v-btn>
    </template>
  </v-alert>
  <v-card v-else variant="outlined" class="rounded-lg">
    <v-progress-linear v-if="!rows" indeterminate color="primary" />
    <v-table v-else density="compact">
      <thead>
        <tr>
          <th>Batch</th>
          <th class="text-right">Spent</th>
          <th class="text-right">Sold</th>
          <th class="text-right">Net</th>
        </tr>
      </thead>
      <tbody>
        <tr v-if="rows.length === 0">
          <td colspan="4" class="text-center text-grey py-6">No sales or expenses yet</td>
        </tr>
        <tr v-for="row in rows" :key="row.batchId ?? 'none'" :data-test="`balance-${row.batchId ?? 'none'}`">
          <td>{{ row.name }}</td>
          <td class="text-right text-no-wrap">{{ rupees(row.spent) }}</td>
          <td class="text-right text-no-wrap">{{ rupees(row.sold) }}</td>
          <td class="text-right text-no-wrap" :class="{ 'text-error': row.net < 0 }">{{ rupees(row.net) }}</td>
        </tr>
      </tbody>
      <tfoot v-if="rows.length > 0">
        <tr data-test="balance-total" class="font-weight-bold">
          <td>Total</td>
          <td class="text-right text-no-wrap">{{ rupees(total.spent) }}</td>
          <td class="text-right text-no-wrap">{{ rupees(total.sold) }}</td>
          <td class="text-right text-no-wrap" :class="{ 'text-error': total.net < 0 }">{{ rupees(total.net) }}</td>
        </tr>
      </tfoot>
    </v-table>
  </v-card>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { rupees, sumRupees } from '@/api/format'
import { moneyByBatch } from '../../overview/money'
import { useMoneySources } from '../../overview/useMoneySources'

const { money, error, retry } = useMoneySources()

const rows = computed(() =>
  money.value && moneyByBatch(money.value.sales, money.value.expenses, money.value.batches))

const total = computed(() => {
  const spent = sumRupees(...(rows.value ?? []).map((row) => row.spent))
  const sold = sumRupees(...(rows.value ?? []).map((row) => row.sold))
  return { spent, sold, net: sumRupees(sold, -spent) }
})
</script>
