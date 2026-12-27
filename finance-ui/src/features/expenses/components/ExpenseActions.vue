<template>
  <v-btn
    v-if="expense.due !== 0"
    :data-test="`pay-${expense.id}`"
    size="small"
    variant="tonal"
    color="primary"
    @click="$emit('choose', 'pay')"
  >
    Pay
  </v-btn>
  <v-btn
    v-if="expense.needsReview && expense.status !== 'CANCELLED'"
    :data-test="`review-${expense.id}`"
    size="small"
    variant="text"
    @click="$emit('choose', 'review')"
  >
    Review
  </v-btn>
  <v-btn v-if="page" :data-test="`open-${expense.id}`" size="small" variant="text" :to="page">Open</v-btn>
  <v-btn
    v-else-if="expense.status !== 'CANCELLED'"
    :data-test="`correct-${expense.id}`"
    size="small"
    variant="text"
    @click="$emit('choose', 'correct')"
  >
    Correct
  </v-btn>
  <v-btn :data-test="`details-${expense.id}`" size="small" variant="text" @click="$emit('choose', 'details')">
    Details
  </v-btn>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import type { Expense } from '@/api/types'
import { madeBy } from '../expenseForm'

const props = defineProps<{ expense: Expense }>()
defineEmits<{ choose: [action: 'pay' | 'review' | 'correct' | 'details'] }>()

const page = computed(() => madeBy(props.expense))
</script>
