<template>
  <WriteDialog
    title="Change who pays"
    action="Save"
    done="Saved"
    :write="write"
    :valid="true"
    :body="() => ({ fromMonth, companyId })"
    :request="arrangePay(employee.id)"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <p class="text-body-2 text-grey-darken-1 mb-4">
      {{ employee.name }}: {{ arrangementText(employee) }}. Months before the one you choose stay as they are.
    </p>
    <CompanySelect v-model="companyId" />
    <MonthSelect v-model="fromMonth" label="From" :ahead="12" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import { today } from '@/api/format'
import type { ArrangementRequest, Employee } from '@/api/types'
import MonthSelect from '@/components/MonthSelect.vue'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { arrangePay } from '../api/payApi'
import { arrangementText } from '../payForm'
import CompanySelect from './CompanySelect.vue'

const props = defineProps<{ employee: Employee }>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite('employees.arrange')
write.begin(props.employee.id)
const unanswered = write.frozenRequest() as ArrangementRequest | null
const last = props.employee.arrangements[props.employee.arrangements.length - 1]
const fromMonth = ref(unanswered?.fromMonth ?? today().slice(0, 7))
const companyId = ref(unanswered ? unanswered.companyId : last?.companyId ?? null)
</script>
