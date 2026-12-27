<template>
  <v-alert type="warning" variant="tonal" class="ma-4">
    Expenses are unavailable.
    <v-btn variant="text" size="small" @click="emit('retry')">Try again.</v-btn>
  </v-alert>
</template>

<script setup lang="ts">
const emit = defineEmits<{ retry: [] }>();
</script>
