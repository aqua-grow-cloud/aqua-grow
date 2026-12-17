<template>
  <div data-testid="comparison">
    <v-row dense>
      <v-col v-for="side in sides" :key="side.key" cols="12">
        <v-card variant="outlined" class="pa-3">
          <div class="text-overline mb-2">{{ side.label }}</div>
          <v-row dense>
            <v-col cols="12" sm="6">
              <v-select
                v-model="side.selection.batchId"
                :items="batchOptions"
                item-title="name"
                item-value="id"
                label="Batch"
                variant="outlined"
                density="compact"
                hide-details
                :data-testid="`batch-${side.key}`"
                @update:model-value="side.selection.fishTypeId = undefined; side.selection.fromDate = undefined; side.selection.toDate = undefined"
              ></v-select>
            </v-col>
            <v-col cols="12" sm="6">
              <v-select
                v-model="side.selection.fishTypeId"
                :items="side.fishTypes"
                item-title="name"
                item-value="id"
                label="Fish type"
                variant="outlined"
                density="compact"
                hide-details
                :disabled="!side.selection.batchId"
                :data-testid="`fish-type-${side.key}`"
                @update:model-value="side.selection.fromDate = undefined; side.selection.toDate = undefined"
              ></v-select>
            </v-col>
          </v-row>
          <div v-if="!side.growth" class="text-grey mt-3" :data-testid="`pending-${side.key}`">
            Select a batch and fish type.
          </div>
          <div v-else-if="side.growth.entryCount === 0" class="text-grey mt-3" :data-testid="`empty-${side.key}`">
            No samples for this fish type in this batch.
          </div>
          <div v-else class="d-flex flex-wrap ga-6 mt-3" :data-testid="`summary-${side.key}`">
            <div>
              <div class="text-caption text-grey">Latest average weight</div>
              <div class="text-h6">{{ fmt(side.growth.latestAverageWeight) }} g</div>
            </div>
            <div>
              <div class="text-caption text-grey">Growth</div>
              <div class="text-h6">
                {{ side.growth.overallGrowthGramsPerDay == null ? '-' : fmt(side.growth.overallGrowthGramsPerDay) + ' g/day' }}
              </div>
            </div>
            <div>
              <div class="text-caption text-grey">Samples</div>
              <div class="text-h6">{{ side.growth.entryCount }} <span class="text-caption">in {{ side.growth.weighingCount }} weighings</span></div>
            </div>
          </div>
          <div v-if="side.growth && side.growth.entryCount > 0" class="d-flex flex-wrap align-center ga-3 mt-3">
            <v-select
              :model-value="side.from"
              :items="side.dates"
              label="From sampling"
              variant="outlined"
              density="compact"
              hide-details
              style="max-width: 170px"
              :data-testid="`from-${side.key}`"
              @update:model-value="side.selection.fromDate = $event"
            ></v-select>
            <v-select
              :model-value="side.to"
              :items="side.dates"
              label="To sampling"
              variant="outlined"
              density="compact"
              hide-details
              style="max-width: 170px"
              :data-testid="`to-${side.key}`"
              @update:model-value="side.selection.toDate = $event"
            ></v-select>
            <v-chip v-if="side.medal" :color="side.medal.grams >= 0 ? 'success' : 'error'" variant="flat" size="large"
                    prepend-icon="mdi-medal" :data-testid="`medal-${side.key}`">
              {{ signed(side.medal.grams) }} g
              <span v-if="side.medal.percent != null" class="ml-1">({{ signed(side.medal.percent) }}%)</span>
              <span class="ml-2 text-caption">
                {{ side.medal.days }} days<template v-if="side.medal.gramsPerDay != null"> · {{ signed(side.medal.gramsPerDay) }} g/day</template>
              </span>
            </v-chip>
            <span v-else class="text-caption text-grey" :data-testid="`medal-hint-${side.key}`">
              Pick two samplings to see growth between them.
            </span>
          </div>
        </v-card>
      </v-col>
    </v-row>

    <div class="d-flex align-center flex-wrap ga-3 mt-4">
      <v-btn-toggle v-model="xMode" mandatory density="compact" variant="outlined" divided data-testid="x-mode">
        <v-btn v-if="progressAvailable" value="progress" data-testid="mode-progress">% of batch cycle</v-btn>
        <v-btn value="batchDays">Days since batch start</v-btn>
        <v-btn value="days">Days since first weighing</v-btn>
      </v-btn-toggle>
      <span class="text-caption text-grey">
        {{ modeHint }}
      </span>
    </div>
    <v-alert v-if="missingCycle.length" type="warning" variant="tonal" density="compact" class="mt-3"
             data-testid="missing-cycle">
      {{ missingCycle.join(' and ') }}: {{ missingHint }}
    </v-alert>

    <v-chart v-if="hasCurves" :option="chartOption" autoresize style="height: 320px" class="mt-4"></v-chart>
  </div>
</template>

<script setup lang="ts">
import {computed, reactive, ref, watch} from 'vue';
import {use} from 'echarts/core';
import {CanvasRenderer} from 'echarts/renderers';
import {LineChart} from 'echarts/charts';
import {GridComponent, LegendComponent, TooltipComponent} from 'echarts/components';
import VChart from 'vue-echarts';
import {useBatches} from '../../batches/composables/useBatches';
import {fishTypeService} from '../../settings/api/fishTypeService';
import {sampleLogService} from '../api/sampleLogService';
import {
  type ComparisonSelection, batchDaysCurve, cycleDays, cycleProgressCurve, fishTypeOptionsForBatch, growthBetween,
  growthCurve, weighingDates,
} from './growthComparison';

