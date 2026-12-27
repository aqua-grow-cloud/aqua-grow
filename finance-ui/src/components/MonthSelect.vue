<template>
  <v-select v-model="month" :items="options" :label="label" variant="outlined" density="compact" />
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { formatMonth, today } from '@/api/format'

const props = withDefaults(defineProps<{
  label?: string
  /** How many months after this one can be chosen */
  ahead?: number
}>(), { label: 'Month', ahead: 0 })

/** 'YYYY-MM' */
const month = defineModel<string>({ required: true })

const MONTHS_BACK = 24

const options = computed(() => {
  const [year, number] = today().split('-').map(Number) as [number, number]
  const months = Array.from({ length: props.ahead + MONTHS_BACK + 1 }, (_, index) =>
    today(new Date(year, number - 1 + props.ahead - index, 1)).slice(0, 7))
  // An older one, such as from a link, stays available
  if (!months.includes(month.value)) {
    months.push(month.value)
  }
  return months.map((value) => ({ value, title: formatMonth(value) }))
})
</script>
