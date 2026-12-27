<template>
  <div class="d-flex align-center flex-wrap mb-2">
    <h1 class="text-h5 font-weight-bold text-grey-darken-3 mr-4">{{ title }}</h1>
    <v-spacer />
    <slot name="actions" />
    <v-btn
      v-if="!$slots.actions && actionLabel"
      color="primary"
      variant="flat"
      prepend-icon="mdi-plus"
      class="text-capitalize font-weight-bold"
      size="small"
      @click="$emit('action')"
    >
      {{ actionLabel }}
    </v-btn>
  </div>
  <v-divider class="mb-3 border-opacity-25" />
</template>

<script setup lang="ts">
defineProps<{
  title: string
  actionLabel?: string
}>()

defineEmits<{
  (e: 'action'): void
}>()
</script>
