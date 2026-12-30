<template>
  <v-row class="mt-4">
    <v-col cols="12" md="7">
      <MonthlyFinanceWidget :expenditures="expenses" :harvest-logs="harvestLogs" />
    </v-col>
    <v-col cols="12" md="5">
      <BatchProfitabilityWidget :expenditures="expenses" :harvest-logs="harvestLogs" :is-loading="isLoading" />
    </v-col>
  </v-row>
</template>

<script setup lang="ts">
import type { HarvestLog } from '@/api/generated/model';
import { useFarmExpenses } from '../../finance/composables/useFarmExpenses';
import BatchProfitabilityWidget from './BatchProfitabilityWidget.vue';
import MonthlyFinanceWidget from './MonthlyFinanceWidget.vue';

/** For a farm app that keeps its own money: with the finance service, these charts are in the finance app. */
defineProps<{ harvestLogs: HarvestLog[] }>();

const { expenses, isLoading } = useFarmExpenses();
</script>
