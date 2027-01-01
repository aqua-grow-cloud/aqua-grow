<template>
  <v-dialog v-model="open" max-width="640" persistent>
    <v-card>
      <v-card-title class="d-flex align-center">
        Harvest Checkout
        <v-spacer />
        <v-btn icon="mdi-close" variant="text" density="compact" @click="close" />
      </v-card-title>
      <v-divider />

      <v-card-text>
        <!-- Step 1: pond -->
        <div v-if="step === 1">
          <p class="text-subtitle-2 mb-2">Which pond are you harvesting from?</p>
          <v-select
            v-model="pondId"
            :items="pondItems"
            item-title="name"
            item-value="id"
            label="Pond"
            variant="outlined"
            density="compact"
          />
          <v-btn color="primary" block :disabled="!pondId" @click="step = 2">Next</v-btn>
        </div>

        <!-- Step 2: fish type + entry -->
        <div v-else-if="step === 2">
          <p class="text-subtitle-2 mb-2">What are you harvesting?</p>
          <v-alert v-if="!availableStock.length" type="info" variant="tonal" density="compact" class="mb-3">
            No fish stock recorded for this pond yet.
          </v-alert>
          <v-select
            v-model="fishTypeId"
            :items="availableStock"
            item-title="fishTypeName"
            item-value="fishTypeId"
            label="Fish type"
            variant="outlined"
            density="compact"
          >
            <template #item="{ item, props: itemProps }">
              <v-list-item v-bind="itemProps" :subtitle="`${item.raw.availableCount} available`" />
            </template>
          </v-select>

          <v-select
            v-if="fishTypeId && candidateBatches.length > 1"
            v-model="chosenBatchId"
            :items="candidateBatches"
            item-title="label"
            item-value="id"
            label="From which batch?"
            hint="The available count covers all batches in this pond"
            persistent-hint
            variant="outlined"
            density="compact"
            class="mb-3"
            data-testid="batch"
          >
            <template #item="{ item, props: itemProps }">
              <v-list-item v-bind="itemProps" :subtitle="`Stocked ${item.raw.stockingDate}`" />
            </template>
          </v-select>
          <v-alert v-if="batchesError" type="error" variant="tonal" density="compact" class="mb-3">
            The batches could not be loaded. Reload the page and try again.
          </v-alert>

          <v-row dense v-if="fishTypeId">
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
              <v-text-field v-model.number="commissionRate" type="number" label="Commission (%)" variant="outlined" density="compact" />
            </v-col>
            <v-col cols="12">
              <v-text-field v-model="buyer" label="Buyer" variant="outlined" density="compact" />
            </v-col>
          </v-row>

          <v-alert v-if="overStock" type="error" variant="tonal" density="compact" class="mb-2" data-testid="over-stock-alert">
            Requested count ({{ count }}) exceeds available stock ({{ availableCountFor(fishTypeId) }}) for this fish type in this pond.
          </v-alert>

          <v-btn variant="text" @click="step = 1">Back</v-btn>
          <v-btn color="primary" :disabled="!canProceedToPreview" @click="step = 3">Next</v-btn>
        </div>

        <!-- Step 3: preview + finalize confirmation -->
        <div v-else-if="step === 3">
          <p class="text-subtitle-2 mb-2">Review before submitting</p>
          <div class="bg-grey-lighten-4 pa-4 rounded-lg mb-4" data-testid="harvest-preview">
            <div v-if="batchLabel" class="d-flex justify-space-between"><span>Batch</span><strong>{{ batchLabel }}</strong></div>
            <div class="d-flex justify-space-between"><span>Average weight</span><strong>{{ preview.avgWeightGrams.toFixed(1) }}g</strong></div>
            <div class="d-flex justify-space-between"><span>Rate applied</span><strong>₹{{ preview.finalRate.toFixed(2) }}/kg</strong></div>
            <template v-if="!isShrimp">
              <div class="d-flex justify-space-between"><span>Discount (5%)</span><strong class="text-error">-{{ preview.discountWeight.toFixed(2) }} kg</strong></div>
              <div class="d-flex justify-space-between"><span>Weight after discount</span><strong>{{ preview.actualWeight.toFixed(2) }} kg</strong></div>
              <div class="d-flex justify-space-between"><span>Commission ({{ commissionRate || 0 }}%)</span><strong class="text-error">-₹{{ preview.commission.toFixed(2) }}</strong></div>
            </template>
            <div class="d-flex justify-space-between"><span>Revenue</span><strong class="text-success">₹{{ preview.revenue.toFixed(2) }}</strong></div>
          </div>

          <v-checkbox
            v-model="markFinal"
            label="This is the final harvest for this batch"
            density="compact"
            hide-details
          />
          <v-alert v-if="markFinal" type="warning" variant="tonal" density="compact" class="my-2">
            This closes the batch: remaining seeds of this fish type are marked harvested and the pond is freed once no
            active stock remains.
          </v-alert>
          <v-checkbox
            v-if="markFinal"
            v-model="confirmFinalConsequences"
            label="I understand this will close the batch"
            density="compact"
            hide-details
            data-testid="confirm-final-checkbox"
          />

          <v-btn variant="text" @click="step = 2">Back</v-btn>
          <v-btn
            color="success"
            :loading="isSubmitting"
            :disabled="!canSubmit"
            data-testid="submit-harvest"
            @click="onSubmit"
          >
            Submit Harvest
          </v-btn>
        </div>
      </v-card-text>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useBatches } from '../../batches/composables/useBatches';
