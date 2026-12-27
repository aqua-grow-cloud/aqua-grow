import { useQuery } from '@tanstack/vue-query'

import { farmClient } from './client'
import type { Batch, Pond } from './types'

async function listBatches(): Promise<Batch[]> {
  const { data } = await farmClient.get<Batch[]>('/api/batches')
  return data
}

/** The farm's batches, from the farm app's own api. */
export function useBatches() {
  return useQuery({ queryKey: ['batches'], queryFn: listBatches })
}

async function listPonds(): Promise<Pond[]> {
  const { data } = await farmClient.get<Pond[]>('/api/ponds')
  return data
}

/** The farm's ponds, from the farm app's own api. */
export function usePonds() {
  return useQuery({ queryKey: ['ponds'], queryFn: listPonds })
}
