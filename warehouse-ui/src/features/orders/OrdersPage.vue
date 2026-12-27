<template>
  <v-container fluid>
    <PageHeader title="Feed orders">
      <template #actions>
        <v-btn
          variant="outlined"
          color="secondary"
          prepend-icon="mdi-export"
          size="small"
          class="mr-2"
          @click="exportUnpaidSummary"
        >
          Send unpaid summary
        </v-btn>
        <v-btn
          data-test="place-order"
          color="primary"
          variant="flat"
          prepend-icon="mdi-plus"
          size="small"
          class="text-capitalize font-weight-bold"
          @click="openCreate"
        >
          Place order
        </v-btn>
      </template>
    </PageHeader>

    <UnansweredWrite v-if="unansweredOrder" data-test="unanswered-order" @finish="openCreate">
      ordered {{ formatKg(unansweredOrder.quantity) }} kg of {{ unansweredOrder.feedType }}
    </UnansweredWrite>
    <UnansweredWrite
      v-for="id in unansweredReceipts"
      :key="id"
      :data-test="`unanswered-receipt-${id}`"
      @finish="receive(id)"
    >
      marked {{ describe(id) }} as received
    </UnansweredWrite>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg mt-4">
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table density="comfortable">
        <thead>
          <tr>
            <th>Order date</th>
            <th>Confirmed</th>
            <th>Received</th>
            <th>Feed type</th>
            <th class="text-right">kg</th>
            <th class="text-right">Price per kg</th>
            <th>Supplier</th>
            <th>Status</th>
            <th>Payment</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!isLoading && orders.length === 0">
            <td colspan="10" class="text-center text-grey py-6">No orders</td>
          </tr>
          <tr v-for="item in orders" :key="item.id">
            <td class="text-no-wrap">{{ formatDateTime(item.orderDate) }}</td>
            <td class="text-no-wrap">{{ formatDateTime(item.confirmationDate) }}</td>
            <td class="text-no-wrap">{{ formatDateTime(item.receivedDate) }}</td>
            <td>{{ item.feedType }}</td>
            <td class="text-right">{{ formatKg(item.quantity) }}</td>
            <td class="text-right">{{ formatMoney(item.pricePerKg) }}</td>
            <td>{{ supplierName(item.supplierId) }}</td>
            <td><v-chip :color="statusColor(item.status)" size="small" label>{{ sentenceCase(item.status) }}</v-chip></td>
            <td style="min-width: 130px">
              <v-select
                :model-value="item.paymentStatus"
                :items="PAYMENT_OPTIONS"
                density="compact"
                variant="plain"
                hide-details
                :disabled="!isAdmin || paymentAction.pending.value"
                @update:model-value="(status: PaymentStatus) => setPayment(item, status)"
              >
                <template #selection="{ item: selected }">
                  <span :class="`text-caption font-weight-bold text-${paymentColor(selected.value)}`">
                    {{ sentenceCase(selected.value) }}
                  </span>
                </template>
              </v-select>
            </td>
            <td :data-test="`actions-${item.id}`" class="text-right text-no-wrap">
              <span v-if="item.status === 'RECEIVED' || item.status === 'CANCELLED'" class="text-grey">None</span>
              <template v-if="item.status === 'PENDING'">
                <v-btn icon size="small" variant="text" color="success" title="WhatsApp message" @click="showMessage(item)">
                  <v-icon>mdi-whatsapp</v-icon>
                </v-btn>
                <v-btn
                  :data-test="`confirm-${item.id}`"
                  icon
                  size="small"
                  variant="text"
                  color="primary"
                  title="Confirm order"
                  :disabled="confirmAction.pending.value"
                  @click="confirmOrder(item)"
                >
                  <v-icon>mdi-check-circle-outline</v-icon>
                </v-btn>
              </template>
              <v-btn
                v-if="isAdmin && item.status === 'CONFIRMED'"
                :data-test="`receive-${item.id}`"
                icon
                size="small"
                variant="text"
                color="indigo"
                title="Mark received (adds to stock)"
                :loading="receiving.has(item.id)"
                :disabled="receiving.has(item.id)"
                @click="receive(item.id)"
              >
                <v-icon>mdi-package-variant-closed</v-icon>
              </v-btn>
              <v-btn
                v-if="item.status === 'PENDING' || item.status === 'CONFIRMED'"
                :data-test="`cancel-${item.id}`"
                icon
                size="small"
                variant="text"
                color="error"
                title="Cancel order"
                :disabled="cancelAction.pending.value"
                @click="cancel(item)"
              >
                <v-icon>mdi-close</v-icon>
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <!-- Placing an order takes an Idempotency-Key, made when the dialog opens -->
    <v-dialog v-model="createDialog" max-width="500" :persistent="createWrite.pending.value">
      <v-card>
        <v-card-title>Place order</v-card-title>
        <v-card-text>
          <v-alert v-if="createWrite.frozen.value" type="warning" variant="tonal" density="compact" class="mb-4">
            The warehouse did not answer, so the order may have been placed. Retry sends the same request and cannot
            place it twice.
          </v-alert>
          <v-select
            v-model="form.supplierId"
            :items="suppliers"
            item-title="name"
            item-value="id"
            label="Supplier"
            :disabled="createWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
          <v-combobox
            v-model="form.feedType"
            :items="feedTypes"
            label="Feed type"
            :disabled="createWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
          <v-text-field
            v-model="form.quantity"
            label="Quantity (kg)"
            type="number"
            min="0"
            :disabled="createWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
          <v-text-field
            v-model="form.pricePerKg"
            label="Price per kg"
            type="number"
            min="0"
            :disabled="createWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
          <v-textarea
            v-model="form.notes"
            label="Notes"
            rows="2"
            :disabled="createWrite.frozen.value"
            variant="outlined"
            density="compact"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn data-test="dismiss-order" variant="text" :disabled="createWrite.pending.value" @click="createDialog = false">
            Cancel
          </v-btn>
          <v-btn
            data-test="confirm-order"
            color="primary"
            variant="flat"
            :loading="createWrite.pending.value"
            :disabled="createWrite.pending.value || (!createWrite.frozen.value && !canCreate)"
            @click="submitOrder"
          >
            {{ createWrite.frozen.value ? 'Retry' : 'Place order' }}
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <OrderMessageDialog v-model="messageDialog" :order-id="messageOrderId" />
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { formatDateTime, formatKg, formatMoney, parseNumber, sentenceCase } from '@/api/format'
import type { PaymentStatus, PurchaseOrder, PurchaseOrderRequest } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import UnansweredWrite from '@/components/UnansweredWrite.vue'
import { useApiAction } from '@/composables/useApiAction'
import { unansweredWrites, useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { useStock } from '@/features/stock/api/stockApi'
import { useSuppliers } from '@/features/suppliers/api/suppliersApi'
import { keycloak } from '@/plugins/keycloak'
import { hasWarehouseAdmin } from '@/plugins/roles'
import { useNotifyStore } from '@/stores/useNotifyStore'
import {
  cancelOrder,
  confirmOrder as confirmOrderRequest,
  createOrder,
  receiveOrder,
  updatePayment,
  useOrders,
  useRefreshOrders,
} from './api/ordersApi'
import OrderMessageDialog from './components/OrderMessageDialog.vue'

const PAYMENT_OPTIONS = (['UNPAID', 'PAID', 'PARTIAL'] as PaymentStatus[])
  .map((status) => ({ title: sentenceCase(status), value: status }))

const notifyStore = useNotifyStore()
// Receiving a delivery and recording payment are not ordering
const isAdmin = hasWarehouseAdmin(keycloak.tokenParsed)

const { data: orderData, isLoading, error } = useOrders()
const { data: supplierData } = useSuppliers()
const { data: stock } = useStock()
const refresh = useRefreshOrders()

const orders = computed(() => [...(orderData.value ?? [])]
  .sort((a, b) => b.orderDate.localeCompare(a.orderDate)))
const suppliers = computed(() => supplierData.value ?? [])
const loadError = computed(() => (error.value ? errorMessage(error.value) : null))

const feedTypes = computed(() => [...new Set([
  ...(stock.value ?? []).map((item) => item.feedType),
  ...suppliers.value.flatMap((supplier) => supplier.feedTypes),
])])

function supplierName(id: string): string {
  return suppliers.value.find((supplier) => supplier.id === id)?.name ?? id
}

function statusColor(status: string): string {
  switch (status) {
    case 'PENDING': return 'warning'
    case 'CONFIRMED': return 'info'
    case 'RECEIVED': return 'success'
    case 'CANCELLED': return 'error'
    default: return 'grey'
  }
}

function paymentColor(status: string): string {
  switch (status) {
    case 'UNPAID': return 'error'
    case 'PAID': return 'success'
    case 'PARTIAL': return 'warning'
    default: return 'grey'
  }
}

// --- Place order ---

const createDialog = ref(false)
const createWrite = useIdempotentWrite('orders.create')
const form = ref({
  supplierId: null as string | null,
  feedType: null as string | null,
  quantity: '' as string | number,
  pricePerKg: '' as string | number,
  notes: '',
})
const canCreate = computed(() => Boolean(form.value.supplierId) && Boolean(form.value.feedType?.trim())
  && (parseNumber(form.value.quantity) ?? 0) > 0 && (parseNumber(form.value.pricePerKg) ?? -1) >= 0)
/** An order that may have been placed; its dialog says so itself while it is open. */
const unansweredOrder = computed(() => (createDialog.value
  ? undefined
  : unansweredWrites('orders.create')[0]?.body as PurchaseOrderRequest | undefined))

function openCreate() {
  createWrite.begin('new-order')
  // An order that may have been placed comes back as it was sent, to retry
  const frozen = createWrite.frozenRequest() as PurchaseOrderRequest | null
  form.value = frozen
    ? {
        supplierId: frozen.supplierId,
        feedType: frozen.feedType,
        quantity: frozen.quantity,
        pricePerKg: frozen.pricePerKg,
        notes: frozen.notes ?? '',
      }
    : {
        supplierId: suppliers.value.length === 1 ? suppliers.value[0]!.id : null,
        feedType: null,
        quantity: '',
        pricePerKg: '',
        notes: '',
      }
  createDialog.value = true
}

async function submitOrder() {
  const quantity = parseNumber(form.value.quantity)
  const pricePerKg = parseNumber(form.value.pricePerKg)
  if (!createWrite.frozen.value && (!form.value.supplierId || !form.value.feedType || quantity === null
    || pricePerKg === null)) {
    return
  }
  try {
    const result = await createWrite.send({
      supplierId: form.value.supplierId,
      feedType: form.value.feedType?.trim(),
      quantity,
      pricePerKg,
      notes: form.value.notes.trim() || null,
    }, createOrder)
    if (result) {
      notifyStore.notify('Order placed')
      createDialog.value = false
      await refresh()
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  }
}

// --- Order steps ---

const confirmAction = useApiAction(confirmOrderRequest, { successMessage: 'Order confirmed' })
const cancelAction = useApiAction(cancelOrder, { successMessage: 'Order cancelled' })
const paymentAction = useApiAction(updatePayment, { successMessage: 'Payment status saved' })

async function confirmOrder(item: PurchaseOrder) {
  if (confirmAction.pending.value || !confirm('Confirm that the supplier has accepted this order?')) {
    return
  }
  if (await confirmAction.execute(item.id)) {
    await refresh()
  }
}

async function cancel(item: PurchaseOrder) {
  if (cancelAction.pending.value || !confirm('Cancel this order? It stays in the list as cancelled.')) {
    return
  }
  if (await cancelAction.execute(item.id)) {
    await refresh()
  }
}

async function setPayment(item: PurchaseOrder, status: PaymentStatus) {
  if (await paymentAction.execute(item.id, status)) {
    await refresh()
  }
}

/**
 * Receiving adds the delivery to stock, so it takes an Idempotency-Key. Each order has its own persisted write:
 * a retry after no answer, also after leaving the screen or reloading, repeats its key and cannot add the delivery
 * twice; receiving one order does not wait for another.
 */
const receiveWrites = new Map<string, ReturnType<typeof useIdempotentWrite>>()
const receiving = ref(new Set<string>())

function receiveWrite(orderId: string) {
  let write = receiveWrites.get(orderId)
  if (!write) {
    write = useIdempotentWrite('orders.receive')
    receiveWrites.set(orderId, write)
  }
  return write
}

/** Orders whose receipt may have been recorded. Their status does not tell: it can be older than the receipt. */
const unansweredReceipts = computed(() => {
  const out = receiving.value
  return unansweredWrites('orders.receive').map((write) => write.scope).filter((id) => !out.has(id))
})

function describe(orderId: string): string {
  const item = orders.value.find((candidate) => candidate.id === orderId)
  return item ? `the order of ${formatKg(item.quantity)} kg of ${item.feedType}` : 'an order'
}

async function receive(orderId: string) {
  if (receiving.value.has(orderId) || !confirm('Mark this order as received? Its feed is added to stock.')) {
    return
  }
  const write = receiveWrite(orderId)
  write.begin(orderId)
  receiving.value = new Set(receiving.value).add(orderId)
  try {
    // No body: the order's id is in the path
    if (await write.send(null, (key) => receiveOrder(key, orderId))) {
      notifyStore.notify('Order received; stock updated')
      await refresh()
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  } finally {
    const next = new Set(receiving.value)
    next.delete(orderId)
    receiving.value = next
  }
}

// --- WhatsApp ---

const messageDialog = ref(false)
const messageOrderId = ref<string | null>(null)

function showMessage(item: PurchaseOrder) {
  messageOrderId.value = item.id
  messageDialog.value = true
}

function exportUnpaidSummary() {
  const unpaid = new Map<string, PurchaseOrder[]>()
  for (const item of orders.value) {
    if (item.paymentStatus !== 'PAID' && item.status !== 'CANCELLED') {
      unpaid.set(item.supplierId, [...(unpaid.get(item.supplierId) ?? []), item])
    }
  }
  if (unpaid.size === 0) {
    notifyStore.notify('No unpaid orders')
    return
  }
  for (const [supplierId, supplierOrders] of unpaid) {
    const supplier = suppliers.value.find((candidate) => candidate.id === supplierId)
    const phone = supplier?.whatsappNumber || supplier?.phone
    const name = supplierName(supplierId)
    if (!phone) {
      notifyStore.notify(`${name} has no phone number`, 'error')
      continue
    }
    const lines = supplierOrders.map((o) => `- ${o.feedType}: ${formatKg(o.quantity)} kg (${formatDateTime(o.orderDate)})`)
    const totalKg = supplierOrders.reduce((total, o) => total + o.quantity, 0)
    const summary = `*Unpaid Orders Summary - ${name}*\n\n${lines.join('\n')}\n\n*Total Pending:* ${formatKg(totalKg)} kg`
    if (confirm(`Send unpaid summary to ${name} (${phone})?`)) {
      const number = phone.replace(/\+/g, '').replace(/\s/g, '')
      window.open(`https://web.whatsapp.com/send?phone=${number}&text=${encodeURIComponent(summary)}`, '_blank')
    }
  }
}
</script>
