<template>
  <v-container fluid>
    <v-progress-linear v-if="isFetching" indeterminate color="primary" />
    <v-alert v-if="error" type="error" variant="tonal" class="mb-4">{{ errorMessage(error) }}</v-alert>
    <template v-if="lease">
      <PageHeader :title="`${lease.owner}, ${pondNames(lease)}`">
        <template #actions>
          <v-btn
            v-if="lease.status !== 'ENDED'"
            data-test="end-early"
            variant="text"
            size="small"
            @click="dialog = { kind: 'end' }"
          >
            End early
          </v-btn>
          <v-btn data-test="renew" variant="tonal" color="primary" size="small" :to="renewalForm(lease.id)">Renew</v-btn>
        </template>
      </PageHeader>
      <p class="mb-3">
        <LeaseStatusChip :lease="lease" class="mr-2" />
        {{ formatDay(lease.start) }} to {{ formatDay(lease.end) }}, {{ lease.acres }} acres<template
          v-if="lease.ratePerAcre !== null"
        > at {{ rupees(lease.ratePerAcre) }} an acre yearly</template>
        <span v-if="lease.endReason" class="d-block text-grey-darken-1">Ended early{{ lease.endedBy ? ` by ${lease.endedBy}` : '' }}: {{ lease.endReason }}</span>
      </p>

      <v-row dense class="mb-2">
        <v-col v-for="card in cards" :key="card.label" cols="6" md="3">
          <v-card :data-test="`card-${card.label}`" variant="flat" class="rounded-lg pa-3 fill-height">
            <div class="text-caption text-grey-darken-1">{{ card.label }}</div>
            <div class="text-h6">{{ rupees(card.value) }}</div>
          </v-card>
        </v-col>
      </v-row>

      <v-card variant="outlined" class="rounded-lg">
        <template v-if="smAndDown">
          <div v-for="item in lease.instalments" :key="item.id" :data-test="`row-${item.id}`" class="pa-3 border-b">
            <div class="d-flex justify-space-between ga-2 font-weight-medium">
              <span>{{ formatDay(item.expense.date) }}</span>
              <span class="text-no-wrap">{{ rupees(item.expense.amount) }}</span>
            </div>
            <div class="d-flex justify-space-between align-start ga-2 text-body-2 text-grey-darken-1">
              <span>{{ item.expense.batchName ?? 'Whole farm' }}, {{ rupees(item.expense.settled) }} paid</span>
              <StatusChip :expense="item.expense" />
            </div>
            <div class="d-flex flex-wrap justify-end">
              <InstalmentActions :instalment="item" @choose="(kind) => dialog = { kind, instalment: item }" />
            </div>
            <div v-if="isOutside(item)" class="text-caption text-warning-darken-2">Outside the lease's dates</div>
          </div>
        </template>
        <v-table v-else density="comfortable">
          <thead>
            <tr>
              <th>Due on</th>
              <th>Belongs to</th>
              <th class="text-right">Amount</th>
              <th class="text-right">Paid</th>
              <th>Status</th>
              <th class="text-right">Actions</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in lease.instalments" :key="item.id" :data-test="`row-${item.id}`">
              <td class="text-no-wrap">
                {{ formatDay(item.expense.date) }}
                <span v-if="isOutside(item)" class="d-block text-caption text-warning-darken-2">
                  Outside the lease's dates
                </span>
              </td>
              <td>{{ item.expense.batchName ?? 'Whole farm' }}</td>
              <td class="text-right text-no-wrap">{{ rupees(item.expense.amount) }}</td>
              <td class="text-right text-no-wrap">{{ rupees(item.expense.settled) }}</td>
              <td><StatusChip :expense="item.expense" /></td>
              <td class="text-right text-no-wrap">
                <InstalmentActions :instalment="item" @choose="(kind) => dialog = { kind, instalment: item }" />
              </td>
            </tr>
          </tbody>
        </v-table>
      </v-card>

      <EndLeaseDialog v-if="dialog?.kind === 'end'" :lease="lease" @close="finish()" @saved="finish()" />
      <PaymentDialog
        v-else-if="dialog?.kind === 'pay'"
        :expense="dialog.instalment.expense"
        @close="finish()"
        @saved="finish()"
      />
      <CorrectInstalmentDialog
        v-else-if="dialog?.kind === 'correct'"
        :instalment="dialog.instalment"
        @close="finish()"
        @saved="finish()"
      />
      <ExpenseHistory
        v-else-if="dialog?.kind === 'details'"
        :expense-id="dialog.instalment.expense.id"
        @close="dialog = null"
        @reverse="(payment) => dialog = { kind: 'reverse', payment }"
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
        @saved="finish()"
      />
    </template>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useDisplay } from 'vuetify'

import { errorMessage } from '@/api/client'
import { formatDay, rupees } from '@/api/format'
import type { Instalment, Payment } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import { reversePayment, useRefreshExpenses } from '../expenses/api/expensesApi'
import ExpenseHistory from '../expenses/components/ExpenseHistory.vue'
import PaymentDialog from '../expenses/components/PaymentDialog.vue'
import ReasonDialog from '../expenses/components/ReasonDialog.vue'
import StatusChip from '../expenses/components/StatusChip.vue'
import { useLease } from './api/leasesApi'
import CorrectInstalmentDialog from './components/CorrectInstalmentDialog.vue'
import EndLeaseDialog from './components/EndLeaseDialog.vue'
import InstalmentActions from './components/InstalmentActions.vue'
import LeaseStatusChip from './components/LeaseStatusChip.vue'
import { pondNames, renewalForm } from './leaseForm'

/** Too narrow for the table */
const { smAndDown } = useDisplay()

const { data: lease, error, isFetching } = useLease(String(useRoute().params.id))

const cards = computed(() => {
  const { total = 0, settled = 0, due = 0, instalments = [] } = lease.value ?? {}
  const upcoming = instalments.filter(({ expense }) => expense.status === 'UPCOMING')
    .reduce((sum, { expense }) => sum + Math.round(expense.due * 100), 0) / 100
  return [
    { label: 'Total', value: total },
    { label: 'Paid', value: settled },
    { label: 'Due', value: Math.round((due - upcoming) * 100) / 100 },
    { label: 'Upcoming', value: upcoming },
  ]
})

/** Often a mistyped year, which would hide what is owed in the upcoming amount. */
const isOutside = ({ expense }: Instalment) => lease.value !== undefined && expense.status !== 'CANCELLED'
  && (expense.date < lease.value.start || expense.date > lease.value.end)

// --- Dialogs, one at a time ---

type Dialog =
  | { kind: 'end' }
  | { kind: 'pay' | 'correct' | 'details'; instalment: Instalment }
  | { kind: 'reverse'; payment: Payment }

const dialog = ref<Dialog | null>(null)
const refresh = useRefreshExpenses()

/** After a write, or a form closed without an answer: shows fresh figures. */
async function finish() {
  dialog.value = null
  await refresh()
}
</script>
