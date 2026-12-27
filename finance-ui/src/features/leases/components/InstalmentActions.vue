<template>
  <template v-if="instalment.expense.status !== 'CANCELLED'">
    <v-btn
      v-if="instalment.expense.due !== 0"
      :data-test="`pay-${instalment.id}`"
      size="small"
      variant="tonal"
      color="primary"
      @click="$emit('choose', 'pay')"
    >
      Record payment
    </v-btn>
    <v-btn :data-test="`correct-${instalment.id}`" size="small" variant="text" @click="$emit('choose', 'correct')">
      Correct
    </v-btn>
  </template>
  <v-btn :data-test="`details-${instalment.id}`" size="small" variant="text" @click="$emit('choose', 'details')">
    Details
  </v-btn>
</template>

<script setup lang="ts">
import type { Instalment } from '@/api/types'

defineProps<{ instalment: Instalment }>()
defineEmits<{ choose: [action: 'pay' | 'correct' | 'details'] }>()
</script>
