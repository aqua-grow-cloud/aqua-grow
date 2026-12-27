<template>
  <v-container fluid>
    <PageHeader title="Expenses">
      <template #actions>
        <v-btn data-test="import" variant="text" size="small" @click="dialog = { kind: 'import' }">Import</v-btn>
        <v-btn
          data-test="export"
          variant="text"
          size="small"
          class="mr-2"
          :disabled="monthError !== null"
          :loading="exporting.pending.value"
          @click="exporting.execute(period, `expenses-${month || 'all'}.csv`)"
        >
          Export
        </v-btn>
        <v-btn
          data-test="add-expense"
          color="primary"
          variant="flat"
          prepend-icon="mdi-plus"
          size="small"
          @click="dialog = { kind: 'add' }"
        >
          Add expense
        </v-btn>
      </template>
    </PageHeader>

    <v-row dense class="mb-2">
      <v-col cols="12" sm="6" md="3">
        <v-text-field
          v-model="month"
          label="Month"
          type="month"
          placeholder="2026-12"
          clearable
          persistent-clear
          :error-messages="monthError ?? []"
          hide-details="auto"
          variant="outlined"
          density="compact"
        />
      </v-col>
      <v-col cols="6" md="3">
        <v-select
          v-model="batchId"
          :items="batchOptions"
          label="Batch"
          :error-messages="batches.isError.value ? 'Batches could not be loaded' : []"
          hide-details="auto"
          variant="outlined"
          density="compact"
        />
      </v-col>
      <v-col cols="6" md="2">
        <v-select v-model="type" :items="TYPE_OPTIONS" label="Type" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="6" md="2">
        <v-select v-model="status" :items="STATUS_OPTIONS" label="Status" variant="outlined" density="compact" hide-details />
      </v-col>
      <v-col cols="12" md="2">
        <v-checkbox v-model="needsReview" label="Needs review" density="compact" hide-details />
      </v-col>
    </v-row>

    <SummaryCards :summary="summary.data.value" />
    <p v-if="type || status || needsReview" class="text-caption text-grey-darken-1 mb-2">
      The totals cover every expense of the month and batch. Only the list below is filtered further.
    </p>

    <v-alert
      v-for="(write, index) in unanswered"
      :key="write.scope"
      :data-test="`unanswered-${index}`"
      type="warning"
      variant="tonal"
      class="mb-4"
    >
      Finance did not answer when you added {{ EXPENSE_TYPES[write.expense.type] }}, {{ rupees(write.expense.amount) }}.
      It may have been recorded. Finish it here rather than entering it again.
      <template #append>
        <v-btn size="small" variant="outlined" @click="dialog = { kind: 'add', scope: write.scope }">Finish</v-btn>
      </template>
    </v-alert>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="list.isFetching.value" indeterminate color="primary" />
      <template v-if="smAndDown">
        <p v-if="list.data.value?.items.length === 0" class="text-center text-grey py-6">No expenses match</p>
        <div
          v-for="item in list.data.value?.items ?? []"
          :key="item.id"
          :data-test="`row-${item.id}`"
          class="pa-3 border-b"
        >
          <div class="d-flex justify-space-between ga-2">
            <span class="font-weight-medium">{{ EXPENSE_TYPES[item.type] }}</span>
            <span class="font-weight-medium text-no-wrap">{{ rupees(item.amount) }}</span>
          </div>
          <div class="d-flex justify-space-between align-start ga-2 text-body-2 text-grey-darken-1">
            <span>{{ formatDay(item.date) }}, {{ item.batchName ?? 'Whole farm' }}</span>
            <StatusChip :expense="item" />
          </div>
          <div v-if="item.detail || item.description || item.payee" class="text-body-2">
            {{ [item.detail, item.description, item.payee].filter(Boolean).join(', ') }}
          </div>
          <div v-if="item.needsReview" class="text-caption text-warning-darken-2">
            Was: {{ oldLabels(item) || 'no label' }}
          </div>
          <div class="d-flex flex-wrap justify-end">
            <ExpenseActions :expense="item" @choose="(action) => choose(action, item)" />
          </div>
        </div>
      </template>
      <v-table v-else density="comfortable">
        <thead>
          <tr>
            <th>Date</th>
            <th>Type</th>
            <th>Description</th>
            <th>Belongs to</th>
            <th class="text-right">Amount</th>
            <th>Status</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="list.data.value?.items.length === 0">
            <td colspan="7" class="text-center text-grey py-6">No expenses match</td>
          </tr>
          <tr v-for="item in list.data.value?.items ?? []" :key="item.id" :data-test="`row-${item.id}`">
            <td class="text-no-wrap">{{ formatDay(item.date) }}</td>
            <td>
              {{ EXPENSE_TYPES[item.type] }}
              <div v-if="item.detail" class="text-caption text-grey-darken-1">{{ item.detail }}</div>
              <div v-if="item.needsReview" class="text-caption text-warning-darken-2">
                Was: {{ oldLabels(item) || 'no label' }}
              </div>
            </td>
            <td>
              {{ item.description }}
              <div v-if="item.payee" class="text-caption text-grey-darken-1">{{ item.payee }}</div>
            </td>
            <td>{{ item.batchName ?? 'Whole farm' }}</td>
            <td class="text-right text-no-wrap">{{ rupees(item.amount) }}</td>
            <td><StatusChip :expense="item" /></td>
            <td class="text-right text-no-wrap">
              <ExpenseActions :expense="item" @choose="(action) => choose(action, item)" />
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>
    <v-pagination v-if="pages > 1 || page > 1" v-model="page" :length="pages" density="comfortable" class="mt-2" />

    <ExpenseDialog
      v-if="dialog?.kind === 'add'"
      :prefilled="dialog.prefilled"
      :scope="dialog.scope"
      @close="finish()"
      @saved="finish()"
    />
    <PaymentDialog v-else-if="dialog?.kind === 'pay'" :expense="dialog.expense" @close="finish()" @saved="finish()" />
    <CorrectDialog
      v-else-if="dialog?.kind === 'correct'"
      :expense="dialog.expense"
      @close="finish()"
      @saved="finish()"
    />
    <ReviewDialog
      v-else-if="dialog?.kind === 'review'"
      :expense="dialog.expense"
      @close="finish()"
      @saved="finish()"
    />
    <ImportDialog v-else-if="dialog?.kind === 'import'" @close="finish()" @saved="finish()" />
    <ExpenseHistory
      v-else-if="dialog?.kind === 'details'"
      :key="dialog.expenseId"
      :expense-id="dialog.expenseId"
      @close="dialog = null"
      @cancel="(expense) => dialog = { kind: 'cancel', expense }"
      @reverse="(payment) => dialog = { kind: 'reverse', payment }"
    />
    <ReasonDialog
      v-else-if="dialog?.kind === 'cancel'"
      :id="dialog.expense.id"
      name="expenses.cancel"
      title="Cancel expense"
      :text="`${EXPENSE_TYPES[dialog.expense.type]}, ${rupees(dialog.expense.amount)}. It leaves the totals and stays in the history.`"
      action="Cancel expense"
      done="Expense cancelled"
      :request="cancelExpense(dialog.expense.id)"
      @close="finish()"
      @saved="finish()"
    />
    <ReasonDialog
      v-else-if="dialog?.kind === 'reverse'"
      :id="dialog.payment.id"
      name="payments.reverse"
      title="Reverse payment"
      :text="`${rupees(dialog.payment.amount)} paid on ${formatDay(dialog.payment.date)} becomes due again.`"
      action="Reverse payment"
      done="Payment reversed"
      :request="reversePayment(dialog.payment.id)"
      @close="finish()"
      @saved="(detail) => finish({ kind: 'details', expenseId: detail.expense.id })"
    />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useDisplay } from 'vuetify'

