<template>
  <v-dialog :model-value="modelValue" max-width="520px" @update:model-value="emit('update:modelValue', $event)">
    <v-card>
      <v-card-title>Extend or change feed access</v-card-title>
      <v-card-text>
        <v-alert v-if="message" type="error" variant="tonal" density="compact" class="mb-4">{{ message }}</v-alert>
        <p class="mb-4">
          Your access stays as it is until the warehouse approves.
          <template v-if="access.latestChange?.status === 'PENDING'">Sending this replaces the change that is waiting.</template>
        </p>
        <v-form @submit.prevent="send">
          <v-text-field v-model="form.validTo" label="Last day" type="date" :min="access.validTo ?? undefined"
            variant="outlined" density="compact"></v-text-field>
          <div class="d-flex align-start ga-3">
            <v-text-field v-model="form.amount" :label="unit === 'bags' ? 'Bags a day' : 'Kg a day'" type="number"
              step="any" min="0" variant="outlined" density="compact"></v-text-field>
            <v-btn-toggle :model-value="unit" mandatory density="compact" variant="outlined" color="primary">
              <v-btn value="bags" type="button" @click="showIn('bags')">Bags</v-btn>
              <v-btn value="kg" type="button" @click="showIn('kg')">Kg</v-btn>
            </v-btn-toggle>
          </div>
          <v-combobox
            :model-value="form.feedTypes"
            :items="feedTypes"
            label="Feed types"
            hint="You can add feed types, not remove them"
            persistent-hint
            multiple
            chips
            variant="outlined"
            density="compact"
            @update:model-value="setFeedTypes"
          ></v-combobox>
          <v-card-actions>
            <v-spacer></v-spacer>
            <v-btn variant="text" type="button" @click="emit('update:modelValue', false)">Cancel</v-btn>
            <v-btn color="primary" type="submit" :loading="isLoading">Send request</v-btn>
          </v-card-actions>
        </v-form>
      </v-card-text>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useActionKey } from '@/composables/useActionKey'
import { useApiAction } from '@/composables/useApiAction'
import { useChangeFeedAccess, type FeedAccess, type FeedAccessChangeRequest } from '../api/feedAccess'
import { formatDay } from '../feedDates'
import { fromKg, toKg, type FeedUnit } from '../feedUnits'

const props = defineProps<{ modelValue: boolean; access: FeedAccess; feedTypes: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean] }>()

const unit = ref<FeedUnit>('bags')
const form = ref({ validTo: '', amount: '' as string | number, feedTypes: [] as string[] })
const problem = ref<string | null>(null)

const currentKg = computed(() => props.access.maxKgPerDay ?? 0)
const currentEnd = computed(() => props.access.validTo ?? '')
const currentTypes = computed(() => props.access.feedTypes ?? [])

const changeMutation = useChangeFeedAccess()
const changeKey = useActionKey()
const { execute, error, isLoading } = useApiAction(
  async (accessId: string, data: FeedAccessChangeRequest) => {
    await changeKey.send({ accessId, data },
      idempotencyKey => changeMutation.mutateAsync({ accessId, data, idempotencyKey }))
    emit('update:modelValue', false)
  },
  { successMessage: 'Change requested' },
)
const message = computed(() => problem.value ?? (error.value
  ? error.value.response?.data?.message ?? 'The change could not be sent. Check your connection and send it again.'
  : null))

// Filled in on opening only, so that what was typed stays when the access is loaded again
watch(() => props.modelValue, (open) => {
  if (!open) return
  unit.value = 'bags'
  form.value = {
    validTo: currentEnd.value,
    amount: fromKg(currentKg.value, 'bags'),
    feedTypes: [...currentTypes.value],
  }
  problem.value = null
  error.value = null
}, { immediate: true })

/** The typed amount in kg, or null when there is none. */
function typedKg(): number | null {
  const { amount } = form.value
  return amount === '' || !Number.isFinite(Number(amount)) ? null : toKg(Number(amount), unit.value)
}

function showIn(next: FeedUnit) {
  const kg = typedKg()
  unit.value = next
  if (kg !== null) form.value.amount = fromKg(kg, next)
}

/** The current feed types always stay; one typed in other letters is not a new one. */
function setFeedTypes(chosen: string[]) {
  const all = new Map(currentTypes.value.map(type => [type.trim().toLowerCase(), type]))
  for (const type of chosen) {
    const key = type.trim().toLowerCase()
    if (key && !all.has(key)) all.set(key, type.trim())
  }
  form.value.feedTypes = [...all.values()]
}

function problemWith(kg: number | null): string | null {
  if (kg === null || kg < currentKg.value) {
    return `The daily maximum cannot be less than ${fromKg(currentKg.value, unit.value)} ${unit.value}`
  }
  if (!form.value.validTo || form.value.validTo < currentEnd.value) {
    return `The last day cannot be before ${formatDay(currentEnd.value)}`
  }
  if (kg === currentKg.value && form.value.validTo === currentEnd.value
    && form.value.feedTypes.length === currentTypes.value.length) {
    return 'Change at least one value'
  }
  return null
}

async function send() {
  const maxKgPerDay = typedKg()
  problem.value = problemWith(maxKgPerDay)
  if (problem.value || maxKgPerDay === null) return
  await execute(props.access.id, { feedTypes: form.value.feedTypes, maxKgPerDay, validTo: form.value.validTo })
}
</script>