import { usePonds } from '../../ponds/composables/usePonds';
import { useHarvestCheckout, calculateHarvestPreview } from '../composables/useHarvestCheckout';
import { fishTypeService } from '../../settings/api/fishTypeService';
import { farmToday } from '@/farmDay';

const open = defineModel<boolean>('open', { default: false });

const { ponds } = usePonds();
const pondId = ref<string | undefined>(undefined);
const step = ref(1);

const { availableStock, availableCountFor, submit, isSubmitting } = useHarvestCheckout(pondId);

const pondItems = computed(() => ponds.value ?? []);

const fishTypeId = ref<string | undefined>(undefined);
const count = ref<number>(0);
const biomassWeight = ref<number>(0);
const basicRate = ref<number>(0);
const commissionRate = ref<number>(0.2);
const buyer = ref('');
const markFinal = ref(false);
const confirmFinalConsequences = ref(false);

watch(pondId, () => {
  fishTypeId.value = undefined;
});

// A pond can hold several active batches: the harvest belongs to the one its fish came from,
// which is not always the pond's current (newest) batch.
const { batches, error: batchesError } = useBatches();
const chosenBatchId = ref<string | undefined>(undefined);

const candidateBatches = computed(() => {
  const inPond = (batches.value ?? [])
    .filter((b) => b.status === 'Active')
    .map((b) => ({
      id: b.id,
      label: b.name || b.stockingDate,
      stockingDate: b.stockingDate,
      activeTypes: (b.fishSeeds ?? [])
        .filter((s) => s.pondId === pondId.value && s.status === 'Active')
        .map((s) => s.fishTypeId),
    }))
    .filter((b) => b.activeTypes.length > 0);
  const withFish = inPond.filter((b) => b.activeTypes.some((type) => type === fishTypeId.value));
  return withFish.length ? withFish : inPond;
});

const batchId = computed(() => {
  if (candidateBatches.value.length > 1) return chosenBatchId.value;
  return candidateBatches.value[0]?.id ?? pondItems.value.find((p) => p.id === pondId.value)?.currentBatchId;
});
const batchLabel = computed(() => candidateBatches.value.find((b) => b.id === batchId.value)?.label);
const isBatchSettled = computed(() => !!batches.value && (candidateBatches.value.length <= 1 || !!chosenBatchId.value));

watch([pondId, fishTypeId], () => {
  chosenBatchId.value = undefined;
});

// Most harvests take everything left, so start from the available count
watch(fishTypeId, (id) => {
  count.value = availableCountFor(id);
});

// Shrimp carries no 5% discount and no commission
const { data: fishTypes } = fishTypeService.useGetAll();
const selectedType = computed(() => fishTypes.value?.find((ft) => ft.id === fishTypeId.value));
const cultivationType = computed(() => selectedType.value?.cultivationType);
const isShrimp = computed(() => cultivationType.value === 'SHRIMP');

const overStock = computed(() => !!fishTypeId.value && count.value > availableCountFor(fishTypeId.value));

const canProceedToPreview = computed(() =>
  !!selectedType.value && count.value > 0 && biomassWeight.value > 0 && basicRate.value > 0 && !overStock.value &&
  isBatchSettled.value
);

const preview = computed(() =>
  calculateHarvestPreview({
    biomassWeight: biomassWeight.value,
    count: count.value,
    basicRate: basicRate.value,
    commissionRate: commissionRate.value,
    cultivationType: cultivationType.value,
  })
);

// Final-harvest confirmation is a distinct, explicit step (FRS-006): the
// submit button stays disabled until the second checkbox is ticked.
const canSubmit = computed(() => !markFinal.value || confirmFinalConsequences.value);

function close() {
  open.value = false;
  step.value = 1;
  pondId.value = undefined;
  fishTypeId.value = undefined;
  count.value = 0;
  biomassWeight.value = 0;
  markFinal.value = false;
  confirmFinalConsequences.value = false;
}

async function onSubmit() {
  await submit({
    pondId: pondId.value,
    batchId: batchId.value,
    fishTypeId: fishTypeId.value,
    count: count.value,
    biomassWeight: biomassWeight.value,
    basicRate: basicRate.value,
    commissionRate: isShrimp.value ? 0 : commissionRate.value,
    buyer: buyer.value,
    date: farmToday(),
    isFinal: markFinal.value,
  });
  close();
}
</script>
