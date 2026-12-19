<template>
  <v-dialog v-model="open" max-width="520">
    <v-card>
      <v-card-title class="d-flex align-center">
        <v-icon color="success" class="mr-2">mdi-whatsapp</v-icon>
        WhatsApp order message
      </v-card-title>
      <v-card-text>
        <v-row dense>
          <v-col cols="6">
            <v-text-field v-model="contactPerson" label="Contact person" variant="outlined" density="compact" />
          </v-col>
          <v-col cols="6">
            <v-text-field v-model="location" label="Delivery location" variant="outlined" density="compact" />
          </v-col>
        </v-row>
        <v-btn size="small" variant="tonal" class="mb-4" :loading="action.pending.value" @click="generate">
          Update message
        </v-btn>
        <v-alert v-if="result && result.phoneNumber" type="info" density="compact" variant="tonal" class="mb-4">
          Send this message to: <strong>{{ result.phoneNumber }}</strong>
        </v-alert>
        <v-alert v-else-if="result" type="warning" density="compact" variant="tonal" class="mb-4">
          This supplier has no phone number.
        </v-alert>
        <v-textarea
          :model-value="result?.message ?? ''"
          readonly
          rows="10"
          variant="outlined"
          hide-details
          class="font-monospace"
          bg-color="grey-lighten-4"
        />
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn variant="elevated" :disabled="!result" @click="copy">
          <v-icon start>mdi-content-copy</v-icon>
          Copy
        </v-btn>
        <v-btn v-if="result?.whatsappLink" :href="result.whatsappLink" target="_blank" color="success" variant="flat">
          <v-icon start>mdi-whatsapp</v-icon>
          Open WhatsApp
        </v-btn>
        <v-btn @click="open = false">Close</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'

import type { OrderMessage } from '@/api/types'
import { useApiAction } from '@/composables/useApiAction'
import { useNotifyStore } from '@/stores/useNotifyStore'
import { getOrderMessage } from '../api/ordersApi'

const props = defineProps<{ orderId: string | null }>()
const open = defineModel<boolean>({ required: true })

const notifyStore = useNotifyStore()
const contactPerson = ref('')
const location = ref('')
const result = ref<OrderMessage | null>(null)
const action = useApiAction(getOrderMessage)

async function generate() {
  if (!props.orderId) {
    return
  }
  result.value = (await action.execute(props.orderId, contactPerson.value, location.value)) ?? null
}

watch(open, (isOpen) => {
  if (isOpen) {
    result.value = null
    void generate()
  }
})

async function copy() {
  if (result.value) {
    await navigator.clipboard.writeText(result.value.message)
    notifyStore.notify('Message copied')
  }
}
</script>

<style scoped>
.font-monospace {
  font-family: monospace;
}
</style>
