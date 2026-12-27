<template>
  <v-container fluid>
    <v-progress-linear v-if="employees.isFetching.value" indeterminate color="primary" />
    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>
    <template v-if="employee">
      <PageHeader :title="employee.name">
        <template #actions>
          <v-btn data-test="edit" variant="text" size="small" @click="dialog = { kind: 'edit' }">Edit</v-btn>
          <v-btn data-test="arrange" variant="text" size="small" @click="dialog = { kind: 'arrange' }">Change who pays</v-btn>
          <v-btn
            v-if="employee.advanceBalance > 0"
            data-test="write-off"
            variant="text"
            size="small"
            @click="dialog = { kind: 'write-off' }"
          >
            Write off
          </v-btn>
          <v-btn data-test="advance" variant="tonal" color="primary" size="small" @click="dialog = { kind: 'advance' }">
            Give advance
          </v-btn>
        </template>
      </PageHeader>
      <p class="mb-3">
        {{ [employee.role, `${rupees(employee.monthlySalary)} a month`, arrangementText(employee)].filter(Boolean).join(', ') }}
        <span class="d-block text-grey-darken-1">{{ days }}</span>
      </p>

      <v-row>
        <v-col cols="12" md="7">
          <v-card variant="outlined" class="rounded-lg">
            <v-card-title class="text-subtitle-1">Pay</v-card-title>
            <p v-if="payslips.data.value?.length === 0" class="px-4 pb-4 text-grey-darken-1">
              Not paid directly yet. Months paid through a company are on its bills.
            </p>
            <div v-for="slip in payslips.data.value ?? []" :key="slip.id" :data-test="`slip-${slip.id}`" class="px-4 py-2 border-t">
              <div class="d-flex justify-space-between ga-2">
                <span class="font-weight-medium">{{ formatMonth(slip.month) }}</span>
                <span class="text-no-wrap">{{ rupees(sumRupees(slip.base, slip.bonus)) }}</span>
              </div>
              <div class="d-flex justify-space-between ga-2 text-body-2 text-grey-darken-1">
                <span>{{ partsOf(slip) }}</span>
                <StatusChip v-if="slip.expense" :expense="slip.expense" />
                <span v-else>Copied from the farm app{{ slip.coversMonth ? '' : '. Cancelled' }}</span>
              </div>
              <div class="d-flex flex-wrap justify-end">
                <template v-if="slip.coversMonth">
                  <v-btn
                    v-if="slip.expense && slip.expense.due !== 0"
                    :data-test="`pay-${slip.id}`"
                    size="small"
                    variant="tonal"
                    color="primary"
                    @click="dialog = { kind: 'pay', expense: slip.expense }"
                  >
                    Pay
                  </v-btn>
                  <v-btn :data-test="`cancel-${slip.id}`" size="small" variant="text" @click="dialog = { kind: 'cancel', slip }">
                    Cancel
                  </v-btn>
                </template>
                <v-btn v-if="slip.expense" :data-test="`details-${slip.id}`" size="small" variant="text" @click="dialog = { kind: 'details', expense: slip.expense }">
                  Details
                </v-btn>
              </div>
            </div>
          </v-card>
        </v-col>
        <v-col cols="12" md="5">
          <v-card variant="outlined" class="rounded-lg">
            <v-card-title class="text-subtitle-1">Advances, {{ rupees(employee.advanceBalance) }} owed</v-card-title>
            <p v-if="advances.data.value?.length === 0" class="px-4 pb-4 text-grey-darken-1">No advances</p>
            <div v-for="entry in advances.data.value ?? []" :key="entry.id" :data-test="`entry-${entry.id}`" class="px-4 py-2 border-t">
              <div class="d-flex justify-space-between ga-2">
                <span>{{ entry.reversal ? 'Taken back' : ADVANCE_KINDS[entry.kind] }}, {{ formatDay(entry.date) }}</span>
                <span class="text-no-wrap" :class="{ 'text-decoration-line-through': entry.takenBack }">
                  {{ rupees(entry.amount) }}
                </span>
              </div>
              <div class="d-flex justify-space-between align-center ga-2 text-body-2 text-grey-darken-1">
                <span>
                  {{ [entry.method && PAYMENT_METHODS[entry.method], entry.preSwitchover && 'copied from the farm app',
                      entry.reason, entry.createdBy].filter(Boolean).join(', ') }}
                </span>
                <v-btn
                  v-if="entry.kind !== 'RECOVERED' && !entry.takenBack && !entry.reversal"
                  :data-test="`take-back-${entry.id}`"
                  size="small"
                  variant="text"
                  @click="dialog = { kind: 'take-back', entry }"
                >
                  Take back
                </v-btn>
              </div>
            </div>
          </v-card>
        </v-col>
      </v-row>

      <EmployeeDialog v-if="dialog?.kind === 'edit'" :employee="employee" @close="finish()" @saved="finish()" />
      <ArrangementDialog v-else-if="dialog?.kind === 'arrange'" :employee="employee" @close="finish()" @saved="finish()" />
      <AdvanceDialog v-else-if="dialog?.kind === 'advance'" :employee="employee" @close="finish()" @saved="finish()" />
      <WriteOffDialog v-else-if="dialog?.kind === 'write-off'" :employee="employee" @close="finish()" @saved="finish()" />
      <ReasonDialog
        v-else-if="dialog?.kind === 'take-back'"
        :id="dialog.entry.id"
        name="advances.reverse"
        title="Take back"
        :text="`For a typing mistake: ${rupees(Math.abs(dialog.entry.amount))} of ${formatDay(dialog.entry.date)} no longer counts.`"
        action="Take back"
        done="Taken back"
        :request="takeBackAdvance(dialog.entry.id)"
        @close="finish()"
        @saved="finish()"
      />
      <PaymentDialog v-else-if="dialog?.kind === 'pay'" :expense="dialog.expense" @close="finish()" @saved="finish()" />
      <ReasonDialog
        v-else-if="dialog?.kind === 'cancel'"
        :id="dialog.slip.id"
        name="payslips.cancel"
        title="Cancel pay slip"
        :text="`${formatMonth(dialog.slip.month)} can be paid again. ${dialog.slip.expense
          ? 'Its payment is taken back, and the advance it kept back is owed again.'
          : 'Its cost stays among the expenses: correct it there if it is wrong too.'}`"
        action="Cancel pay slip"
        done="Pay slip cancelled"
        :request="cancelPayslip(dialog.slip.id)"
        @close="finish()"
        @saved="finish()"
      />
      <ExpenseHistory
        v-else-if="dialog?.kind === 'details'"
        :expense-id="dialog.expense.id"
        @close="dialog = null"
        @reverse="(payment) => dialog = { kind: 'reverse', payment }"
      />
      <ReversePaymentDialog v-else-if="dialog?.kind === 'reverse'" :payment="dialog.payment" @done="finish()" />
    </template>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'

import { errorMessage } from '@/api/client'
import { formatDay, formatMonth, rupees, sumRupees } from '@/api/format'
import { type Advance, ADVANCE_KINDS, type Expense, type Payment, PAYMENT_METHODS, type Payslip } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { useRefreshExpenses } from '../expenses/api/expensesApi'
import ExpenseHistory from '../expenses/components/ExpenseHistory.vue'
import PaymentDialog from '../expenses/components/PaymentDialog.vue'
import ReasonDialog from '../expenses/components/ReasonDialog.vue'
import ReversePaymentDialog from '../expenses/components/ReversePaymentDialog.vue'
import StatusChip from '../expenses/components/StatusChip.vue'
import { cancelPayslip, takeBackAdvance, useAdvances, useEmployees, usePayslips } from './api/payApi'
import AdvanceDialog from './components/AdvanceDialog.vue'
import ArrangementDialog from './components/ArrangementDialog.vue'
import EmployeeDialog from './components/EmployeeDialog.vue'
import WriteOffDialog from './components/WriteOffDialog.vue'
import { arrangementText } from './payForm'

const id = String(useRoute().params.id)
const employees = useEmployees()
const advances = useAdvances(id)
const payslips = usePayslips(id)

const employee = computed(() => employees.data.value?.find((one) => one.id === id))
const loadError = computed(() => {
  const failure = employees.error.value ?? (employee.value && (advances.error.value ?? payslips.error.value))
  if (failure) {
    return errorMessage(failure)
  }
  return employees.data.value && !employee.value ? 'This employee was not found' : null
})

const days = computed(() => {
  const { joinedOn = null, leftOn = null, whatsappNumber = null } = employee.value ?? {}
  return [
    joinedOn && `First day ${formatDay(joinedOn)}`, leftOn && `Last day ${formatDay(leftOn)}`,
    whatsappNumber && `WhatsApp ${whatsappNumber}`,
  ].filter(Boolean).join(', ')
})

const partsOf = ({ base, bonus, recovered }: Payslip) => [
  `Base ${rupees(base)}`, bonus > 0 && `bonus ${rupees(bonus)}`, recovered > 0 && `${rupees(recovered)} kept back`,
].filter(Boolean).join(', ')

// --- Dialogs, one at a time ---

type Dialog =
  | { kind: 'edit' | 'arrange' | 'advance' | 'write-off' }
  | { kind: 'take-back'; entry: Advance }
  | { kind: 'pay' | 'details'; expense: Expense }
  | { kind: 'cancel'; slip: Payslip }
  | { kind: 'reverse'; payment: Payment }

const dialog = ref<Dialog | null>(null)
const refresh = useRefreshExpenses()

/** After a write, or a form closed without an answer: shows fresh figures. */
async function finish() {
  dialog.value = null
  await refresh()
}
</script>
