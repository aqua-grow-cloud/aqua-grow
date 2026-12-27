<template>
  <v-card v-if="saved" variant="outlined" class="rounded-lg pa-4">
    <p class="mb-4">The lease is recorded. Please check:</p>
    <v-alert v-for="warning in saved.warnings" :key="warning" type="warning" variant="tonal" density="compact" class="mb-4">
      {{ warning }}
    </v-alert>
    <v-btn data-test="open-lease" color="primary" variant="flat" :to="`/leases/${saved.lease.id}`">Open the lease</v-btn>
  </v-card>

  <v-card v-else data-test="lease" variant="outlined" class="rounded-lg pa-4">
    <v-alert v-if="write.frozen.value" type="warning" variant="tonal" density="compact" class="mb-4">
      Finance did not answer, so this may have been recorded. Retry sends the same request and cannot record it twice.
    </v-alert>
    <v-form :disabled="write.frozen.value || write.pending.value" @submit.prevent="submit">
      <v-row dense>
        <v-col cols="12" sm="6" md="4">
          <v-text-field v-model="form.owner" label="Owner" :maxlength="255" variant="outlined" density="compact" />
        </v-col>
        <v-col cols="12" sm="6" md="8">
          <v-select
            v-model="pondIds"
            :items="pondOptions"
            label="Ponds"
            multiple
            chips
            :error-messages="ponds.isError.value ? 'Ponds could not be loaded' : []"
            variant="outlined"
            density="compact"
          />
        </v-col>
        <v-col cols="6" md="2">
          <v-text-field
            v-model="form.acres"
            label="Acres"
            inputmode="decimal"
            :error-messages="acresError(form.acres) ?? []"
            variant="outlined"
            density="compact"
          />
        </v-col>
        <v-col cols="6" md="4">
          <AmountField v-model="form.rate" label="Rate per acre, yearly" :error="amountError(form.rate)" />
        </v-col>
        <v-col cols="6" md="3">
          <v-text-field v-model="form.start" label="Start" type="date" max="9999-12-31" variant="outlined" density="compact" />
        </v-col>
        <v-col cols="6" md="3">
          <v-text-field
            v-model="form.end"
            label="End"
            type="date"
            :min="form.start"
            max="9999-12-31"
            :error-messages="endsTooSoon ? 'It cannot end before it starts' : []"
            variant="outlined"
            density="compact"
          />
        </v-col>
        <v-col cols="12" sm="6" md="4">
          <AmountField v-model="total" label="Total" :error="amountError(total)" @blur="forgetEmptyTotal" />
        </v-col>
        <v-col v-if="hint" cols="12" sm="6" md="8" class="text-body-2 text-grey-darken-1">{{ hint }}</v-col>
        <v-col v-if="copied.isError.value" cols="12">
          <v-alert type="warning" variant="tonal" density="compact" class="mb-4">
            Copied lease expenses could not be loaded. If this lease was copied from the farm app, reload the page before
            confirming, or it is counted twice.
          </v-alert>
        </v-col>
        <v-col v-if="copied.isLoading.value" cols="12" class="text-body-2 text-grey-darken-1">
          Looking for lease expenses copied from the farm app. Wait for them, or this lease may be counted twice.
        </v-col>
        <v-col v-if="copiedOptions.length > 0" cols="12">
          <v-select
            v-model="form.replacesExpenseId"
            :items="copiedOptions"
            label="Replaces a copied expense"
            clearable
            persistent-hint
            hint="Choose it if this lease was copied from the farm app. It is cancelled, and what was paid moves to the instalments."
            variant="outlined"
            density="compact"
            @update:model-value="takeBatchOfCopied"
          />
        </v-col>
      </v-row>

      <h2 class="text-subtitle-1 mt-4 mb-2">Instalments</h2>
      <v-row
        v-for="(instalment, index) in form.instalments"
        :key="index"
        :data-test="`instalment-${index}`"
        dense
        class="border-b mb-2"
      >
        <v-col cols="6" md="3">
          <v-text-field
            v-model="instalment.dueDate"
            label="Due on"
            type="date"
            max="9999-12-31"
            variant="outlined"
            density="compact"
          />
        </v-col>
        <v-col cols="6" md="3">
          <AmountField v-model="instalment.amount" :error="amountError(instalment.amount)" />
        </v-col>
        <v-col cols="8" md="4"><BatchSelect v-model="instalment.batch" /></v-col>
        <v-col cols="4" md="2">
          <v-btn
            v-if="form.instalments.length > 1"
            :data-test="`remove-${index}`"
            variant="text"
            size="small"
            :disabled="write.frozen.value || write.pending.value"
            @click="form.instalments.splice(index, 1)"
          >
            Remove
          </v-btn>
        </v-col>
      </v-row>

      <p v-if="agreed !== null" class="text-right mb-2">
        Instalments {{ rupees(sumOf(form.instalments)) }} of {{ rupees(agreed) }}
        <v-chip v-if="addsUp(form)" color="success" size="small" label>Matches</v-chip>
        <span v-else class="d-block text-error">Instalments must add up to the total</span>
      </p>

      <p v-if="stillNeeded.length > 0" class="text-right text-body-2 text-grey-darken-1 mb-2">
        Still needed: {{ stillNeeded.join(', ') }}
      </p>
      <p class="text-right text-body-2 text-grey-darken-1 mb-2">
        Owner, ponds, acres, rate and start cannot be changed after confirming.
        {{ form.replacesExpenseId ? 'The copied expense is cancelled for good.' : '' }}
      </p>
      <div class="d-flex flex-wrap justify-end ga-2">
        <v-btn
          data-test="add-instalment"
          variant="tonal"
          :disabled="write.frozen.value || write.pending.value"
          @click="form.instalments.push(emptyInstalment(copiedBatch))"
        >
          Add instalment
        </v-btn>
        <v-btn
          data-test="confirm"
          color="primary"
          variant="flat"
          :loading="write.pending.value"
          :disabled="write.pending.value || (!write.frozen.value && !isComplete(form))"
          @click="submit"
        >
          {{ write.frozen.value ? 'Retry' : 'Confirm lease' }}
        </v-btn>
      </div>
    </v-form>
  </v-card>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'

