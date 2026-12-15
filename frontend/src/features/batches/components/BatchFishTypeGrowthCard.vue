<template>
  <v-card class="rounded-lg" elevation="2" data-testid="growth-card">
    <v-card-title class="py-4 px-6 d-flex align-center flex-wrap ga-2">
      <v-icon color="primary" class="mr-2">mdi-chart-line</v-icon>
      Growth by fish type
      <v-spacer></v-spacer>
      <v-select
        v-model="selectedFishTypeId"
        :items="fishTypes"
        item-title="name"
        item-value="id"
        label="Fish type"
        density="compact"
        variant="outlined"
        hide-details
        style="max-width: 240px"
        data-testid="growth-fish-type"
      ></v-select>
    </v-card-title>
    <v-divider></v-divider>

    <v-card-text v-if="!selectedFishTypeId" class="text-grey">Select a fish type.</v-card-text>
    <v-card-text v-else-if="isLoading" class="text-grey">Loading...</v-card-text>
    <v-card-text v-else-if="!growth || growth.entryCount === 0" class="text-grey" data-testid="growth-empty">
      No samples for this fish type in this batch.
    </v-card-text>
    <template v-else>
      <v-card-text class="d-flex flex-wrap ga-8">
        <div>
          <div class="text-overline">Latest average weight</div>
          <div class="text-h5 font-weight-bold" data-testid="growth-latest">
            {{ fmt(growth.latestAverageWeight) }} g
          </div>
        </div>
        <div>
          <div class="text-overline">Overall growth</div>
          <div class="text-h5 font-weight-bold" data-testid="growth-overall">
            {{ growth.overallGrowthGramsPerDay == null ? '-' : fmt(growth.overallGrowthGramsPerDay) + ' g/day' }}
          </div>
        </div>
        <div>
          <div class="text-overline">Samples</div>
          <div class="text-h5 font-weight-bold" data-testid="growth-samples">
            {{ growth.entryCount }}
            <span class="text-body-2 text-grey">in {{ growth.weighingCount }} weighings</span>
          </div>
        </div>
      </v-card-text>
      <v-table density="compact">
        <thead>
          <tr>
            <th>Date</th>
            <th class="text-end">Entries</th>
            <th class="text-end">Fish</th>
            <th class="text-end">Mean of averages (g)</th>
            <th class="text-end">Weighted average (g)</th>
            <th class="text-end">Growth (g/day)</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="p in growth.points" :key="p.date" data-testid="growth-row">
            <td>{{ p.date }}</td>
            <td class="text-end">{{ p.entryCount }}</td>
            <td class="text-end">{{ p.sampleCount }}</td>
            <td class="text-end">{{ fmt(p.meanOfAverages) }}</td>
            <td class="text-end">{{ fmt(p.weightedAverage) }}</td>
            <td class="text-end">{{ p.growthGramsPerDay == null ? '-' : fmt(p.growthGramsPerDay) }}</td>
          </tr>
        </tbody>
      </v-table>
    </template>
  </v-card>
</template>

<script setup lang="ts">
import {computed, ref, watch} from 'vue';
import {sampleLogService} from '../../operations/api/sampleLogService';

const props = defineProps<{
  batchId: string;
  fishTypes: { id: string; name: string }[];
}>();

const selectedFishTypeId = ref<string | undefined>(props.fishTypes[0]?.id);

// Fish types load after the batch; pick the first once they arrive, and drop a choice that left the list
watch(() => props.fishTypes, (types) => {
  if (!types.some(t => t.id === selectedFishTypeId.value)) {
    selectedFishTypeId.value = types[0]?.id;
  }
});

// Both ids are in the query key, so a different batch or fish type is a different request and cache entry
const { data: growth, isLoading } = sampleLogService.useGetGrowthByBatchFishType(
  computed(() => props.batchId),
  selectedFishTypeId,
);

function fmt(value: number | null | undefined): string {
  return value == null ? '-' : value.toFixed(1);
}
</script>
