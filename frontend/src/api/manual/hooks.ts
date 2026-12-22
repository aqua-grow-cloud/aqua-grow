import {useMutation, useQuery, useQueryClient} from '@tanstack/vue-query';
import {AXIOS_INSTANCE} from '../axios-instance';
import type {Batch} from './types';
import type {FeedLog, GetAllBatchesParams} from '../generated/model';
import {computed, type MaybeRef, unref} from 'vue';

// --- Batches ---

export const useGetAllBatches = (params?: MaybeRef<GetAllBatchesParams>) => {
    return useQuery({
        queryKey: ['batches', params],
        queryFn: async () => {
            const { data } = await AXIOS_INSTANCE.get<Batch[]>('/api/batches', {
                params: unref(params)
            });
            return data;
        }
    });
};

export const useCreateBatch = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { data: Batch }) => {
            const { data } = await AXIOS_INSTANCE.post<Batch>('/api/batches', payload.data);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['batches'] });
        }
    });
};

export const useUpdateBatch = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { id: string; data: Batch }) => {
            const { data } = await AXIOS_INSTANCE.put<Batch>(`/api/batches/${payload.id}`, payload.data);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['batches'] });
        }
    });
};

export const useGetBatchesByPond = (pondId: string) => {
    return useQuery({
        queryKey: ['batches', 'pond', pondId],
        queryFn: async () => {
            if (!pondId) return [];
            const { data } = await AXIOS_INSTANCE.get<Batch[]>(`/api/batches/pond/${pondId}`);
            return data;
        },
        enabled: !!pondId
    });
};

export const useAddFishSeed = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { batchId: string; seed: any }) => {
            const { data } = await AXIOS_INSTANCE.post<Batch>(`/api/batches/${payload.batchId}/seeds`, payload.seed);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['batches'] });
        }
    });
};

export const useMoveFishSeed = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { batchId: string; seedId: string; targetPondId: string; quantity?: number }) => {
            const params = new URLSearchParams();
            params.append('targetPondId', payload.targetPondId);
            if (payload.quantity) params.append('quantity', payload.quantity.toString());

            const { data } = await AXIOS_INSTANCE.post<Batch>(`/api/batches/${payload.batchId}/seeds/${payload.seedId}/move?${params.toString()}`);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['batches'] });
            queryClient.invalidateQueries({ queryKey: ['ponds'] });
        }
    });
};

export const useLogMortality = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { batchId: string; seedId: string; quantity: number; date?: string; note?: string }) => {
            const params = new URLSearchParams();
            params.append('quantity', payload.quantity.toString());
            if (payload.date) params.append('date', payload.date);
            if (payload.note) params.append('note', payload.note);
            const { data } = await AXIOS_INSTANCE.post<Batch>(
                `/api/batches/${payload.batchId}/seeds/${payload.seedId}/mortality?${params.toString()}`
            );
            return data;
        },
        onSuccess: (_data, variables) => {
            queryClient.invalidateQueries({ queryKey: ['batches'] });
            queryClient.invalidateQueries({ queryKey: ['fish-stock-events', 'batch', variables.batchId] });
        }
    });
};

// --- Fish Stock Events ---

export const useGetFishStockEventsByBatch = (batchId: string) => {
    return useQuery({
        queryKey: ['fish-stock-events', 'batch', batchId],
        queryFn: async () => {
            if (!batchId) return [];
            const { data } = await AXIOS_INSTANCE.get<any[]>(`/api/fish-stock-events/batch/${batchId}`);
            return data;
        },
        enabled: !!batchId
    });
};

export const useGetFishStockEventsByPond = (pondId: string) => {
    return useQuery({
        queryKey: ['fish-stock-events', 'pond', pondId],
        queryFn: async () => {
            if (!pondId) return [];
            const { data } = await AXIOS_INSTANCE.get<any[]>(`/api/fish-stock-events/pond/${pondId}`);
            return data;
        },
        enabled: !!pondId
    });
};

// --- Fish Types ---

export interface FishType {
    id?: string;
    name: string;
    scientificName?: string;
    tenantId?: string;
    cultivationType?: 'FISH' | 'SHRIMP' | 'OTHER';
}

export const useGetAllFishTypes = () => {
    return useQuery({
        queryKey: ['fish-types'],
        queryFn: async () => {
            const { data } = await AXIOS_INSTANCE.get<FishType[]>('/api/fish-types');
            return data;
        }
    });
};

export const useCreateFishType = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (fishType: FishType) => {
            const { data } = await AXIOS_INSTANCE.post<FishType>('/api/fish-types', fishType);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['fish-types'] });
        }
    });
};

export const useUpdateFishType = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { id: string; data: FishType }) => {
            const { data } = await AXIOS_INSTANCE.put<FishType>(`/api/fish-types/${payload.id}`, payload.data);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['fish-types'] });
        }
    });
};

export const useDeleteFishType = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (id: string) => {
            await AXIOS_INSTANCE.delete(`/api/fish-types/${id}`);
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['fish-types'] });
        }
    });
};

// --- Employees ---

export interface Employee {
    id?: string;
    name: string;
    role?: string;
    salary?: number;
    advanceTaken?: number;
    status?: string;
    joinedDate?: string;
    whatsappNumber?: string;
    tenantId?: string;
}

export const useGetAllEmployees = () => {
    return useQuery({
        queryKey: ['employees'],
        queryFn: async () => {
            const { data } = await AXIOS_INSTANCE.get<Employee[]>('/api/employees');
            return data;
        }
    });
};

export const useUpdateEmployee = () => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: async (payload: { id: string; data: Employee }) => {
            const { data } = await AXIOS_INSTANCE.put<Employee>(`/api/employees/${payload.id}`, payload.data);
            return data;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['employees'] });
        }
    });
};

// --- Feed Logs ---

// Every write carries an Idempotency-Key, so that a retried click stays one feeding (composables/useActionKey).
// The list is refreshed after a failure too: the warehouse can refuse a change part of the way through.
const useFeedLogMutation = <T>(mutationFn: (variables: T) => Promise<unknown>) => {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn,
        onSettled: () => {
            queryClient.invalidateQueries({ queryKey: ['api', 'feed-logs'] });
            queryClient.invalidateQueries({ queryKey: ['feed-access'] });
        }
    });
};

const idempotent = (key: string) => ({ headers: { 'Idempotency-Key': key } });

export const useCreateFeedLog = () =>
    useFeedLogMutation(async ({ data, idempotencyKey }: { data: FeedLog; idempotencyKey: string }) =>
        (await AXIOS_INSTANCE.post<FeedLog>('/api/feed-logs', data, idempotent(idempotencyKey))).data);

export const useUpdateFeedLog = () =>
    useFeedLogMutation(async ({ id, data, idempotencyKey }: { id: string; data: FeedLog; idempotencyKey: string }) =>
        (await AXIOS_INSTANCE.put<FeedLog>(`/api/feed-logs/${id}`, data, idempotent(idempotencyKey))).data);

export const useDeleteFeedLog = () =>
    useFeedLogMutation(async ({ id, idempotencyKey }: { id: string; idempotencyKey: string }) => {
        await AXIOS_INSTANCE.delete(`/api/feed-logs/${id}`, idempotent(idempotencyKey));
    });
