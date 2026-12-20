<template>
  <v-card>
    <v-card-title>Daily Feed Log</v-card-title>
    <v-card-text>
      <v-alert v-if="switchedOn && !reachable" type="warning" variant="tonal" density="compact" class="mb-4">
        The feed warehouse cannot be reached. Feeding cannot be logged until it answers.
      </v-alert>
      <v-form @submit.prevent="save">
        <v-row>
          <v-col cols="12" sm="6">
            <v-select
              v-model="form.batchId"
              :items="activeBatches"
              item-title="label"
              item-value="id"
              label="Select Batch"
              variant="outlined"
              density="compact"
              required
            ></v-select>
          </v-col>
          <v-col v-if="form.batchId" cols="12">
            <v-alert variant="tonal" color="info" density="compact">
              <strong>Batch total:</strong> {{ batchTotalKg.toFixed(2) }} kg / {{ batchTotalBags.toFixed(2) }} bags
            </v-alert>
          </v-col>
          <v-col cols="12" sm="6">
            <v-text-field
              v-model="form.date"
              label="Date"
              type="date"
              variant="outlined"
              density="compact"
              required
            ></v-text-field>
          </v-col>
          <v-col cols="12" sm="4">
            <v-text-field
              v-model="form.time"
              label="Time"
              type="time"
              variant="outlined"
              density="compact"
              required
            ></v-text-field>
          </v-col>
           <v-col cols="12" sm="4">
            <v-select
              v-model="form.feedType"
              :items="inventoryItems"
              label="Feed Type"
              variant="outlined"
              density="compact"
              required
            ></v-select>
          </v-col>
          <v-col cols="12" sm="2">
            <v-text-field
              v-model.number="displayAmount"
              :label="`Amount (${unit})`"
              type="number"
              variant="outlined"
              density="compact"
              required
            ></v-text-field>
          </v-col>
          <v-col cols="12" sm="2">
            <v-btn-toggle
              v-model="unit"
              mandatory
              color="primary"
              variant="outlined"
              density="compact"
            >
              <v-btn value="kg">Kg</v-btn>
              <v-btn value="bags">Bags</v-btn>
            </v-btn-toggle>
          </v-col>
        </v-row>
        <v-alert v-if="logRefusal" type="error" variant="tonal" density="compact" class="mb-4">
          {{ logRefusal }}
        </v-alert>
        <v-btn color="primary" type="submit" :disabled="!isValid">Log Feed</v-btn>
      </v-form>

      <v-divider class="my-4"></v-divider>

      <h3 class="text-subtitle-1 mb-2">Recent Logs</h3>
      <v-table density="compact">
        <thead>
          <tr>
            <th>Date</th>
            <th>Batch/Pond</th>
            <th>Feed</th>
            <th>Amount</th>
            <th>Time</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="log in recentLogs" :key="log.id">
            <td>{{ log.date }}</td>
            <td>{{ getBatchLabel(log.batchId) }}</td>
            <td>{{ log.feedType }}</td>
            <td>{{ log.amount }} kg</td>
            <td>{{ log.time }}</td>
            <td class="text-right">
              <v-btn icon="mdi-pencil" size="x-small" variant="text" color="primary" @click="startEdit(log)"></v-btn>
              <v-btn icon="mdi-delete" size="x-small" variant="text" color="error" @click="confirmDelete(log)"></v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card-text>
  </v-card>

  <!-- Edit Dialog -->
  <v-dialog v-model="editDialog" max-width="520px" persistent>
    <v-card>
      <v-card-title>Edit Feed Log</v-card-title>
      <v-card-text>
        <v-alert v-if="updateRefusal" type="error" variant="tonal" density="compact" class="mb-4">
          {{ updateRefusal }}
        </v-alert>
        <v-form @submit.prevent="saveEdit" ref="editForm">
          <v-row>
            <v-col cols="12" sm="6">
              <v-select
                v-model="editData.batchId"
                :items="activeBatches"
                item-title="label"
                item-value="id"
                label="Batch"
                variant="outlined"
                density="compact"
                required
              ></v-select>
            </v-col>
            <v-col cols="12" sm="6">
              <v-text-field
                v-model="editData.date"
                label="Date"
                type="date"
                variant="outlined"
                density="compact"
                required
              ></v-text-field>
            </v-col>
            <v-col cols="12" sm="4">
              <v-text-field
                v-model="editData.time"
                label="Time"
                type="time"
                variant="outlined"
                density="compact"
              ></v-text-field>
            </v-col>
            <v-col cols="12" sm="4">
              <v-select
                v-model="editData.feedType"
                :items="inventoryItems"
                label="Feed Type"
                variant="outlined"
                density="compact"
                required
              ></v-select>
            </v-col>
            <v-col cols="12" sm="2">
              <v-text-field
                v-model.number="editDisplayAmount"
                :label="`Amount (${editUnit})`"
                type="number"
                variant="outlined"
                density="compact"
                required
              ></v-text-field>
            </v-col>
            <v-col cols="12" sm="2">
              <v-btn-toggle v-model="editUnit" mandatory color="primary" variant="outlined" density="compact">
                <v-btn value="kg">Kg</v-btn>
                <v-btn value="bags">Bags</v-btn>
              </v-btn-toggle>
            </v-col>
          </v-row>
        </v-form>
      </v-card-text>
      <v-card-actions>
        <v-spacer></v-spacer>
        <v-btn variant="text" @click="editDialog = false">Cancel</v-btn>
        <v-btn color="primary" :loading="updateMutation.isPending.value" @click="saveEdit">Save</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>

  <!-- Delete Confirmation -->
  <v-dialog v-model="deleteDialog" max-width="400px">
    <v-card>
      <v-card-title>Delete Feed Log?</v-card-title>
      <v-card-text>
        Are you sure? The <strong>{{ logToDelete?.amount }} kg</strong> of
        <strong>{{ logToDelete?.feedType }}</strong> logged on
        <strong>{{ logToDelete?.date }}</strong>
        {{ switchedOn ? 'will be returned to the feed warehouse.' : 'will be restored to inventory.' }}
        <v-alert v-if="deleteRefusal" type="error" variant="tonal" density="compact" class="mt-4">
          {{ deleteRefusal }}
        </v-alert>
      </v-card-text>
      <v-card-actions>
        <v-spacer></v-spacer>
        <v-btn variant="text" @click="deleteDialog = false">Cancel</v-btn>
        <v-btn color="error" :loading="deleteMutation.isPending.value" @click="doDelete">Delete</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import {computed, ref, watch} from 'vue';
