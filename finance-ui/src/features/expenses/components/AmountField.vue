<template>
  <v-text-field
    v-model="amount"
    label="Amount"
    prefix="₹"
    inputmode="decimal"
    :error-messages="error ?? []"
    variant="outlined"
    density="compact"
  />
</template>

<script setup lang="ts">
defineProps<{ error: string | null }>()
const amount = defineModel<string>({ required: true })
</script>
