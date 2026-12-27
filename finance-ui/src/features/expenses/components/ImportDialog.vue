<template>
  <v-dialog :model-value="true" max-width="560" :persistent="pending" @update:model-value="close">
    <v-card>
      <v-card-title>Import expenses</v-card-title>
      <v-card-text>
        <p class="mb-2">Use a CSV file with the same columns as an export. Every row is recorded, or none.</p>
        <ul class="text-body-2 text-grey-darken-1 mb-4 pl-5">
          <li>Write dates as yyyy-mm-dd, such as 2026-12-31. Excel often changes them when it saves the file.</li>
          <li>Do not import an export into the same farm: its expenses would count twice.</li>
        </ul>
        <v-file-input
          :model-value="file"
          label="CSV file"
          accept=".csv,text/csv"
          :disabled="pending"
          :error-messages="tooLarge ? 'The file is larger than 1 MB. Split it into smaller files.' : []"
          variant="outlined"
          density="compact"
          @update:model-value="pick"
        />
        <v-alert v-if="error" type="error" variant="tonal" density="compact">{{ error }}</v-alert>
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn data-test="dismiss" variant="text" :disabled="pending" @click="close">Close</v-btn>
        <v-btn
          data-test="save"
          color="primary"
          variant="flat"
          :loading="pending"
          :disabled="pending || !file || tooLarge"
          @click="submit"
        >
          Import
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'

import { errorMessage, isUnknownOutcome } from '@/api/client'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { importExpenses } from '../api/expensesApi'

/** The largest upload the service accepts. */
const MAX_BYTES = 1024 * 1024

const emit = defineEmits<{ close: []; saved: [] }>()

const notifyStore = useNotifyStore()
const file = shallowRef<File | null>(null)
const pending = ref(false)
const error = ref<string | null>(null)
const tooLarge = computed(() => (file.value?.size ?? 0) > MAX_BYTES)

/** Made for each chosen file, so sending it again after a lost answer cannot import it twice. */
let key = ''

function pick(chosen: File | File[] | null | undefined) {
  file.value = (Array.isArray(chosen) ? chosen[0] : chosen) ?? null
  key = crypto.randomUUID()
  error.value = null
}

function close() {
  if (!pending.value) {
    emit('close')
  }
}

async function submit() {
  if (pending.value || !file.value || tooLarge.value) {
    return
  }
  pending.value = true
  error.value = null
  try {
    const { imported } = await importExpenses(key, file.value)
    notifyStore.notify(`${imported} ${imported === 1 ? 'expense' : 'expenses'} imported`)
    emit('saved')
  } catch (failure) {
    // A changed file would go in as a new one, on top of this one
    error.value = isUnknownOutcome(failure)
      ? 'Finance did not answer, so the file may have been imported. Import again sends the same file and cannot '
        + 'record it twice. Do not change the file before you have looked for its expenses in the list.'
      : errorMessage(failure)
  } finally {
    pending.value = false
  }
}
</script>
