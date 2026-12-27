<template>
  <WriteDialog
    title="End lease early"
    action="End lease"
    done="Lease ended"
    :write="write"
    :valid="mayEnd && reason.trim() !== ''"
    :body="() => ({ end, reason: reason.trim() })"
    :request="endLease(lease.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      Unpaid instalments due after the last day are cancelled, which cannot be undone. Paid ones, and those already due,
      stay; correct them one by one.
    </p>
    <v-text-field
      v-model="end"
      label="Last day"
      type="date"
      :min="lease.start"
      :max="lease.end"
      :error-messages="end && !mayEnd ? `From ${formatDay(lease.start)} to before ${formatDay(lease.end)}` : []"
      variant="outlined"
      density="compact"
    />
    <v-text-field v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { formatDay } from '@/api/format'
import type { EndLeaseRequest, Lease } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { endLease } from '../api/leasesApi'

const props = defineProps<{ lease: Lease }>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite('leases.end')
write.begin(props.lease.id)
const unanswered = write.frozenRequest() as EndLeaseRequest | null
const end = ref(unanswered?.end ?? '')
const reason = ref(unanswered?.reason ?? '')

const mayEnd = computed(() => end.value >= props.lease.start && end.value < props.lease.end)
</script>
