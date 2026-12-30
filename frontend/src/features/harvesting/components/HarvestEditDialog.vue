<template>
  <v-dialog v-model="open" max-width="560" persistent>
    <v-card>
      <v-card-title class="d-flex align-center">
        Edit Harvest Log
        <v-spacer />
        <v-btn icon="mdi-close" variant="text" density="compact" @click="open = false" />
      </v-card-title>
      <v-divider />

      <v-card-text>
        <v-alert type="info" variant="tonal" density="compact" class="mb-4">
          Pond and fish type cannot be changed once a harvest log exists.
        </v-alert>

        <v-row dense>
          <v-col cols="6">
            <v-text-field :model-value="pondName" label="Pond" variant="outlined" density="compact" readonly data-testid="pond-readonly" />
          </v-col>
          <v-col cols="6">
            <v-text-field :model-value="fishTypeName" label="Fish type" variant="outlined" density="compact" readonly data-testid="fishtype-readonly" />
          </v-col>
          <v-col cols="6">
            <v-text-field v-model="date" type="date" label="Date" variant="outlined" density="compact" required data-testid="date" />
          </v-col>
          <v-col cols="6">
            <v-select
              v-model="batchId"
              :items="batchItems"
              item-title="label"
              item-value="id"
              label="Batch"
              clearable
              variant="outlined"
              density="compact"
              :disabled="isBatchFixed"
              :hint="isBatchFixed ? 'A final harvest keeps its batch' : ''"
              persistent-hint
              data-testid="batch"
            />
          </v-col>
          <v-col cols="6">
            <v-text-field v-model.number="count" type="number" label="Count" variant="outlined" density="compact" />
          </v-col>
          <v-col cols="6">
            <v-text-field v-model.number="biomassWeight" type="number" label="Total weight (kg)" variant="outlined" density="compact" />
          </v-col>
          <v-col cols="6">
            <v-text-field v-model.number="basicRate" type="number" label="Rate (₹/kg)" variant="outlined" density="compact" />
          </v-col>
          <v-col cols="6" v-if="!isShrimp">
            <v-text-field data-testid="commission-rate" v-model.number="commissionRate" type="number" label="Commission (%)" variant="outlined" density="compact" />
          </v-col>
          <v-col cols="12">
            <v-text-field v-model="buyer" label="Buyer" variant="outlined" density="compact" />
          </v-col>
        </v-row>

        <v-checkbox v-model="isFinal" label="Final harvest for this batch" density="compact" hide-details />

        <v-alert v-if="isUnfinalizing" type="warning" variant="tonal" density="compact" class="my-2">
          Un-finalizing re-opens the batch if the pond hasn't since been reassigned — otherwise this save will be
          rejected by the server, and nothing will change.
        </v-alert>
        <v-checkbox
          v-if="isUnfinalizing"
          v-model="confirmUnfinalize"
          label="I understand this re-opens the batch"
          density="compact"
          hide-details
          data-testid="confirm-unfinalize-checkbox"
        />

        <v-btn
          color="primary"
          class="mt-4"
          block
          :loading="isUpdating"
          :disabled="!canSave"
          data-testid="save-harvest-edit"
          @click="onSave"
        >
          Save Changes
        </v-btn>
      </v-card-text>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import type { HarvestLog } from '../api/harvestLogService';
import { useHarvestLogs } from '../composables/useHarvestLogs';
import { fishTypeService } from '../../settings/api/fishTypeService';
import { useBatches } from '../../batches/composables/useBatches';

const props = defineProps<{
  log: HarvestLog;
  pondName: string;
  fishTypeName: string;
}>();

const open = defineModel<boolean>('open', { default: false });

const { updateHarvestLog, isUpdating } = useHarvestLogs();

const date = ref('');
const batchId = ref<string | undefined>();
// Every batch, completed ones too, so that the harvest's own is always named
const { batches } = useBatches();
const batchItems = computed(() =>
  batches.value?.map((b) => ({ id: b.id, label: b.name || b.stockingDate })) ?? []);
const count = ref(0);
const biomassWeight = ref(0);
const basicRate = ref(0);
const commissionRate = ref(0);
const { data: fishTypes } = fishTypeService.useGetAll();
// Shrimp carries no commission
const isShrimp = computed(() =>
  fishTypes.value?.find((ft) => ft.id === props.log.fishTypeId)?.cultivationType === 'SHRIMP');
const buyer = ref('');
const isFinal = ref(false);
const confirmUnfinalize = ref(false);
const originallyFinal = ref(false);

function resetFromLog(log: HarvestLog) {
  date.value = log.date ?? '';
  batchId.value = log.batchId;
  count.value = log.count ?? 0;
  biomassWeight.value = log.biomassWeight ?? 0;
  basicRate.value = log.basicRate ?? 0;
  commissionRate.value = log.commissionRate ?? 0;
  buyer.value = log.buyer ?? '';
  isFinal.value = !!log.isFinal;
  originallyFinal.value = !!log.isFinal;
  confirmUnfinalize.value = false;
}

watch(() => props.log, (log) => { if (log) resetFromLog(log); }, { immediate: true });
watch(open, (isOpen) => { if (isOpen) resetFromLog(props.log); });

// Un-finalizing (true -> false) is the only transition that risks a
// server-side block (FRS-010) — requires the same explicit, separate
// confirmation the checkout wizard uses for the forward direction (FRS-006).
const isUnfinalizing = computed(() => originallyFinal.value && !isFinal.value);

// Also while un-finalizing: the farm re-opens whichever batch it is sent
const isBatchFixed = computed(() => originallyFinal.value || isFinal.value);

const canSave = computed(() => date.value !== '' && (!isUnfinalizing.value || confirmUnfinalize.value));

async function onSave() {
  if (!props.log.id) return;
  await updateHarvestLog(props.log.id, {
    pondId: props.log.pondId,
    fishTypeId: props.log.fishTypeId,
    // An emptied field gives null
    batchId: batchId.value ?? undefined,
    count: count.value,
    biomassWeight: biomassWeight.value,
    basicRate: basicRate.value,
    commissionRate: isShrimp.value ? 0 : commissionRate.value,
    buyer: buyer.value,
    date: date.value,
    isFinal: isFinal.value,
  });
  open.value = false;
}
</script>
