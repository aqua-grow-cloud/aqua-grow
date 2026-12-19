import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { computed, type MaybeRef, unref } from 'vue'

import { client, sendKeyed } from '@/api/client'
import type { Reservation, ReservationRequest, StockItem, StockMovement, StockSettingsRequest } from '@/api/types'

const BASE = '/api/operator/stock'

export async function listStock(): Promise<StockItem[]> {
  const { data } = await client.get<StockItem[]>(BASE)
  return data
}

export async function listMovements(feedType: string | null, page = 0, size = 100): Promise<StockMovement[]> {
  const { data } = await client.get<StockMovement[]>(`${BASE}/movements`, {
    params: { page, size, ...(feedType ? { feedType } : {}) },
  })
  return data
}

/** A correction by hand. The body is the JSON text of a StockAdjustmentRequest, made once per dialog. */
export function adjustStock(key: string, body: string): Promise<StockItem> {
  return sendKeyed<StockItem>('post', `${BASE}/adjustments`, key, body)
}

/** Replaces both the selling price and the threshold; null clears one. */
export async function updateStockSettings(itemId: string, request: StockSettingsRequest): Promise<StockItem> {
  const { data } = await client.put<StockItem>(`${BASE}/${encodeURIComponent(itemId)}`, request)
  return data
}

export async function listReservations(): Promise<Reservation[]> {
  const { data } = await client.get<Reservation[]>('/api/operator/reservations')
  return data
}

/** States a reservation's new size, so a repeat changes nothing: no Idempotency-Key. */
export async function setReservation(request: ReservationRequest): Promise<Reservation[]> {
  const { data } = await client.put<Reservation[]>('/api/operator/reservations', request)
  return data
}

export const stockKeys = {
  items: ['stock'] as const,
  movements: ['stock', 'movements'] as const,
  reservations: ['reservations'] as const,
}

export function useStock() {
  return useQuery({ queryKey: stockKeys.items, queryFn: listStock })
}

export function useMovements(feedType: MaybeRef<string | null>) {
  return useQuery({
    queryKey: computed(() => [...stockKeys.movements, unref(feedType)]),
    queryFn: () => listMovements(unref(feedType)),
  })
}

export function useReservations() {
  return useQuery({ queryKey: stockKeys.reservations, queryFn: listReservations })
}

export function useRefreshStock() {
  const queryClient = useQueryClient()
  return () => Promise.all([
    queryClient.invalidateQueries({ queryKey: stockKeys.items }),
    queryClient.invalidateQueries({ queryKey: stockKeys.reservations }),
  ])
}