use([CanvasRenderer, LineChart, GridComponent, TooltipComponent, LegendComponent]);

const { batches } = useBatches();
const { data: fishTypes } = fishTypeService.useGetAll();

const a = reactive<ComparisonSelection>({});
const b = reactive<ComparisonSelection>({});

const batchOptions = computed(() => (batches.value || []).map(x => ({ id: x.id as string, name: x.name || x.id || '' })));
const typeNames = computed(() =>
  Object.fromEntries((fishTypes.value || []).map(t => [t.id as string, t.name || (t.id as string)])));

// One query per side, keyed by its own batch and fish type: the two sides never share samples
const growthA = sampleLogService.useGetGrowthByBatchFishType(computed(() => a.batchId ?? ''), computed(() => a.fishTypeId));
const growthB = sampleLogService.useGetGrowthByBatchFishType(computed(() => b.batchId ?? ''), computed(() => b.fishTypeId));

function sideFor(key: 'a' | 'b', label: string, selection: ComparisonSelection, growth: typeof growthA.data) {
  return {
    key, label, selection,
    get fishTypes() {
      return fishTypeOptionsForBatch(batches.value?.find(x => x.id === selection.batchId), typeNames.value);
    },
    get growth() {
      return selection.batchId && selection.fishTypeId ? growth.value : undefined;
    },
    get dates() {
      return weighingDates(this.growth);
    },
    // Defaults to the whole span: first to latest weighing
    get from() {
      return selection.fromDate && this.dates.includes(selection.fromDate) ? selection.fromDate : this.dates[0];
    },
    get to() {
      return selection.toDate && this.dates.includes(selection.toDate) ? selection.toDate : this.dates[this.dates.length - 1];
    },
    get medal() {
      return this.from !== this.to ? growthBetween(this.growth, this.from, this.to) : null;
    },
  };
}
const sides = computed(() => [
  sideFor('a', 'Compare', a, growthA.data),
  sideFor('b', 'Against', b, growthB.data),
]);

function seriesName(side: 'A' | 'B', selection: ComparisonSelection): string {
  const batch = batchOptions.value.find(x => x.id === selection.batchId)?.name ?? '';
  return `${side}: ${batch} · ${typeNames.value[selection.fishTypeId ?? ''] ?? ''}`;
}

// Batches are open ended: the cycle-progress axis needs an estimated harvest date, so it is only
// offered when every chosen batch has one. Days since batch start is the default.
const xMode = ref<'progress' | 'batchDays' | 'days'>('batchDays');

const progressAvailable = computed(() => [a, b].every(sel =>
  !sel.batchId || cycleDays(batches.value?.find(x => x.id === sel.batchId)) !== null));
watch(progressAvailable, ok => {
  if (!ok && xMode.value === 'progress') xMode.value = 'batchDays';
}, { flush: 'sync' });

const modeHint = computed(() => ({
  progress: 'Progress = days since stocking / planned cycle days (stocking to estimated harvest) x 100.',
  batchDays: 'Days since each batch\'s stocking date; ignores how long each cycle is.',
  days: 'Days from each side\'s first weighing, whatever the stocking date.',
})[xMode.value]);
const missingHint = 'set the batch\'s stocking date to place it on this axis.';

function curveFor(selection: ComparisonSelection, growth: typeof growthA.data): [number, number][] {
  if (!selection.batchId || !selection.fishTypeId) return [];
  if (xMode.value === 'days') return growthCurve(growth.value);
  const batch = batches.value?.find(x => x.id === selection.batchId);
  return xMode.value === 'batchDays' ? batchDaysCurve(growth.value, batch) : cycleProgressCurve(growth.value, batch);
}

const curves = computed(() => [
  { name: seriesName('A', a), data: curveFor(a, growthA.data) },
  { name: seriesName('B', b), data: curveFor(b, growthB.data) },
].filter(c => c.data.length > 0));

// Sides that are chosen but have no usable cycle length, so they cannot be placed on the progress axis
const missingCycle = computed(() => (['A', 'B'] as const)
  .filter(side => {
    const sel = side === 'A' ? a : b;
    if (xMode.value !== 'batchDays' || !sel.batchId || !sel.fishTypeId) return false;
    return !batches.value?.find(x => x.id === sel.batchId)?.stockingDate;
  })
  .map(side => `Side ${side}`));

const hasCurves = computed(() => curves.value.length > 0);

const xAxisName = computed(() => ({
  progress: 'Batch cycle progress (%)',
  batchDays: 'Days since batch start',
  days: 'Days since first weighing',
})[xMode.value]);

const chartOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  legend: { top: 0, type: 'scroll' },
  grid: { left: 55, right: 20, top: 40, bottom: 40 },
  xAxis: { type: 'value', name: xAxisName.value, min: 0 },
  yAxis: { type: 'value', name: 'Average weight (g)' },
  series: curves.value.map(c => ({ name: c.name, type: 'line', data: c.data, symbol: 'circle', symbolSize: 5 })),
}));

function signed(value: number): string {
  return (value > 0 ? '+' : '') + value.toFixed(1);
}

function fmt(value: number | null | undefined): string {
  return value == null ? '-' : value.toFixed(1);
}
</script>
