<template>
  <!-- Mounted when it is needed, so each opening starts afresh -->
  <v-dialog :model-value="true" max-width="560" scrollable :persistent="write.pending.value" @update:model-value="close">
    <v-card>
      <v-card-title>{{ title }}</v-card-title>
      <v-card-text>
        <v-alert v-if="write.frozen.value" type="warning" variant="tonal" density="compact" class="mb-4">
          Finance did not answer, so this may have been recorded. Retry sends the same request and cannot record it twice.
        </v-alert>
        <v-form :disabled="write.frozen.value || write.pending.value" @submit.prevent="submit">
          <slot />
        </v-form>
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn data-test="dismiss" variant="text" :disabled="write.pending.value" @click="close">Close</v-btn>
        <v-btn
          data-test="save"
          color="primary"
          variant="flat"
          :loading="write.pending.value"
          :disabled="write.pending.value || (!write.frozen.value && !valid)"
          @click="submit"
        >
          {{ write.frozen.value ? 'Retry' : action }}
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts" generic="T">
import { errorMessage } from '@/api/client'
import type { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { useNotifyStore } from '@/stores/useNotifyStore'

const props = defineProps<{
  title: string
  /** The words on the button */
  action: string
  /** Shown once it is recorded */
  done: string
  write: ReturnType<typeof useIdempotentWrite>
  valid: boolean
  body: () => unknown
  request: (key: string, body: string) => Promise<T>
}>()

const emit = defineEmits<{
  close: []
  saved: [result: T]
}>()

const notifyStore = useNotifyStore()

function close() {
  if (!props.write.pending.value) {
    emit('close')
  }
}

async function submit() {
  if (!props.valid && !props.write.frozen.value) {
    return
  }
  try {
    const result = await props.write.send(props.body(), props.request)
    if (result !== undefined) {
      notifyStore.notify(props.done)
      emit('saved', result)
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  }
}
</script>
