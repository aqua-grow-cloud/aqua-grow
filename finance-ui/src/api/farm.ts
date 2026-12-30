import { useQuery } from '@tanstack/vue-query'

import { farmClient } from './client'
import { formatDay } from './format'
import type { Batch, Pond } from './types'

/** As the farm's api sends one: it may have no name. */
type FarmBatch = Omit<Batch, 'name'> & { name: string | null; stockingDate: string | null }

/** A batch without a name goes by its stocking date. Finance keeps the name with what it records, and needs one. */
async function listBatches(): Promise<Batch[]> {
  const { data } = await farmClient.get<FarmBatch[]>('/api/batches')
  return data.map((batch) => ({
    ...batch,
    name: batch.name || (batch.stockingDate ? formatDay(batch.stockingDate) : 'Unnamed batch'),
  }))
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