import { errorMessage } from '@/api/client'
import { usePonds } from '@/api/farm'
import { formatDay, rupees } from '@/api/format'
import type { ConfirmedLease, Expense, LeaseRequest, Pond } from '@/api/types'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { useExpenseDetail, useExpenses, useRefreshExpenses } from '../../expenses/api/expensesApi'
import AmountField from '../../expenses/components/AmountField.vue'
import BatchSelect from '../../expenses/components/BatchSelect.vue'
import { amountError, amountText } from '../../expenses/expenseForm'
import { CONFIRM, confirmLease } from '../api/leasesApi'
import {
  acresError, addsUp, emptyInstalment, isComplete, type LeaseForm, missing, suggestedTotal, suggestion, sumOf,
  toBatch, toForm, toRequest, totalOf,
} from '../leaseForm'

const props = defineProps<{
  /** Tells this form's unanswered write from those of others */
  scope: string
  prefilled: LeaseForm
}>()

const router = useRouter()
const notifyStore = useNotifyStore()
const refresh = useRefreshExpenses()

const write = useIdempotentWrite(CONFIRM)
write.begin(props.scope)
const unanswered = write.frozenRequest() as LeaseRequest | null
const form = ref<LeaseForm>(unanswered ? toForm(unanswered) : props.prefilled)

// --- Ponds, by id: one that was renamed or removed since the last lease stays available ---

const ponds = usePonds()
const knownPonds = computed(() => {
  const known = new Map<string, Pond>(form.value.ponds.map((pond) => [pond.id, pond]))
  for (const { id, name } of ponds.data.value ?? []) {
    known.set(id, { id, name })
  }
  return known
})
const pondOptions = computed(() => [...knownPonds.value.values()].map(({ id, name }) => ({ value: id, title: name })))
const pondIds = computed({
  get: () => form.value.ponds.map(({ id }) => id),
  set: (ids: string[]) => { form.value.ponds = ids.flatMap((id) => knownPonds.value.get(id) ?? []) },
})

// --- The total: suggested until someone types one ---

const total = computed({
  get: () => {
    const suggested = suggestedTotal(form.value)
    return form.value.total ?? (suggested === null ? '' : amountText(suggested))
  },
  set: (text: string) => { form.value.total = text },
})
function forgetEmptyTotal() {
  if (!form.value.total?.trim()) {
    form.value.total = null
  }
}
const agreed = computed(() => totalOf(form.value))
const hint = computed(() => {
  const suggested = suggestion(form.value)
  return suggested && `${form.value.acres} acres for ${suggested.years === 1 ? 'one year' : `${suggested.years} years`}: `
    + `${rupees(suggested.total)}. Change the total if you agreed another.`
})

const stillNeeded = computed(() => missing(form.value))
const endsTooSoon = computed(() => form.value.start !== '' && form.value.end !== '' && form.value.end < form.value.start)

// --- Lease expenses copied from the farm app, which this lease may be ---

const copied = useExpenses(ref({ type: 'LEASE' as const, source: 'IMPORT' as const, page: 0, size: 200 }))
const titleOf = ({ amount, date, batchName, description, payee }: Expense) =>
  [rupees(amount), formatDay(date), batchName, description, payee].filter(Boolean).join(', ')
const copiedExpenses = computed(() => (copied.data.value?.items ?? []).filter(({ amount }) => amount > 0))
// The one an unanswered lease replaces has left the list if that lease was recorded
const sentId = unanswered?.replacesExpenseId ?? null
const sent = useExpenseDetail(sentId ?? '', sentId !== null)
const copiedOptions = computed(() => {
  const options = copiedExpenses.value.map((expense) => ({ value: expense.id, title: titleOf(expense) }))
  if (sentId !== null && !options.some(({ value }) => value === sentId)) {
    options.unshift({ value: sentId, title: sent.data.value ? titleOf(sent.data.value.expense) : 'The one you chose' })
  }
  return options
})

/** The batch that bore the copied expense, so that its cost stays there unless someone changes it. */
const copiedBatch = computed(() => {
  const chosen = copiedExpenses.value.find(({ id }) => id === form.value.replacesExpenseId)
  return chosen ? toBatch(chosen) : null
})
function takeBatchOfCopied() {
  for (const instalment of form.value.instalments) {
    instalment.batch ??= copiedBatch.value
  }
}

/** Set when there is something to read before moving on */
const saved = ref<ConfirmedLease | null>(null)

let left = false
onBeforeUnmount(() => { left = true })

async function submit() {
  if (!write.frozen.value && !isComplete(form.value)) {
    return
  }
  try {
    const result = await write.send(toRequest(form.value), confirmLease)
    if (result === undefined) {
      return
    }
    void refresh()
    if (left) {
      // The person is elsewhere by now
      notifyStore.notify(['Lease recorded', ...result.warnings].join('. '))
      return
    }
    notifyStore.notify('Lease recorded')
    if (result.warnings.length > 0) {
      saved.value = result
    } else {
      await router.push(`/leases/${result.lease.id}`)
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  }
}
</script>
