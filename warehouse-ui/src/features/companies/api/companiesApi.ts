import { useQuery, useQueryClient } from '@tanstack/vue-query'

import { client } from '@/api/client'
import type { Company, EnrolCompanyRequest } from '@/api/types'

const BASE = '/api/operator/companies'

// The warehouse takes no Idempotency-Key for these. Switching on and suspending set a status, so a repeat leaves
// it as it is; a repeated enrolment is refused as already enrolled. The screen sends each once per click.

export async function listCompanies(): Promise<Company[]> {
  const { data } = await client.get<Company[]>(BASE)
  return data
}

export async function enrolCompany(request: EnrolCompanyRequest): Promise<Company> {
  const { data } = await client.post<Company>(BASE, request)
  return data
}

export async function approveCompany(companyId: string): Promise<Company> {
  const { data } = await client.post<Company>(`${BASE}/${encodeURIComponent(companyId)}/approve`)
  return data
}

export async function rejectCompany(companyId: string): Promise<Company> {
  const { data } = await client.post<Company>(`${BASE}/${encodeURIComponent(companyId)}/reject`)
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
