import { useQuery } from '@tanstack/vue-query'

import { farmClient } from './client'
import type { Batch } from './types'

async function listBatches(): Promise<Batch[]> {
  const { data } = await farmClient.get<Batch[]>('/api/batches')
  return data
}

/** The farm's batches, from the farm app's own api. */
export function useBatches() {
  return useQuery({ queryKey: ['batches'], queryFn: listBatches })
}
