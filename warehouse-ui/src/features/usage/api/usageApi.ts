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

/** Sends nothing while {@code enabled} is false, such as for a range the warehouse would refuse. */
export function useUsage(query: Ref<UsageQuery>, enabled: Ref<boolean>) {
  return useQuery({
    queryKey: computed(() => ['usage', query.value]),
    queryFn: () => getUsage(query.value),
    enabled,
  })
}