import {useBatches} from '../../batches/composables/useBatches';
import {usePonds} from '../../ponds/composables/usePonds';
import {feedLogService} from '../api/feedLogService';
import {feedStockService} from '../../inventory/api/feedStockService';
import {fishTypeService} from '../../settings/api/fishTypeService';
import type {Batch, FeedLog} from '@/api/generated/model';
import {useApiAction} from '@/composables/useApiAction.ts';
import {useActionKey} from '@/composables/useActionKey';
import {useFeedAccess} from '../../batches/api/feedAccess';

// Use composables
const { batches, getBatchById } = useBatches();
const { getPondById } = usePonds();
const { data: feedLogs } = feedLogService.useGetAll();
const { data: feedStock } = feedStockService.useGetAll();
const { data: fishTypes } = fishTypeService.useGetAll();
const { enrolled, switchedOn, reachable, availability } = useFeedAccess();
const logFeedMutation = feedLogService.useLog();
const updateMutation = feedLogService.useUpdate();
const deleteMutation = feedLogService.useDelete();

// A switched-on company draws from the warehouse, so its own stock no longer says what can be fed
const inventoryItems = computed(() => {
  if (switchedOn.value) return availability.value.map(a => a.feedType);
  return feedStock.value?.map(s => s.feedType).filter((type): type is string => !!type) || [];
});

const latestActiveBatchId = computed(() => {
  const active = batches.value?.filter((b: Batch) => b.status === 'Active') || [];
  if (active.length === 0) return '';
  const sorted = active.length === 1
    ? active
    : [...active].sort((a, b) => (b.stockingDate || '').localeCompare(a.stockingDate || ''));
  return sorted.find(() => true)?.id ?? '';
});

const defaultFeedType = computed(() =>
  inventoryItems.value.length === 1 ? inventoryItems.value[0] : ''
);

const unit = ref<'kg' | 'bags'>('kg');
const displayAmount = ref(0);

const activeBatches = computed(() => {
  return batches.value?.filter((b: Batch) => b.status === 'Active').map((b: Batch) => {
    const pondNames = [...new Set(b.fishSeeds?.map(s => getPondById(s.pondId || '')?.name).filter(Boolean))].join(', ') || 'Unknown';
    const speciesList = [...new Set(b.fishSeeds?.map(s => getFishTypeName((s as any).fishTypeId)) || [])].join(', ') || 'Unknown';
    return {
      id: b.id,
      label: b.name
    };
  }) || [];
});

function getFishTypeName(id?: string) {
    if (!id) return '-';
    return fishTypes.value?.find(t => t.id === id)?.name || id;
}

