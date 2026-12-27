import { computed } from 'vue'
import { useMutation, useQuery, useQueryClient } from '@tanstack/vue-query'
import { AXIOS_INSTANCE } from '@/api/axios-instance'

export interface FeedAvailability {
  feedType: string
  availableKg: number
}

export interface FeedAccessChange {
  id: string
  accessId: string
  askedFeedTypes: string[]
  askedMaxKgPerDay: number
  askedValidTo: string
  status: 'PENDING' | 'APPROVED' | 'DECLINED' | 'REPLACED' | 'CANCELLED'
  createdAt: string
  decidedAt: string | null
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
  /** The last day on which feeding from within the dates can be entered. A warehouse not yet updated leaves out these four. */
  lateEntryUntil?: string | null
  /** Feeding can be entered now, late entry included. */
  drawable?: boolean | null
  /** It can be extended or widened. */
  changeable?: boolean | null
  latestChange?: FeedAccessChange | null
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

/** What an access should become: every value, changed or not. */
export interface FeedAccessChangeRequest {
  feedTypes: string[]
  maxKgPerDay: number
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

export function useChangeFeedAccess() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ accessId, data, idempotencyKey }:
      { accessId: string; data: FeedAccessChangeRequest; idempotencyKey: string }) => {
      const response = await AXIOS_INSTANCE.post<FeedAccessChange>(
        `/api/feed-access/${encodeURIComponent(accessId)}/changes`, data,
        { headers: { 'Idempotency-Key': idempotencyKey } })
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
