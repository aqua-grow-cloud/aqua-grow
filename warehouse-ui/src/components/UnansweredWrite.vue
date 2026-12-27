<template>
  <v-alert type="warning" variant="tonal" class="mb-4">
    The warehouse did not answer when you <slot />. It may have been recorded. Finish it here rather than entering it
    again.
    <template #append>
      <v-btn size="small" variant="outlined" :disabled="disabled" @click="emit('finish')">Finish</v-btn>
    </template>
  </v-alert>
</template>

<script setup lang="ts">
/** A write that was sent and may or may not have been carried out. The slot says what was done: "ordered feed". */
defineProps<{ disabled?: boolean }>()
const emit = defineEmits<{ finish: [] }>()
</script>