import { useBatches } from '@/api/batches'
import { errorMessage } from '@/api/client'
import { formatDay, lastDayOf, rupees, today } from '@/api/format'
import {
  type Expense, EXPENSE_STATUSES, EXPENSE_TYPES, type ExpenseRequest, type ExpenseStatus, type ExpenseType,
  type Payment,
} from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import {
  cancelExpense, downloadExpenses, ENTER, type ExpenseQuery, type Period, reversePayment, useExpenses,
  useRefreshExpenses, useSummary,
} from './api/expensesApi'
import CorrectDialog from './components/CorrectDialog.vue'
import ExpenseActions from './components/ExpenseActions.vue'
import ExpenseDialog from './components/ExpenseDialog.vue'
import ExpenseHistory from './components/ExpenseHistory.vue'
import ImportDialog from './components/ImportDialog.vue'
import PaymentDialog from './components/PaymentDialog.vue'
import ReasonDialog from './components/ReasonDialog.vue'
import ReviewDialog from './components/ReviewDialog.vue'
import StatusChip from './components/StatusChip.vue'
import SummaryCards from './components/SummaryCards.vue'
import { type ExpenseForm, formFromAddress, oldLabels } from './expenseForm'

const PAGE_SIZE = 50

const TYPE_OPTIONS = [
  { value: null, title: 'All types' },
  ...Object.entries(EXPENSE_TYPES).map(([value, title]) => ({ value, title })),
]
const STATUS_OPTIONS = [
  { value: null, title: 'Any status' },
  ...Object.entries(EXPENSE_STATUSES).map(([value, title]) => ({ value, title })),
]

