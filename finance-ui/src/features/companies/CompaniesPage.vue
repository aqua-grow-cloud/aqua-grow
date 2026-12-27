<template>
  <v-container fluid>
    <PageHeader title="Service companies">
      <template #actions>
        <v-btn data-test="add-company" variant="text" size="small" @click="dialog = { kind: 'add' }">Add company</v-btn>
        <v-btn data-test="add-bill" color="primary" variant="flat" prepend-icon="mdi-plus" size="small" :to="NEW_BILL">
          Add bill
        </v-btn>
      </template>
    </PageHeader>

    <v-alert v-if="unanswered" data-test="unanswered" type="warning" variant="tonal" class="mb-4">
      Finance did not answer when you confirmed a bill for {{ formatMonth(unanswered.month) }}. It may have been recorded.
      Finish it here rather than entering it again.
      <template #append><v-btn size="small" variant="outlined" :to="NEW_BILL">Finish</v-btn></template>
    </v-alert>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ errorMessage(loadError) }}</v-alert>

    <v-card variant="outlined" class="rounded-lg mb-4">
      <v-card-title class="text-subtitle-1">Bills</v-card-title>
      <v-progress-linear v-if="bills.isFetching.value" indeterminate color="primary" />
      <p v-if="bills.data.value?.length === 0" class="px-4 pb-4 text-grey-darken-1">No bills yet</p>
      <div v-for="bill in bills.data.value ?? []" :key="bill.id" :data-test="`bill-${bill.id}`" class="pa-3 border-t">
        <v-row dense align="center">
          <v-col cols="8" md="5">
            <span class="font-weight-medium">{{ bill.companyName }}, {{ formatMonth(bill.month) }}</span>
            <span class="d-block text-body-2 text-grey-darken-1">{{ linesOf(bill) }}</span>
          </v-col>
          <v-col cols="4" md="3" class="text-right">
            {{ rupees(bill.expense.amount) }}
            <div><StatusChip :expense="bill.expense" /></div>
          </v-col>
          <v-col cols="12" md="4" class="text-right">
            <template v-if="bill.expense.status !== 'CANCELLED'">
              <v-btn
                v-if="bill.expense.due !== 0"
                :data-test="`pay-${bill.id}`"
                size="small"
                variant="tonal"
                color="primary"
                @click="dialog = { kind: 'pay', bill }"
              >
                Pay
              </v-btn>
              <v-btn :data-test="`correct-${bill.id}`" size="small" variant="text" :to="correctionForm(bill.id)">Correct</v-btn>
              <v-btn
                :data-test="`cancel-${bill.id}`"
                size="small"
                variant="text"
                :disabled="bill.expense.settled !== 0"
                @click="dialog = { kind: 'cancel', bill }"
              >
                Cancel
              </v-btn>
            </template>
            <v-btn :data-test="`details-${bill.id}`" size="small" variant="text" @click="dialog = { kind: 'details', bill }">
              Details
            </v-btn>
            <span
              v-if="bill.expense.status !== 'CANCELLED' && bill.expense.settled !== 0"
              class="d-block text-caption text-grey-darken-1"
            >
              To cancel it, reverse its payments in Details
            </span>
          </v-col>
        </v-row>
      </div>
    </v-card>

    <v-card variant="outlined" class="rounded-lg">
      <v-card-title class="text-subtitle-1">Companies</v-card-title>
      <p v-if="companies.data.value?.length === 0" class="px-4 pb-4 text-grey-darken-1">
        No companies yet. Add one, then choose it for the workers it pays, under Employees and pay.
      </p>
      <div
        v-for="company in companies.data.value ?? []"
        :key="company.id"
        class="d-flex justify-space-between align-center px-4 py-2 border-t"
      >
        <span>{{ [company.name, company.phone].filter(Boolean).join(', ') }}</span>
        <v-btn :data-test="`edit-${company.id}`" size="small" variant="text" @click="dialog = { kind: 'edit', company }">Edit</v-btn>
      </div>
    </v-card>

    <CompanyDialog v-if="dialog?.kind === 'add'" @close="finish()" @saved="finish()" />
    <CompanyDialog v-else-if="dialog?.kind === 'edit'" :company="dialog.company" @close="finish()" @saved="finish()" />
    <PaymentDialog v-else-if="dialog?.kind === 'pay'" :expense="dialog.bill.expense" @close="finish()" @saved="finish()" />
    <ReasonDialog
      v-else-if="dialog?.kind === 'cancel'"
      :id="dialog.bill.id"
      name="service-bills.cancel"
      title="Cancel bill"
      text="It no longer counts, and its workers can be billed again for the month."
      action="Cancel bill"
      done="Bill cancelled"
      :request="cancelBill(dialog.bill.id)"
      @close="finish()"
      @saved="finish()"
    />
    <ExpenseHistory
      v-else-if="dialog?.kind === 'details'"
      :expense-id="dialog.bill.expense.id"
      @close="dialog = null"
      @reverse="(payment) => dialog = { kind: 'reverse', payment }"
    />
    <ReversePaymentDialog v-else-if="dialog?.kind === 'reverse'" :payment="dialog.payment" @done="finish()" />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { errorMessage } from '@/api/client'
import { formatMonth, rupees } from '@/api/format'
import type { Payment, ServiceBill, ServiceBillRequest, ServiceCompany } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { unansweredWrites } from '@/composables/useIdempotentWrite'
import { useRefreshExpenses } from '../expenses/api/expensesApi'
import ExpenseHistory from '../expenses/components/ExpenseHistory.vue'
import PaymentDialog from '../expenses/components/PaymentDialog.vue'
import ReasonDialog from '../expenses/components/ReasonDialog.vue'
import ReversePaymentDialog from '../expenses/components/ReversePaymentDialog.vue'
import StatusChip from '../expenses/components/StatusChip.vue'
import { cancelBill, CONFIRM, useBills, useCompanies } from './api/companiesApi'
import { correctionForm, NEW_BILL } from './billForm'
import CompanyDialog from './components/CompanyDialog.vue'

const companies = useCompanies()
const bills = useBills()
const loadError = computed(() => bills.error.value ?? companies.error.value)

const linesOf = ({ lines, fee }: ServiceBill) => [
  ...lines.map(({ employeeName, amount }) => `${employeeName} ${rupees(amount)}`), ...(fee > 0 ? [`fee ${rupees(fee)}`] : []),
].join(', ')

/** A bill that was sent and may or may not be recorded; the form keeps one at a time. */
const findUnanswered = () => unansweredWrites(CONFIRM).map(({ body }) => body as ServiceBillRequest)[0]
const unanswered = ref(findUnanswered())
// An answer that comes after all refreshes the bills
watch(bills.isFetching, () => { unanswered.value = findUnanswered() })

// --- Dialogs, one at a time ---

type Dialog =
  | { kind: 'add' }
  | { kind: 'edit'; company: ServiceCompany }
  | { kind: 'pay' | 'cancel' | 'details'; bill: ServiceBill }
  | { kind: 'reverse'; payment: Payment }

const dialog = ref<Dialog | null>(null)
const refresh = useRefreshExpenses()

/** After a write, or a form closed without an answer: shows fresh figures. */
async function finish() {
  dialog.value = null
  await refresh()
}
</script>
