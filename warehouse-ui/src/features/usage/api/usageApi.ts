import { useQuery } from '@tanstack/vue-query'
import { computed, type Ref } from 'vue'

import { client } from '@/api/client'
import type { UsageRow } from '@/api/types'

export interface UsageQuery {
  /** 'YYYY-MM', both ends included */
  from: string
  to: string
  feedType: string | null
}

export async function getUsage(query: UsageQuery): Promise<UsageRow[]> {
  const { data } = await client.get<UsageRow[]>('/api/operator/usage', {
    params: { from: query.from, to: query.to, ...(query.feedType ? { feedType: query.feedType } : {}) },
  })
  return data
}

export function useUsage(query: Ref<UsageQuery>) {
  return useQuery({
    queryKey: computed(() => ['usage', query.value]),
    queryFn: () => getUsage(query.value),
  })
}
