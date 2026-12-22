<template>
  <!-- A company's feed is the warehouse's -->
  <v-card v-if="switchedOn" variant="outlined" class="rounded-lg h-100">
    <v-card-title class="px-6 py-4 bg-slate-50 border-b">Warehouse Feed</v-card-title>
    <v-card-text v-if="!reachable">The feed warehouse cannot be reached.</v-card-text>
    <v-card-text v-else-if="availability.length === 0">The warehouse has no feed available to you.</v-card-text>
    <v-list v-else density="compact" class="py-0">
      <v-list-item v-for="item in availability" :key="item.feedType" class="border-b">
        <v-list-item-title class="font-weight-medium">{{ item.feedType }}</v-list-item-title>
        <v-list-item-subtitle class="text-caption">Available: <strong>{{ item.availableKg }} kg</strong></v-list-item-subtitle>
      </v-list-item>
    </v-list>
  </v-card>
</template>

<script setup lang="ts">
import {useFeedAccess} from '../../batches/api/feedAccess';

const { switchedOn, reachable, availability } = useFeedAccess();
</script>
