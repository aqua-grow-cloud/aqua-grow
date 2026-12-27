<template>
  <v-text-field
    v-model="amount"
    :label="label"
    prefix="₹"
    inputmode="decimal"
    :error-messages="error ?? []"
    variant="outlined"
    density="compact"
  />
</template>

<script setup lang="ts">
withDefaults(defineProps<{ error: string | null; label?: string }>(), { label: 'Amount' })
const amount = defineModel<string>({ required: true })
</script>
