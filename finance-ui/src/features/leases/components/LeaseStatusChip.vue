<template>
  <v-chip :color="COLORS[lease.status]" size="small" label>
    {{ lease.status === 'UPCOMING' ? `Starts ${formatDay(lease.start)}` : LEASE_STATUSES[lease.status] }}
  </v-chip>
</template>

<script setup lang="ts">
import { formatDay } from '@/api/format'
import { type Lease, LEASE_STATUSES, type LeaseStatus } from '@/api/types'

defineProps<{ lease: Lease }>()

const COLORS: Record<LeaseStatus, string> = { UPCOMING: 'info', RUNNING: 'success', ENDED: 'grey' }
</script>
