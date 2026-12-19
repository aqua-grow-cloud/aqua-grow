import { useQuery, useQueryClient } from '@tanstack/vue-query'

import { client, sendKeyed } from '@/api/client'
import type { OrderMessage, PaymentStatus, PurchaseOrder } from '@/api/types'

const BASE = '/api/operator/orders'

export async function listOrders(): Promise<PurchaseOrder[]> {
  const { data } = await client.get<PurchaseOrder[]>(BASE)
  return data
}

/** The body is the JSON text of a PurchaseOrderRequest, made once per dialog. */
export function createOrder(key: string, body: string): Promise<PurchaseOrder> {
  return sendKeyed<PurchaseOrder>('post', BASE, key, body)
}

export async function getOrderMessage(id: string, contactPerson: string, location: string): Promise<OrderMessage> {
  const { data } = await client.get<OrderMessage>(`${BASE}/${encodeURIComponent(id)}/message`, {
    params: { contactPerson, location },
  })
  return data
}

export async function confirmOrder(id: string): Promise<PurchaseOrder> {
  const { data } = await client.put<PurchaseOrder>(`${BASE}/${encodeURIComponent(id)}/confirm`)
  return data
}

/** Adds the delivery to stock; it takes an Idempotency-Key and no body. */
export function receiveOrder(key: string, id: string): Promise<PurchaseOrder> {
  return sendKeyed<PurchaseOrder>('put', `${BASE}/${encodeURIComponent(id)}/receive`, key, null)
}

export async function updatePayment(id: string, status: PaymentStatus): Promise<PurchaseOrder> {
  const { data } = await client.put<PurchaseOrder>(`${BASE}/${encodeURIComponent(id)}/payment`, null, {
    params: { status },
  })
  return data
}

/** Cancels; the order stays in the history. */
export async function cancelOrder(id: string): Promise<PurchaseOrder> {
  const { data } = await client.delete<PurchaseOrder>(`${BASE}/${encodeURIComponent(id)}`)
  return data
}

export const orderKeys = { all: ['orders'] as const }

export function useOrders() {
  return useQuery({ queryKey: orderKeys.all, queryFn: listOrders })
}

export function useRefreshOrders() {
  const queryClient = useQueryClient()
  return () => Promise.all([
    queryClient.invalidateQueries({ queryKey: orderKeys.all }),
    // A receipt changes stock
    queryClient.invalidateQueries({ queryKey: ['stock'] }),
  ])
}
