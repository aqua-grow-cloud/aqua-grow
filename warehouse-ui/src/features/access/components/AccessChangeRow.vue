<template>
  <tr :data-test="`change-${change.id}`">
    <td>
      <div class="font-weight-medium">{{ change.companyName || change.companyId }}, {{ change.batchName }}</div>
      <div class="text-caption text-grey">{{ change.pondNames.join(', ') }}</div>
    </td>
    <td>
      {{ change.currentFeedTypes.join(', ') }}
      <strong v-if="added.length">+ {{ added.join(', ') }}</strong>
    </td>
    <td class="text-right text-no-wrap">
      {{ beforeAfter(formatKg(change.currentMaxKgPerDay), formatKg(change.askedMaxKgPerDay)) }} kg
    </td>
    <td class="text-right text-no-wrap">
      {{ beforeAfter(formatDay(change.currentValidTo), formatDay(change.askedValidTo)) }}
    </td>
    <td><v-chip data-test="status" color="info" size="small" label>Change</v-chip></td>
    <td class="text-no-wrap">
      <v-btn
        :data-test="`approve-change-${change.id}`"
        size="small"
        color="success"
        variant="flat"
        class="mr-2"
        :disabled="busy"
        @click="emit('approve')"
      >
        Approve
      </v-btn>
      <v-btn
        :data-test="`decline-change-${change.id}`"
        icon="mdi-close"
        aria-label="Decline"
        title="Decline"
        size="small"
        color="error"
        variant="outlined"
        :disabled="busy"
        @click="emit('decline')"
      />
    </td>
  </tr>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { formatDay, formatKg } from '@/api/format'
import type { AccessChange } from '@/api/types'

/** A change a farm asks for, before and after. */
const props = defineProps<{ change: AccessChange; busy: boolean }>()
const emit = defineEmits<{ approve: []; decline: [] }>()

const added = computed(() => props.change.askedFeedTypes
  .filter((type) => !props.change.currentFeedTypes.includes(type)))

function beforeAfter(before: string, after: string): string {
  return before === after ? before : `${before} → ${after}`
}
</script>