const route = useRoute()
const router = useRouter()
/** Too narrow for the table */
const { smAndDown } = useDisplay()

// --- Filters. A link to what is waiting shows it whatever its month ---

const linkedStatus = Object.keys(EXPENSE_STATUSES).find((name) => name === route.query.status) as ExpenseStatus | undefined
const status = ref<ExpenseStatus | null>(linkedStatus ?? null)
const needsReview = ref(route.query.needsReview === 'true')
/** Empty for every date; clearing the field makes it null */
const month = ref<string | null>(status.value || needsReview.value ? '' : today().slice(0, 7))
const batchId = ref<string | null>(null)
const type = ref<ExpenseType | null>(null)
const page = ref(1)

// Some browsers show the month as plain text
const monthError = computed(() => (month.value && !/^2\d{3}-(0[1-9]|1[0-2])$/.test(month.value)
  ? 'Write it as 2026-12' : null))
const mayAsk = computed(() => monthError.value === null)

const period = computed<Period>(() => ({
  from: month.value ? `${month.value}-01` : undefined,
  to: month.value ? lastDayOf(month.value) : undefined,
  batchId: batchId.value ?? undefined,
}))
const query = computed<ExpenseQuery>(() => ({
  ...period.value,
  type: type.value ?? undefined,
  status: status.value ?? undefined,
  needsReview: needsReview.value || undefined,
  page: page.value - 1,
  size: PAGE_SIZE,
}))
watch([month, batchId, type, status, needsReview], () => { page.value = 1 }, { flush: 'sync' })

const batches = useBatches()
const batchOptions = computed(() => [
  { value: null, title: 'All batches' },
  ...(batches.data.value ?? []).map(({ id, name }) => ({ value: id, title: name })),
])

const list = useExpenses(query, mayAsk)
const summary = useSummary(period, mayAsk)
const loadError = computed(() => {
  const error = list.error.value ?? summary.error.value
  return error ? errorMessage(error) : null
})
const pages = computed(() => Math.ceil((list.data.value?.total ?? 0) / PAGE_SIZE))

const exporting = useApiAction(downloadExpenses)

// --- Dialogs, one at a time ---

type Dialog =
  | { kind: 'add'; prefilled?: ExpenseForm; scope?: string }
  | { kind: 'pay' | 'correct' | 'review' | 'cancel'; expense: Expense }
  | { kind: 'details'; expenseId: string }
  | { kind: 'reverse'; payment: Payment }
  | { kind: 'import' }

/** The dialog of /expenses/new; an address that fills nothing in opens the same form as the button. */
function linkedDialog(): Dialog | null {
  if (route.params.form !== 'new') {
    return null
  }
  return { kind: 'add', prefilled: Object.keys(route.query).length > 0 ? formFromAddress(route.query) : undefined }
}

const dialog = ref<Dialog | null>(linkedDialog())

function choose(action: 'pay' | 'review' | 'correct' | 'details', expense: Expense) {
  dialog.value = action === 'details' ? { kind: action, expenseId: expense.id } : { kind: action, expense }
}

/** Expenses that were sent and may or may not be recorded. */
const listUnanswered = () => unansweredWrites(ENTER)
  .map(({ scope, body }) => ({ scope, expense: body as ExpenseRequest }))
const unanswered = ref(listUnanswered())

const refresh = useRefreshExpenses()

/** After a write, or a form closed without an answer: shows what is next, with fresh figures. */
async function finish(next: Dialog | null = null) {
  dialog.value = next
  await refresh()
}

watch(dialog, (now) => {
  unanswered.value = listUnanswered()
  // The form's address would open it again on a reload
  if (now === null && route.params.form === 'new') {
    router.replace('/expenses')
  }
})
</script>
