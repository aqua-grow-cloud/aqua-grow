<template>
  <v-container fluid>
    <PageHeader title="Suppliers">
      <template #actions>
        <v-btn
          data-test="add-supplier"
          color="primary"
          variant="flat"
          prepend-icon="mdi-plus"
          size="small"
          class="text-capitalize font-weight-bold"
          @click="openCreate"
        >
          Add supplier
        </v-btn>
      </template>
    </PageHeader>

    <UnansweredWrite v-if="unanswered" data-test="unanswered-supplier" @finish="openCreate">
      added the supplier {{ unanswered.name }}
    </UnansweredWrite>

    <v-alert v-if="loadError" type="error" variant="tonal" class="mb-4">{{ loadError }}</v-alert>

    <v-card variant="outlined" class="rounded-lg mt-4">
      <v-progress-linear v-if="isLoading" indeterminate color="primary" />
      <v-table>
        <thead>
          <tr>
            <th>Name</th>
            <th>Phone</th>
            <th>WhatsApp</th>
            <th>Address</th>
            <th>Feed types</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="!isLoading && suppliers.length === 0">
            <td colspan="6" class="text-center text-grey py-6">No suppliers</td>
          </tr>
          <tr v-for="item in suppliers" :key="item.id">
            <td class="font-weight-medium">{{ item.name }}</td>
            <td>{{ item.phone || '-' }}</td>
            <td>{{ item.whatsappNumber || '-' }}</td>
            <td>{{ item.address || '-' }}</td>
            <td>
              <v-chip
                v-for="type in item.feedTypes"
                :key="type"
                size="x-small"
                class="mr-1 mb-1"
                color="primary"
                variant="flat"
              >
                {{ type }}
              </v-chip>
            </td>
            <td class="text-right text-no-wrap">
              <v-btn :data-test="`edit-${item.id}`" icon size="small" variant="text" color="primary" @click="openEdit(item)">
                <v-icon>mdi-pencil</v-icon>
              </v-btn>
              <v-btn
                :data-test="`delete-${item.id}`"
                icon
                size="small"
                variant="text"
                color="error"
                :disabled="deleteAction.pending.value"
                @click="remove(item)"
              >
                <v-icon>mdi-delete</v-icon>
              </v-btn>
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <v-dialog v-model="dialog" max-width="600" :persistent="saving">
      <v-card>
        <v-card-title>{{ editingId ? 'Edit supplier' : 'New supplier' }}</v-card-title>
        <v-card-text>
          <v-alert v-if="locked" type="warning" variant="tonal" density="compact" class="mb-4">
            The warehouse did not answer, so the supplier may have been added. Retry sends the same request and cannot
            add it twice.
          </v-alert>
          <v-row dense>
            <v-col cols="12">
              <v-text-field v-model="form.name" label="Supplier name" :disabled="locked" variant="outlined" density="compact" />
            </v-col>
            <v-col cols="12" sm="6">
              <v-text-field v-model="form.phone" label="Phone" :disabled="locked" variant="outlined" density="compact" />
            </v-col>
            <v-col cols="12" sm="6">
              <v-text-field
                v-model="form.whatsappNumber"
                label="WhatsApp number"
                hint="Include the country code"
                :disabled="locked"
                variant="outlined"
                density="compact"
              />
            </v-col>
            <v-col cols="12" sm="6">
              <v-text-field v-model="form.email" label="Email" :disabled="locked" variant="outlined" density="compact" />
            </v-col>
            <v-col cols="12" sm="6">
              <v-text-field v-model="form.address" label="Address" :disabled="locked" variant="outlined" density="compact" />
            </v-col>
            <v-col cols="12">
              <v-combobox
                v-model="form.feedTypes"
                :items="knownFeedTypes"
                label="Feed types supplied"
                chips
                multiple
                :disabled="locked"
                variant="outlined"
                density="compact"
              />
            </v-col>
            <v-col cols="12">
              <v-textarea
                v-model="form.orderTemplate"
                label="WhatsApp order template"
                rows="4"
                hint="Custom message template for this supplier"
                persistent-hint
                :disabled="locked"
                variant="outlined"
                density="compact"
              />
              <div v-pre class="text-caption text-grey mt-2">
                <strong>Placeholders:</strong>
                {{supplierName}}, {{feedType}}, {{quantity}}, {{contactPerson}}, {{location}}, {{phone}}, {{date}}
              </div>
            </v-col>
          </v-row>
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn data-test="dismiss-supplier" variant="text" :disabled="saving" @click="dialog = false">Cancel</v-btn>
          <v-btn
            data-test="save-supplier"
            color="primary"
            variant="flat"
            :loading="saving"
            :disabled="saving || (!locked && !form.name.trim())"
            @click="save"
          >
            {{ locked ? 'Retry' : 'Save' }}
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import type { Supplier, SupplierRequest } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import UnansweredWrite from '@/components/UnansweredWrite.vue'
import { useApiAction } from '@/composables/useApiAction'
import { unansweredWrites, useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { useStock } from '@/features/stock/api/stockApi'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { createSupplier, deleteSupplier, updateSupplier, useRefreshSuppliers, useSuppliers } from './api/suppliersApi'

const notifyStore = useNotifyStore()

const { data, isLoading, error } = useSuppliers()
const { data: stock } = useStock()
const refresh = useRefreshSuppliers()
const suppliers = computed(() => data.value ?? [])
const loadError = computed(() => (error.value ? errorMessage(error.value) : null))
const knownFeedTypes = computed(() => (stock.value ?? []).map((item) => item.feedType))

const dialog = ref(false)
const editingId = ref<string | null>(null)
const form = ref({
  name: '', phone: '', whatsappNumber: '', email: '', address: '', externalId: null as string | null,
  feedTypes: [] as string[], orderTemplate: '',
})

// Adding takes an Idempotency-Key, made when the dialog opens; editing states the whole supplier and takes none
const createWrite = useIdempotentWrite('suppliers.create')
const updateAction = useApiAction(updateSupplier, { successMessage: 'Supplier saved' })
const deleteAction = useApiAction(deleteSupplier, { successMessage: 'Supplier deleted' })
const saving = computed(() => createWrite.pending.value || updateAction.pending.value)
const locked = computed(() => editingId.value === null && createWrite.frozen.value)
/** A new supplier that may have been added; its dialog says so itself while it is open. */
const unanswered = computed(() => (dialog.value
  ? undefined
  : unansweredWrites('suppliers.create')[0]?.body as SupplierRequest | undefined))

function blankToNull(value: string): string | null {
  return value.trim() ? value.trim() : null
}

function request(): SupplierRequest {
  return {
    name: form.value.name.trim(),
    phone: blankToNull(form.value.phone),
    whatsappNumber: blankToNull(form.value.whatsappNumber),
    email: blankToNull(form.value.email),
    address: blankToNull(form.value.address),
    externalId: form.value.externalId,
    feedTypes: form.value.feedTypes.map((type) => type.trim()).filter(Boolean),
    orderTemplate: blankToNull(form.value.orderTemplate),
  }
}

function openCreate() {
  editingId.value = null
  createWrite.begin('new-supplier')
  // A supplier that may have been added comes back as it was sent, to retry
  const frozen = createWrite.frozenRequest() as SupplierRequest | null
  form.value = frozen
    ? {
        name: frozen.name,
        phone: frozen.phone ?? '',
        whatsappNumber: frozen.whatsappNumber ?? '',
        email: frozen.email ?? '',
        address: frozen.address ?? '',
        externalId: frozen.externalId,
        feedTypes: [...frozen.feedTypes],
        orderTemplate: frozen.orderTemplate ?? '',
      }
    : {
        name: '', phone: '', whatsappNumber: '', email: '', address: '', externalId: null, feedTypes: [],
        orderTemplate: '',
      }
  dialog.value = true
}

function openEdit(item: Supplier) {
  editingId.value = item.id
  form.value = {
    name: item.name,
    phone: item.phone ?? '',
    whatsappNumber: item.whatsappNumber ?? '',
    email: item.email ?? '',
    address: item.address ?? '',
    externalId: item.externalId,
    feedTypes: [...item.feedTypes],
    orderTemplate: item.orderTemplate ?? '',
  }
  dialog.value = true
}

async function save() {
  if (editingId.value) {
    if (await updateAction.execute(editingId.value, request())) {
      dialog.value = false
      await refresh()
    }
    return
  }
  try {
    if (await createWrite.send(request(), createSupplier)) {
      notifyStore.notify('Supplier added')
      dialog.value = false
      await refresh()
    }
  } catch (failure) {
    notifyStore.notify(errorMessage(failure), 'error')
  }
}

async function remove(item: Supplier) {
  if (deleteAction.pending.value || !confirm(`Delete ${item.name}?`)) {
    return
  }
  await deleteAction.execute(item.id)
  await refresh()
}
</script>
