<template>
  <v-container fluid>
    <PageHeader :title="`Pay run, ${formatMonth(month)}`"><template #actions /></PageHeader>
    <v-row dense>
      <v-col cols="12" sm="6" md="4"><MonthSelect v-model="month" /></v-col>
    </v-row>
    <v-progress-linear v-if="isLoading" indeterminate color="primary" />
    <v-alert v-if="error" type="error" variant="tonal" class="mb-4">{{ errorMessage(error) }}</v-alert>
    <!-- Each month is its own form: what is typed for one is not for another -->
    <PayRunForm v-if="lines" :key="month" :month="month" :lines="lines" />
  </v-container>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRoute } from 'vue-router'

import { errorMessage } from '@/api/client'
import { formatMonth } from '@/api/format'
import MonthSelect from '@/components/MonthSelect.vue'
import PageHeader from '@/components/PageHeader.vue'
import { usePayMonth } from './api/payApi'
import PayRunForm from './components/PayRunForm.vue'
import { monthFromAddress } from './payForm'

const month = ref(monthFromAddress(useRoute().query.month))
const { data: lines, error, isLoading } = usePayMonth(month)
</script>
