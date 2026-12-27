<template>
  <v-dialog :model-value="true" max-width="520" @update:model-value="emit('close')">
    <v-card>
      <v-card-title>Change feed for {{ change.batchName }}</v-card-title>
      <v-card-subtitle>{{ change.companyName || change.companyId }}</v-card-subtitle>
      <v-card-text>
        <p class="text-body-2 mb-4">
          Now {{ formatKg(change.currentMaxKgPerDay) }} kg/day until {{ formatDay(change.currentValidTo) }}. Asked for
          {{ formatKg(change.askedMaxKgPerDay) }} kg/day until {{ formatDay(change.askedValidTo) }}. You may grant less
          than asked, but not less than now.
        </p>
        <v-alert v-if="problem" type="error" variant="tonal" density="compact" class="mb-4">{{ problem }}</v-alert>
        <v-select
          v-model="form.feedTypes"
          :items="change.askedFeedTypes"
          label="Feed types"
          multiple
          chips
          variant="outlined"
          density="compact"
        />
        <v-text-field
          v-model="form.maxKgPerDay"
          label="Maximum kg per feeding date"
          type="number"
          :min="change.currentMaxKgPerDay"
          :max="change.askedMaxKgPerDay"
          variant="outlined"
          density="compact"
        />
        <v-text-field
          v-model="form.validTo"
          label="Valid to"
          type="date"
          :min="change.currentValidTo"
          :max="change.askedValidTo"
          variant="outlined"
          density="compact"
        />
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn variant="text" :disabled="busy" @click="emit('close')">Cancel</v-btn>
        <v-btn
          data-test="confirm-approve-change"
          color="success"
          variant="flat"
          :loading="busy"
          :disabled="busy"
          @click="approve"
        >
          Approve
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import { formatDay, formatKg, parseNumber } from '@/api/format'
import type { AccessChange, AccessChangeApproval } from '@/api/types'

/** Mounted anew for each change, filled in with what the farm asked for. */
const props = defineProps<{ change: AccessChange; busy: boolean }>()
const emit = defineEmits<{ close: []; approve: [approval: AccessChangeApproval] }>()

const form = ref({
  feedTypes: [...props.change.askedFeedTypes],
  maxKgPerDay: props.change.askedMaxKgPerDay as string | number,
  validTo: props.change.askedValidTo,
})
const problem = ref<string | null>(null)

function problemWith(maxKgPerDay: number | null): string | null {
  const { currentFeedTypes, currentMaxKgPerDay, askedMaxKgPerDay, currentValidTo, askedValidTo } = props.change
  const { feedTypes, validTo } = form.value
  const removed = currentFeedTypes.filter((type) => !feedTypes.includes(type))
  if (removed.length) {
    return `${removed.join(', ')} cannot be removed`
  }
  if (maxKgPerDay === null || maxKgPerDay < currentMaxKgPerDay || maxKgPerDay > askedMaxKgPerDay) {
    return `The maximum must be between ${formatKg(currentMaxKgPerDay)} and ${formatKg(askedMaxKgPerDay)} kg`
  }
  if (!validTo || validTo < currentValidTo || validTo > askedValidTo) {
    return `The end must be between ${formatDay(currentValidTo)} and ${formatDay(askedValidTo)}`
  }
  if (feedTypes.length === currentFeedTypes.length && maxKgPerDay === currentMaxKgPerDay
    && validTo === currentValidTo) {
    return 'Grant at least one change, or decline it'
  }
  return null
}

function approve() {
  const maxKgPerDay = parseNumber(form.value.maxKgPerDay)
  problem.value = problemWith(maxKgPerDay)
  if (problem.value === null && maxKgPerDay !== null) {
    emit('approve', { feedTypes: form.value.feedTypes, maxKgPerDay, validTo: form.value.validTo })
  }
}
</script>
