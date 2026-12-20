import { computed } from 'vue'
import { useMutation, useQuery, useQueryClient } from '@tanstack/vue-query'
import { AXIOS_INSTANCE } from '@/api/axios-instance'

export interface FeedAvailability {
  feedType: string
  availableKg: number
}

export interface FeedAccess {
  id: string
  batchId: string
  requestedFeedTypes: string[]
  expectedKgPerDay: number
  requestedFrom: string
  requestedTo: string
  feedTypes: string[] | null
  maxKgPerDay: number | null
  validFrom: string | null
  validTo: string | null
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'REVOKED' | 'CLOSED'
  expired: boolean
  closing: boolean
}

export interface FeedAccessOverview {
  configured: boolean
  reachable: boolean
  companyStatus: 'NOT_ENROLLED' | 'REQUESTED' | 'REJECTED' | 'ENROLLED' | 'ACTIVE' | 'SUSPENDED' | null
  companyName?: string | null
  enrolled: boolean
  switchedOn: boolean
  availability: FeedAvailability[]
  accesses: FeedAccess[]
}

export interface FeedAccessRequest {
  batchId: string
  feedTypes: string[]
  expectedKgPerDay: number
  validFrom: string
  validTo: string
}

/**
 * The company's standing with the feed warehouse. Until the api says otherwise, including when it cannot be asked,
 * the company is not enrolled and the app behaves as it did without a warehouse.
 */
export function useFeedAccess(batchId?: string) {
  const { data } = useQuery({
    queryKey: ['feed-access', batchId ?? null],
    queryFn: async () => {
      const response = await AXIOS_INSTANCE.get<FeedAccessOverview>('/api/feed-access', {
        params: batchId ? { batchId } : undefined,
        // Asked on every screen: it must not block the app or report its own failure
        background: true,
      })
      return response.data
    },
    retry: false,
    staleTime: 30_000,
  })

  return {
    configured: computed(() => data.value?.configured === true),
    companyName: computed(() => data.value?.companyName ?? null),
    enrolled: computed(() => data.value?.enrolled === true),
    switchedOn: computed(() => data.value?.switchedOn === true),
    reachable: computed(() => data.value?.reachable !== false),
    companyStatus: computed(() => data.value?.companyStatus ?? null),
    availability: computed(() => data.value?.availability ?? []),
    accesses: computed(() => data.value?.accesses ?? []),
  }
}

export function useRequestFeedAccess() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ data, idempotencyKey }: { data: FeedAccessRequest; idempotencyKey: string }) => {
      const response = await AXIOS_INSTANCE.post<FeedAccess>('/api/feed-access', data, {
        headers: { 'Idempotency-Key': idempotencyKey },
      })
      return response.data
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['feed-access'] }),
  })
}

export function useRequestEnrolment() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (name: string) => {
      const response = await AXIOS_INSTANCE.post<FeedAccessOverview>('/api/feed-access/enrolment', { name })
      return response.data
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['feed-access'] }),
  })
}
