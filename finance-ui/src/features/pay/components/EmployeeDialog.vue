<template>
  <WriteDialog
    :title="employee ? 'Change employee' : 'Add employee'"
    :action="employee ? 'Save' : 'Add employee'"
    :done="employee ? 'Employee changed' : 'Employee added'"
    :write="write"
    :valid="valid"
    :body="toRequest"
    :request="employee ? changeEmployee(employee.id) : addEmployee"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <v-text-field v-model="name" label="Name" :maxlength="255" variant="outlined" density="compact" />
    <v-text-field v-model="role" label="Role" :maxlength="255" variant="outlined" density="compact" />
    <AmountField v-model="salary" label="Monthly salary" :error="notNegativeError(salary)" />
    <CompanySelect v-if="!employee" v-model="companyId" />
    <v-text-field v-model="whatsapp" label="WhatsApp number" :maxlength="32" variant="outlined" density="compact" />
    <v-text-field v-model="joinedOn" label="First day of work" type="date" max="9999-12-31" variant="outlined" density="compact" />
    <v-text-field
      v-model="leftOn"
      label="Last day of work"
      type="date"
      max="9999-12-31"
      :error-messages="leavesTooSoon ? 'It cannot be before the first day' : []"
      hint="Only for someone who leaves. They can still be paid for the months they worked."
      persistent-hint
      variant="outlined"
      density="compact"
    />
  </WriteDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { parseRupees } from '@/api/format'
import type { Employee, EmployeeRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import AmountField from '../../expenses/components/AmountField.vue'
import { amountText, notNegativeError } from '../../expenses/expenseForm'
import { addEmployee, changeEmployee } from '../api/payApi'
import CompanySelect from './CompanySelect.vue'

/** Without an employee, adds one */
const props = defineProps<{ employee?: Employee }>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite(props.employee ? 'employees.change' : 'employees.add')
write.begin(props.employee?.id)
const known = (write.frozenRequest() as EmployeeRequest | null) ?? props.employee
// Of what the fields show, not of what is loaded while the dialog is open
const version = known?.version ?? null
const name = ref(known?.name ?? '')
const role = ref(known?.role ?? '')
const salary = ref(known ? amountText(known.monthlySalary) : '')
const joinedOn = ref(known?.joinedOn ?? '')
const leftOn = ref(known?.leftOn ?? '')
const whatsapp = ref(known?.whatsappNumber ?? '')
const companyId = ref(known && 'companyId' in known ? known.companyId : null)

const leavesTooSoon = computed(() => joinedOn.value !== '' && leftOn.value !== '' && leftOn.value < joinedOn.value)
const valid = computed(() => name.value.trim() !== '' && salary.value.trim() !== ''
  && notNegativeError(salary.value) === null && !leavesTooSoon.value)

const toRequest = (): EmployeeRequest => ({
  name: name.value.trim(),
  role: role.value.trim() || null,
  monthlySalary: parseRupees(salary.value)!,
  joinedOn: joinedOn.value || null,
  leftOn: leftOn.value || null,
  whatsappNumber: whatsapp.value.trim() || null,
  companyId: companyId.value,
  version,
})
</script>
