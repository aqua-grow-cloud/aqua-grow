<template>
  <WriteDialog
    :title="company ? 'Change service company' : 'Add service company'"
    :action="company ? 'Save' : 'Add company'"
    :done="company ? 'Company changed' : 'Company added'"
    :write="write"
    :valid="name.trim() !== ''"
    :body="() => ({ name: name.trim(), phone: phone.trim() || null })"
    :request="company ? changeCompany(company.id) : addCompany"
    @close="$emit('close')"
    @saved="$emit('saved')"
  >
    <v-text-field v-model="name" label="Name" :maxlength="255" variant="outlined" density="compact" />
    <v-text-field v-model="phone" label="Phone" :maxlength="32" variant="outlined" density="compact" />
  </WriteDialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'

import type { ServiceCompany, ServiceCompanyRequest } from '@/api/types'
import WriteDialog from '@/components/WriteDialog.vue'
import { useIdempotentWrite } from '@/composables/useIdempotentWrite'
import { addCompany, changeCompany } from '../api/companiesApi'

/** Without a company, adds one */
const props = defineProps<{ company?: ServiceCompany }>()
defineEmits<{ close: []; saved: [] }>()

const write = useIdempotentWrite(props.company ? 'service-companies.change' : 'service-companies.add')
write.begin(props.company?.id)
const known = (write.frozenRequest() as ServiceCompanyRequest | null) ?? props.company
const name = ref(known?.name ?? '')
const phone = ref(known?.phone ?? '')
</script>
