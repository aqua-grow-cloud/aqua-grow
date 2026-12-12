import { customInstance } from '../../../api/axios-instance';
import { useQuery } from '@tanstack/vue-query';
import type { MaybeRef } from 'vue';
import { unref } from 'vue';

export interface AvailableFishStock {
    fishTypeId: string;
    fishTypeName: string;
    availableCount: number;
}

/**
 * Fish Stock (availability) Service
 *
 * Wraps the new `/api/ponds/{pondId}/available-fish-stock` endpoint
 * (STORY-003) directly via `customInstance`, the same pattern
 * `harvestLogService` already uses for update/delete — no Orval-generated
 * hook exists for this endpoint until `npm run api:generate` is re-run
 * against the updated backend OpenAPI spec.
 */
export const fishStockService = {
    getAvailableStock(pondId: string) {
        return customInstance<AvailableFishStock[]>({
            url: `/api/ponds/${pondId}/available-fish-stock`,
            method: 'get',
        });
    },

    /** Vue Query hook, enabled only once a pond is selected. */
    useAvailableStock(pondId: MaybeRef<string | undefined>) {
        return useQuery({
            queryKey: ['api', 'ponds', pondId, 'available-fish-stock'],
            queryFn: () => fishStockService.getAvailableStock(unref(pondId) as string),
            enabled: () => !!unref(pondId),
        });
    },
};
