<template>
  <v-alert v-if="write.frozen.value" type="warning" variant="tonal" density="compact" class="mb-4">
    Finance did not answer, so this may have been recorded. Retry sends the same request and cannot record it twice.
  </v-alert>
</template>

<script setup lang="ts">
import type { useIdempotentWrite } from '@/composables/useIdempotentWrite'

defineProps<{ write: ReturnType<typeof useIdempotentWrite> }>()
</script>
