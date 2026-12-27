<template>
  <v-container fluid>
    <PageHeader :title="title" />
    <v-card variant="outlined" class="rounded-lg pa-6" max-width="560">
      <p class="mb-4">{{ title }} cannot be managed here yet. Until then, record what you spend under Expenses.</p>
      <v-btn color="primary" variant="flat" to="/expenses">Go to expenses</v-btn>
    </v-card>
  </v-container>
</template>

<script setup lang="ts">
import PageHeader from './PageHeader.vue'

defineProps<{ title: string }>()
</script>
