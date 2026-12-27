<template>
  <WriteDialog
    :title="title"
    :action="action"
    :done="done"
    :write="write"
    :valid="reason.trim() !== ''"
    :body="() => ({ reason: reason.trim() })"
    :request="request"
    @close="$emit('close')"
    @saved="$emit('saved', $event)"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">{{ text }}</p>
    <v-text-field v-model="reason" label="Reason" :maxlength="500" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import type { ExpenseDetail, ReasonRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'

const props = defineProps<{
  /** Tells this write apart from others: what is done, and to which record */
  name: string
  id: string
  title: string
  text: string
  action: string
  done: string
  request: (key: string, body: string) => Promise<ExpenseDetail>
}>()
defineEmits<{ close: []; saved: [detail: ExpenseDetail] }>()

const write = useIdempotentWrite(props.name)
write.begin(props.id)
const reason = ref((write.frozenRequest() as ReasonRequest | null)?.reason ?? '')
</script>
