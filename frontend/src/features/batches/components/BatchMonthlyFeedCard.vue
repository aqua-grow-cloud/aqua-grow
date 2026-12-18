<template>
  <v-card class="rounded-lg" elevation="2">
    <v-card-title class="py-4 px-6 d-flex align-center">
      <v-icon color="primary" class="mr-2">mdi-food-apple</v-icon>
      Monthly Feed
    </v-card-title>
    <v-divider></v-divider>
    <v-card-text v-if="isError" class="text-error">Could not load feed records.</v-card-text>
    <v-card-text v-else-if="isLoading" class="text-grey">Loading feed records…</v-card-text>
    <v-card-text v-else-if="pivot.rows.length === 0" class="text-grey">
      No feed records for this batch yet.
    </v-card-text>
    <v-table v-else density="compact">
      <thead>
        <tr>
          <th>Month</th>
          <th v-for="type in pivot.feedTypes" :key="type" class="text-right">{{ type }} (kg)</th>
          <th class="text-right">Total (kg)</th>
          <th class="text-right">Feedings</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in pivot.rows" :key="row.key">
          <td class="py-2">
            {{ row.month }}
            <div v-for="name in row.harvested" :key="name">
              <v-chip size="x-small" color="success" variant="tonal" prepend-icon="mdi-fish">{{ name }} harvested</v-chip>
            </div>
          </td>
          <td v-for="type in pivot.feedTypes" :key="type" class="text-right">{{ kg(row.byType[type]) }}</td>
          <td class="text-right font-weight-bold">{{ kg(row.total) }}</td>
          <td class="text-right">{{ row.feedings }}</td>
        </tr>
      </tbody>
      <tfoot>
        <tr class="font-weight-bold">
          <td>Total</td>
          <td v-for="type in pivot.feedTypes" :key="type" class="text-right">{{ kg(pivot.totals.byType[type]) }}</td>
          <td class="text-right">{{ kg(pivot.totals.total) }}</td>
          <td class="text-right">{{ pivot.totals.feedings }}</td>
        </tr>
      </tfoot>
    </v-table>
  </v-card>
</template>

<script setup lang="ts">
import {computed} from 'vue';
import type {FishStockEvent} from '@/api/manual/types';
import {feedLogService} from '../../operations/api/feedLogService';
import {buildMonthlyFeed} from './monthlyFeed';

const props = defineProps<{
  batchId: string;
  events: FishStockEvent[];
  fishTypeNames: Record<string, string>;
}>();

const { data: feedLogs, isLoading, isError } = feedLogService.useGetByBatch(props.batchId);

const pivot = computed(() => buildMonthlyFeed(feedLogs.value ?? [], props.events, props.fishTypeNames));

function kg(value: number | undefined): string {
  return value ? value.toLocaleString('en-IN', { maximumFractionDigits: 2 }) : '–';
}
</script>
