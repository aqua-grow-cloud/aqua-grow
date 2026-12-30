<template>
  <v-card variant="outlined" class="rounded-lg mb-3">
    <v-card-title class="d-flex align-center justify-space-between flex-wrap ga-2">
      <span class="text-subtitle-1">Sold and spent by month</span>
      <v-select
        v-model="count"
        :items="[3, 6, 12, 24]"
        label="Months"
        density="compact"
        variant="outlined"
        hide-details
        style="max-width: 100px"
      />
    </v-card-title>
    <div class="px-4 d-flex ga-2 flex-wrap">
      <v-chip color="success" size="small" variant="tonal">Sold: {{ rupees(totals.sold) }}</v-chip>
      <v-chip color="error" size="small" variant="tonal">Spent: {{ rupees(totals.spent) }}</v-chip>
      <v-chip data-test="months-net" :color="totals.net >= 0 ? 'primary' : 'error'" size="small" variant="tonal">
        Net: {{ rupees(totals.net) }}
      </v-chip>
    </div>
    <div role="img" :aria-label="`Sold, spent and net by month, last ${count} months`">
      <v-chart :option="monthlyOption" autoresize style="height: 300px" />
    </div>
  </v-card>

  <v-card variant="outlined" class="rounded-lg">
    <v-card-title class="text-subtitle-1">Finished batches</v-card-title>
    <v-card-text v-if="finished.length === 0" class="text-grey-darken-1">
      No finished batch has sales or expenses yet
    </v-card-text>
    <div v-else role="img" aria-label="Sold, spent and profit of each finished batch">
      <v-chart :option="batchOption" autoresize style="height: 240px" />
    </div>
  </v-card>
</template>

<script setup lang="ts">
import { BarChart, type BarSeriesOption, LineChart, type LineSeriesOption } from 'echarts/charts'
import {
  GridComponent, type GridComponentOption, LegendComponent, type LegendComponentOption, TooltipComponent,
  type TooltipComponentOption,
} from 'echarts/components'
import { type ComposeOption, use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'

import { computed, ref } from 'vue'

import { rupees, sumRupees, today } from '@/api/format'
import type { Batch, Expense, Sale } from '@/api/types'
import { monthsAfter, monthsBetween } from '../../reports/pivot'
import { moneyByBatch, moneyByMonth } from '../money'

use([CanvasRenderer, BarChart, LineChart, GridComponent, TooltipComponent, LegendComponent])

type Option = ComposeOption<
  BarSeriesOption | LineSeriesOption | GridComponentOption | LegendComponentOption | TooltipComponentOption
>

const props = defineProps<{ sales: Sale[]; expenses: Expense[]; batches: Batch[] }>()

const tooltip: TooltipComponentOption = { trigger: 'axis', valueFormatter: (value) => rupees(Number(value)) }
const rounded: [number, number, number, number] = [3, 3, 0, 0]

/** An amount on an axis, short: '₹400', '-₹200k' */
function axisRupees(value: number): string {
  const size = Math.abs(value)
  return `${value < 0 ? '-' : ''}₹${size >= 1000 ? `${Number((size / 1000).toFixed(2))}k` : size}`
}

// --- By month ---

const count = ref(12)

const rows = computed(() => {
  const thisMonth = today().slice(0, 7)
  const months = monthsBetween(monthsAfter(thisMonth, 1 - count.value), thisMonth)
  return moneyByMonth(props.sales, props.expenses, months)
})

const totals = computed(() => {
  const sold = sumRupees(...rows.value.map((row) => row.sold))
  const spent = sumRupees(...rows.value.map((row) => row.spent))
  return { sold, spent, net: sumRupees(sold, -spent) }
})

function monthLabel(month: string): string {
  const [year, number] = month.split('-').map(Number) as [number, number]
  return new Date(year, number - 1).toLocaleDateString('en-US', { month: 'short', year: '2-digit' })
}

const monthlyOption = computed<Option>(() => ({
  tooltip,
  legend: { top: 0 },
  grid: { left: 60, right: 20, top: 36, bottom: 40 },
  xAxis: { type: 'category', data: rows.value.map((row) => monthLabel(row.month)), axisLabel: { fontSize: 11 } },
  yAxis: { type: 'value', axisLabel: { formatter: axisRupees } },
  series: [
    {
      name: 'Sold',
      type: 'bar',
      data: rows.value.map((row) => row.sold),
      itemStyle: { color: '#22c55e', borderRadius: rounded },
    },
    {
      name: 'Spent',
      type: 'bar',
      data: rows.value.map((row) => row.spent),
      itemStyle: { color: '#ef4444', borderRadius: rounded },
    },
    {
      name: 'Net',
      type: 'line',
      data: rows.value.map((row) => row.net),
      smooth: true,
      symbol: 'circle',
      symbolSize: 5,
      lineStyle: { width: 2, color: '#6366f1' },
      itemStyle: { color: '#6366f1' },
    },
  ],
}))

// --- By finished batch ---

const finished = computed(() => {
  const completed = new Set(props.batches.filter((batch) => batch.status === 'Completed').map((batch) => batch.id))
  return moneyByBatch(props.sales, props.expenses, props.batches)
    .filter((row) => row.batchId !== null && completed.has(row.batchId))
    .sort((a, b) => b.net - a.net)
})

const batchOption = computed<Option>(() => ({
  tooltip,
  legend: { top: 0 },
  grid: { left: 60, right: 20, top: 36, bottom: 50 },
  xAxis: {
    type: 'category',
    data: finished.value.map((row) => row.name),
    axisLabel: { rotate: 20, fontSize: 11 },
  },
  yAxis: { type: 'value', axisLabel: { formatter: axisRupees } },
  series: [
    { name: 'Sold', type: 'bar', data: finished.value.map((row) => row.sold), itemStyle: { color: '#22c55e' } },
    { name: 'Spent', type: 'bar', data: finished.value.map((row) => row.spent), itemStyle: { color: '#ef4444' } },
    {
      name: 'Profit',
      type: 'bar',
      data: finished.value.map((row) => row.net),
      itemStyle: { color: ({ value }) => (Number(value) >= 0 ? '#3b82f6' : '#f97316') },
    },
  ],
}))
</script>
