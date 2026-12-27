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

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg">
      <v-progress-linear v-if="list.isFetching.value" indeterminate color="primary" />
      <v-table density="comfortable">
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
              <v-btn
                v-if="item.due !== 0"
                :data-test="`pay-${item.id}`"
                size="small"
                variant="tonal"
                color="primary"
                @click="dialog = { kind: 'pay', expense: item }"
              >
                Pay
              </v-btn>
              <v-btn
                v-if="item.needsReview && item.status !== 'CANCELLED'"
                :data-test="`review-${item.id}`"
                size="small"
                variant="text"
                @click="dialog = { kind: 'review', expense: item }"
              >
                Review
              </v-btn>
              <v-btn
                v-if="madeBy(item)"
                :data-test="`open-${item.id}`"
                size="small"
                variant="text"
                :to="madeBy(item)!"
              >
                Open
              </v-btn>
              <v-btn
                v-else-if="item.status !== 'CANCELLED'"
                :data-test="`correct-${item.id}`"
                size="small"
                variant="text"
                @click="dialog = { kind: 'correct', expense: item }"
              >
                Correct
              </v-btn>
              <v-btn
                :data-test="`details-${item.id}`"
                size="small"
                variant="text"
                @click="dialog = { kind: 'details', expenseId: item.id }"
              >
                Details
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>
    <v-pagination v-if="pages > 1 || page > 1" v-model="page" :length="pages" density="comfortable" class="mt-2" />

    <ExpenseDialog
      v-if="dialog?.kind === 'add'"
      :prefilled="dialog.prefilled"
      @close="dialog = null"
      @saved="finish()"
    />
    <PaymentDialog v-else-if="dialog?.kind === 'pay'" :expense="dialog.expense" @close="dialog = null" @saved="finish()" />
    <CorrectDialog
      v-else-if="dialog?.kind === 'correct'"
      :expense="dialog.expense"
      @close="dialog = null"
      @saved="finish()"
    />
    <ReviewDialog
      v-else-if="dialog?.kind === 'review'"
      :expense="dialog.expense"
      @close="dialog = null"
      @saved="finish()"
    />
    <ImportDialog v-else-if="dialog?.kind === 'import'" @close="dialog = null" @saved="finish()" />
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
      @close="dialog = null"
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
      @close="dialog = null"
      @saved="(detail) => finish({ kind: 'details', expenseId: detail.expense.id })"
    />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useBatches } from '@/api/batches'
import { errorMessage } from '@/api/client'
import { formatDay, lastDayOf, rupees, today } from '@/api/format'
import {
  type Expense, EXPENSE_STATUSES, EXPENSE_TYPES, type ExpenseStatus, type ExpenseType, type Payment,
} from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useApiAction } from '@/composables/useApiAction'
import {
  cancelExpense, downloadExpenses, type ExpenseQuery, type Period, reversePayment, useExpenses, useRefreshExpenses,
  useSummary,
} from './api/expensesApi'
import CorrectDialog from './components/CorrectDialog.vue'
import ExpenseDialog from './components/ExpenseDialog.vue'
import ExpenseHistory from './components/ExpenseHistory.vue'
import ImportDialog from './components/ImportDialog.vue'
import PaymentDialog from './components/PaymentDialog.vue'
import ReasonDialog from './components/ReasonDialog.vue'
import ReviewDialog from './components/ReviewDialog.vue'
import StatusChip from './components/StatusChip.vue'
import SummaryCards from './components/SummaryCards.vue'
import { type ExpenseForm, formFromAddress, madeBy, oldLabels } from './expenseForm'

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
  | { kind: 'add'; prefilled?: ExpenseForm }
  | { kind: 'pay' | 'correct' | 'review' | 'cancel'; expense: Expense }
  | { kind: 'details'; expenseId: string }
  | { kind: 'reverse'; payment: Payment }
  | { kind: 'import' }

const dialog = ref<Dialog | null>(
  route.params.form === 'new' ? { kind: 'add', prefilled: formFromAddress(route.query) } : null)

const refresh = useRefreshExpenses()

/** After a write: shows what is next, with fresh figures. */
async function finish(next: Dialog | null = null) {
  dialog.value = next
  await refresh()
}

watch(dialog, (now) => {
  // The form's address would open it again on a reload
  if (now === null && route.params.form === 'new') {
    router.replace('/expenses')
  }
})
</script>
