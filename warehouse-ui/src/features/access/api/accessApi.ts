import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { computed, type MaybeRef, unref } from 'vue'

import { client } from '@/api/client'
import type { Access, AccessApproval, AccessStatus } from '@/api/types'

const BASE = '/api/operator/access-requests'

// Approve, reject and revoke take no Idempotency-Key: a stored answer would keep tokens around, and a repeat is
// refused as no longer pending or approved. The screen sends each once by disabling its button while pending.

export async function listAccess(status: AccessStatus | null): Promise<Access[]> {
  const { data } = await client.get<Access[]>(BASE, { params: status ? { status } : {} })
  return data
}

export async function approveAccess(id: string, approval: AccessApproval): Promise<Access> {
  const { data } = await client.post<Access>(`${BASE}/${encodeURIComponent(id)}/approve`, approval)
  return data
}

export async function rejectAccess(id: string): Promise<Access> {
  const { data } = await client.post<Access>(`${BASE}/${encodeURIComponent(id)}/reject`)
  return data
}

export async function revokeAccess(id: string): Promise<Access> {
  const { data } = await client.post<Access>(`${BASE}/${encodeURIComponent(id)}/revoke`)
  return data
}

export const accessKeys = { all: ['access'] as const }

export function useAccessList(status: MaybeRef<AccessStatus | null>) {
  return useQuery({
    queryKey: computed(() => [...accessKeys.all, unref(status)]),
    queryFn: () => listAccess(unref(status)),
  })
}

export function useRefreshAccess() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: accessKeys.all })
}
