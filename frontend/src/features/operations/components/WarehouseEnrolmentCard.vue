<template>
  <v-card v-if="visible" class="rounded-lg mb-4" elevation="2">
    <v-card-title class="px-6 py-4 bg-slate-50 border-b">Feed warehouse</v-card-title>
    <v-card-text>
      <p v-if="!reachable">The feed warehouse cannot be reached.</p>
      <div v-else-if="canAsk">
        <p class="mb-4">
          {{ companyStatus === 'REJECTED'
            ? 'The warehouse turned down your request. You can ask again.'
            : 'Ask to have your feed supplied by the warehouse.' }}
        </p>
        <v-form @submit.prevent="submit">
          <v-text-field v-model="name" label="Company name" variant="outlined" density="compact" />
          <v-btn type="submit" color="primary" :loading="isLoading" :disabled="isLoading || !name.trim()">
            Request enrollment
          </v-btn>
        </v-form>
      </div>
      <p v-else>{{ standing }}</p>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useApiAction } from '@/composables/useApiAction'
import { useAquaStore } from '@/stores/useAquaStore'
import { useFeedAccess, useRequestEnrolment } from '@/features/batches/api/feedAccess'

const STANDING: Record<string, string> = {
  REQUESTED: 'Waiting for the warehouse to approve your request.',
  ENROLLED: 'Enrolled. Request feed access from a batch; you still feed from your own stock until switched on.',
  ACTIVE: 'Switched on: your feed comes from the warehouse.',
  SUSPENDED: 'Suspended: you are feeding from your own stock.',
}

const store = useAquaStore()
const { configured, reachable, companyStatus, companyName } = useFeedAccess()
const enrolment = useRequestEnrolment()

const canAsk = computed(() => companyStatus.value === 'NOT_ENROLLED' || companyStatus.value === 'REJECTED')
const standing = computed(() => STANDING[companyStatus.value ?? ''] ?? '')
// A status the warehouse has never given leaves nothing to say, unless it cannot be reached
const visible = computed(() =>
  configured.value && store.isManager && (!reachable.value || canAsk.value || standing.value !== ''))

const name = ref('')
watch(companyName, value => {
  if (value && !name.value) name.value = value
}, { immediate: true })

const { execute, isLoading } = useApiAction((value: string) => enrolment.mutateAsync(value), {
  successMessage: 'Enrollment requested',
})

async function submit() {
  if (isLoading.value || !name.value.trim()) return
  await execute(name.value.trim())
}
</script>
