import { useQuery } from '@tanstack/vue-query'
import { type MaybeRef } from 'vue'

import { client } from '@/api/client'
import type { AccessChange, AccessChangeApproval } from '@/api/types'
import { accessKeys } from './accessApi'

const BASE = '/api/operator/access-changes'

// Like the decisions on requests, these take no Idempotency-Key: a repeat is refused as no longer waiting.

export async function approveChange(id: string, approval: AccessChangeApproval): Promise<AccessChange> {
  const { data } = await client.post<AccessChange>(`${BASE}/${encodeURIComponent(id)}/approve`, approval)
  return data
}

export async function declineChange(id: string): Promise<AccessChange> {
  const { data } = await client.post<AccessChange>(`${BASE}/${encodeURIComponent(id)}/decline`)
  return data
}

/** The changes waiting for a decision, refreshed together with the requests. */
export function useAccessChanges(enabled: MaybeRef<boolean>) {
  return useQuery({
    queryKey: [...accessKeys.all, 'changes'],
    queryFn: async () => {
      const { data } = await client.get<AccessChange[]>(BASE, { params: { status: 'PENDING' } })
      return data
    },
    enabled,
  })
}
