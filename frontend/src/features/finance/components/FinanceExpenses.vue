<template>
  <v-card variant="outlined" class="rounded-lg shadow-sm">
    <v-card-title class="px-6 py-4 bg-slate-50 border-b d-flex align-center justify-space-between flex-wrap ga-2">
      <div>
        <v-icon icon="mdi-finance" color="primary" class="mr-2"></v-icon>
        Expenses
      </div>
      <v-btn :href="financeAppLink('/expenses')" target="_blank" color="primary" variant="flat" append-icon="mdi-open-in-new">
        Open the finance app
      </v-btn>
    </v-card-title>

    <ExpensesUnavailable v-if="unavailable" @retry="retry" />
    <div v-else-if="isLoading" class="d-flex justify-center py-8">
      <v-progress-circular indeterminate color="primary"></v-progress-circular>
    </div>
    <template v-else>
      <v-row dense class="px-6 pt-4">
        <v-col v-for="card in cards" :key="card.label" cols="6" md="3">
          <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
          <div class="text-h6">{{ rupees(card.value) }}</div>
          <div class="text-caption text-grey-darken-1">{{ card.note }}</div>
        </v-col>
      </v-row>

      <v-row dense class="px-6 py-4" data-test="filters">
        <v-col cols="12" sm="6" md="3">
          <v-select v-model="filters.batchId" :items="batchOptions" label="Batch" v-bind="field"></v-select>
        </v-col>
        <v-col cols="12" sm="6" md="3">
          <v-select v-model="filters.category" :items="optionsOf('category')" label="Type" v-bind="field"></v-select>
        </v-col>
        <v-col cols="12" sm="6" md="2">
          <v-select v-model="filters.subType" :items="optionsOf('subType')" label="Sub-Type" v-bind="field"></v-select>
        </v-col>
        <v-col cols="6" md="2">
          <v-text-field v-model="filters.from" type="date" label="From Date" v-bind="field"></v-text-field>
        </v-col>
        <v-col cols="6" md="2">
          <v-text-field v-model="filters.to" type="date" label="To Date" v-bind="field"></v-text-field>
        </v-col>
      </v-row>

      <v-data-table
        :headers="headers" :items="shown" item-value="id" hover :mobile="null" mobile-breakpoint="md" data-test="expenses"
      >
        <template #[`item.date`]="{ item }">{{ formatDate(item.date) }}</template>
        <template #[`item.batchId`]="{ item }">{{ batchName(item.batchId) }}</template>
        <template #[`item.amount`]="{ item }">
          <span class="font-weight-bold">{{ rupees(item.amount ?? 0) }}</span>
        </template>
      </v-data-table>
    </template>
  </v-card>
</template>

<script setup lang="ts">
import { computed, reactive } from 'vue';
import type { Expenditure } from '@/api/generated/model';
import { useBatches } from '../../batches/composables/useBatches';
import { financeAppLink } from '../api/financeClient';
import { useFarmExpenses } from '../composables/useFarmExpenses';
import ExpensesUnavailable from './ExpensesUnavailable.vue';

const { expenses, summary, unavailable, isLoading, retry } = useFarmExpenses();
const { getBatchById } = useBatches();

const field = { density: 'compact', variant: 'outlined', hideDetails: true, clearable: true } as const;
const headers = [
  { title: 'Date', key: 'date' },
  { title: 'Batch', key: 'batchId', sortable: false },
  { title: 'Type', key: 'category' },
  { title: 'Sub-Type', key: 'subType' },
  { title: 'Description', key: 'description', sortable: false },
  { title: 'Amount', key: 'amount', align: 'end' },
] as const;

const cards = computed(() => (summary.value ? [
  { label: 'Spent', value: summary.value.spent, note: 'All expenses up to today' },
  { label: 'Settled', value: summary.value.settled, note: 'Paid part of what is spent' },
  { label: 'Due', value: summary.value.due, note: 'Still to pay' },
  { label: 'Upcoming lease', value: summary.value.upcoming, note: 'Dated after today, paid or not' },
] : []));

const filters = reactive<Record<'batchId' | 'category' | 'subType' | 'from' | 'to', string | null>>({
  batchId: null, category: null, subType: null, from: null, to: null,
});

// The newest first; finance gives the oldest first
const shown = computed(() => [...expenses.value].reverse().filter((expense) =>
  (!filters.batchId || expense.batchId === filters.batchId)
  && (!filters.category || expense.category === filters.category)
  && (!filters.subType || expense.subType === filters.subType)
  && (!filters.from || (expense.date ?? '') >= filters.from)
  && (!filters.to || (expense.date ?? '') <= filters.to)));

function optionsOf(key: keyof Expenditure): string[] {
  return [...new Set(expenses.value.map((expense) => expense[key]).filter((value) => typeof value === 'string'))].sort();
}

const batchOptions = computed(() => optionsOf('batchId').map((id) => ({ title: batchName(id), value: id })));

function batchName(id?: string): string {
  if (!id) return 'General / Unallocated';
  const batch = getBatchById(id);
  return batch?.name || batch?.stockingDate || 'Unknown';
}

function rupees(value: number): string {
  const digits = Math.abs(value).toLocaleString('en-IN', {
    minimumFractionDigits: Number.isInteger(value) ? 0 : 2, maximumFractionDigits: 2,
  });
  return `${value < 0 ? '-' : ''}₹${digits}`;
}

function formatDate(date?: string): string {
  if (!date) return '-';
  return new Date(date).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
}
</script>
