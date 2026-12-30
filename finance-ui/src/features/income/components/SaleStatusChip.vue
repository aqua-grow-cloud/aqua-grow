<template>
  <v-chip :color="COLORS[sale.status]" size="small" label class="flex-shrink-0">{{ text }}</v-chip>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { rupees } from '@/api/format'
import { type Sale, SALE_STATUSES, type SaleStatus } from '@/api/types'

const props = defineProps<{ sale: Sale }>()

const COLORS: Record<SaleStatus, string> = { UNPAID: 'error', PART_PAID: 'warning', PAID: 'success', OVERPAID: 'info' }

const text = computed(() => (props.sale.status === 'PART_PAID'
  ? `${rupees(props.sale.due)} owed` : SALE_STATUSES[props.sale.status]))
</script>
