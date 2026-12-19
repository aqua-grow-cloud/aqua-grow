import { useQuery, useQueryClient } from '@tanstack/vue-query'

import { client } from '@/api/client'
import type { Company, EnrolCompanyRequest } from '@/api/types'

const BASE = '/api/operator/companies'

// Enrolling, switching on and suspending state the company's new status, so a repeat changes nothing: the
// warehouse takes no Idempotency-Key for them.

export async function listCompanies(): Promise<Company[]> {
  const { data } = await client.get<Company[]>(BASE)
  return data
}

export async function enrolCompany(request: EnrolCompanyRequest): Promise<Company> {
  const { data } = await client.post<Company>(BASE, request)
  return data
}

export async function switchOnCompany(companyId: string): Promise<Company> {
  const { data } = await client.post<Company>(`${BASE}/${encodeURIComponent(companyId)}/switch-on`)
  return data
}

export async function suspendCompany(companyId: string): Promise<Company> {
  const { data } = await client.post<Company>(`${BASE}/${encodeURIComponent(companyId)}/suspend`)
  return data
}

export const companyKeys = { all: ['companies'] as const }

export function useCompanies() {
  return useQuery({ queryKey: companyKeys.all, queryFn: listCompanies })
}

export function useRefreshCompanies() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: companyKeys.all })
}
