<template>
  <v-container fluid>
    <PageHeader :title="billId ? 'Correct bill' : 'New bill'"><template #actions /></PageHeader>
    <template v-if="billId">
      <v-progress-linear v-if="bills.isLoading.value" indeterminate color="primary" />
      <v-alert v-if="bills.error.value" type="error" variant="tonal">{{ errorMessage(bills.error.value) }}</v-alert>
      <v-alert v-else-if="bills.data.value && !bill" type="error" variant="tonal">This bill was not found</v-alert>
    </template>
    <BillForm v-if="!billId || bill" :bill="bill" :company-id="company" :month="month" />
  </v-container>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

import { errorMessage } from '@/api/client'
import PageHeader from '@/components/PageHeader.vue'
import { monthFromAddress } from '../pay/payForm'
import { useBills } from './api/companiesApi'
import BillForm from './components/BillForm.vue'

const { params, query } = useRoute()
const billId = typeof params.id === 'string' ? params.id : null
const bills = useBills()
const bill = computed(() => bills.data.value?.find(({ id }) => id === billId))
const company = typeof query.company === 'string' ? query.company : null
const month = monthFromAddress(query.month)
</script>
