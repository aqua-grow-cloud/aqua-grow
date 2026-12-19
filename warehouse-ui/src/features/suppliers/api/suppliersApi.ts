import { useQuery, useQueryClient } from '@tanstack/vue-query'

import { client, sendKeyed } from '@/api/client'
import type { Supplier, SupplierRequest } from '@/api/types'

const BASE = '/api/operator/suppliers'

export async function listSuppliers(): Promise<Supplier[]> {
  const { data } = await client.get<Supplier[]>(BASE)
  return data
}

/** The body is the JSON text of a SupplierRequest, made once per dialog. */
export function createSupplier(key: string, body: string): Promise<Supplier> {
  return sendKeyed<Supplier>('post', BASE, key, body)
}

export async function updateSupplier(id: string, request: SupplierRequest): Promise<Supplier> {
  const { data } = await client.put<Supplier>(`${BASE}/${encodeURIComponent(id)}`, request)
  return data
}

export async function deleteSupplier(id: string): Promise<void> {
  await client.delete(`${BASE}/${encodeURIComponent(id)}`)
}

export const supplierKeys = { all: ['suppliers'] as const }

export function useSuppliers() {
  return useQuery({ queryKey: supplierKeys.all, queryFn: listSuppliers })
}

export function useRefreshSuppliers() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: supplierKeys.all })
}