const defaultForm = {
  batchId: '',
  date: new Date().toISOString().substr(0, 10),
  time: '09:00',
  feedType: '',
  amount: 0
};

const form = ref({ ...defaultForm });

// Set batch default once batches load (or immediately if already loaded)
watch(latestActiveBatchId, (id) => {
  if (id && !form.value.batchId) form.value.batchId = id;
}, { immediate: true });

// The options change from local stock to the warehouse's once feed access is known
watch(switchedOn, (on) => {
  if (on && !inventoryItems.value.includes(form.value.feedType)) form.value.feedType = defaultFeedType.value ?? '';
});

// Auto-select feed type when there is only one option
watch(defaultFeedType, (ft) => {
  if (ft && !form.value.feedType) form.value.feedType = ft;
}, { immediate: true });

const isValid = computed(() => form.value.batchId && displayAmount.value > 0 && form.value.feedType);

const BAGS_TO_KG = 40

const batchTotalKg = computed(() =>
  (feedLogs.value || [])
    .filter(l => l.batchId === form.value.batchId)
    .reduce((sum, l) => sum + (l.amount ?? 0), 0)
)

const batchTotalBags = computed(() => batchTotalKg.value / BAGS_TO_KG)

const recentLogs = computed(() => {
  return [...(feedLogs.value || [])].sort((a: FeedLog, b: FeedLog) =>
    new Date(b.date || '').getTime() - new Date(a.date || '').getTime()
  ).slice(0, 5);
});

function getBatchLabel(batchId?: string) {
    if (!batchId) return 'Unknown';
    const batch = getBatchById(batchId);
    if (!batch) return batchId;
    const pondNames = [...new Set(batch.fishSeeds?.map((s: any) => getPondById(s.pondId || '')?.name).filter(Boolean))].join(', ') || 'Unknown';
    return `${batch.name} (${pondNames})`;
}

// The server's reason, shown beside the form for companies the warehouse knows
type ApiError = ReturnType<typeof useApiAction>['error'];
const refusalOf = (error: ApiError) => computed(() => enrolled.value ? error.value?.response?.data?.message : undefined);

const logKey = useActionKey();
const { execute: executeLogFeed, error: logError } = useApiAction(
    async () => {
      const data = { ...form.value };
      await logKey.send(data, (idempotencyKey) => logFeedMutation.mutateAsync({ data, idempotencyKey }));
      // Reset amount
      displayAmount.value = 0;
      form.value.amount = 0;
    },
    { successMessage: 'Feed logged successfully' }
);
const logRefusal = refusalOf(logError);

async function save() {
  // Convert bags to kg if needed (1 bag = 40kg)
  form.value.amount = unit.value === 'bags' ? displayAmount.value * BAGS_TO_KG : displayAmount.value;

  await executeLogFeed();
}

// --- Edit ---
const editDialog = ref(false);
const editData = ref<FeedLog>({});
const editUnit = ref<'kg' | 'bags'>('kg');
const editDisplayAmount = ref(0);

const updateKey = useActionKey();
const { execute: saveEdit, error: updateError } = useApiAction(
    async () => {
      const id = editData.value.id!;
      const data = {
        ...editData.value,
        amount: editUnit.value === 'bags' ? editDisplayAmount.value * BAGS_TO_KG : editDisplayAmount.value
      };
      await updateKey.send({ id, data }, (idempotencyKey) => updateMutation.mutateAsync({ id, data, idempotencyKey }));
      editDialog.value = false;
    },
    { successMessage: 'Feed log updated' }
);
const updateRefusal = refusalOf(updateError);

function startEdit(log: FeedLog) {
  editData.value = { ...log };
  editDisplayAmount.value = log.amount ?? 0;
  editUnit.value = 'kg';
  updateError.value = null;
  editDialog.value = true;
}

// --- Delete ---
const deleteDialog = ref(false);
const logToDelete = ref<FeedLog | null>(null);

const deleteKey = useActionKey();
const { execute: doDelete, error: deleteError } = useApiAction(
    async () => {
      const id = logToDelete.value!.id!;
      await deleteKey.send({ id }, (idempotencyKey) => deleteMutation.mutateAsync({ id, idempotencyKey }));
      deleteDialog.value = false;
      logToDelete.value = null;
    },
    { successMessage: 'Feed log deleted' }
);
const deleteRefusal = refusalOf(deleteError);

function confirmDelete(log: FeedLog) {
  logToDelete.value = log;
  deleteError.value = null;
  deleteDialog.value = true;
}
</script>
