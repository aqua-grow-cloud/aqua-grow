import { harvestLogService, type GetAllHarvestLogsParams, type HarvestLog } from '../api/harvestLogService';
import { useQueryClient } from '@tanstack/vue-query';
import { useApiAction } from '@/composables/useApiAction';
import type { MaybeRef } from 'vue';

/**
 * Harvest Logs Composable
 * Provides reusable harvest log operations with loading/error states
 */
export function useHarvestLogs(params?: MaybeRef<GetAllHarvestLogsParams>) {
    const queryClient = useQueryClient();

    // Queries
    const { data: harvestLogs, isLoading, error, refetch } = harvestLogService.useGetAll(params);

    // Mutations
    const recordHarvestMutation = harvestLogService.useRecord();

    function invalidateHarvestQueries() {
        queryClient.invalidateQueries({ queryKey: ['api', 'harvest-logs'] });
        queryClient.invalidateQueries({ queryKey: ['api', 'batches'] });
        queryClient.invalidateQueries({ queryKey: ['api', 'ponds'] });
    }

    // Actions
    async function recordHarvest(payload: HarvestLog) {
        await recordHarvestMutation.mutateAsync({ data: payload });
        invalidateHarvestQueries();
    }

    // Edit/delete (STORY-009): business errors (over-stock, immutable-field
    // change, state-conflict block) are surfaced via useApiAction's existing
    // notification handling — no bespoke error UI needed here.
    const {
        execute: updateHarvestLog,
        isLoading: isUpdating,
    } = useApiAction(
        async (id: string, payload: HarvestLog) => {
            const result = await harvestLogService.update(id, payload);
            invalidateHarvestQueries();
            return result;
        },
        { successMessage: 'Harvest log updated' }
    );

    const {
        execute: deleteHarvestLog,
        isLoading: isDeleting,
    } = useApiAction(
        async (id: string) => {
            const result = await harvestLogService.delete(id);
            invalidateHarvestQueries();
            return result;
        },
        { successMessage: 'Harvest log deleted' }
    );

    return {
        // Data
        harvestLogs,

        // State
        isLoading,
        error,

        // Actions
        refetch,
        recordHarvest,
        isRecording: recordHarvestMutation.isPending,
        updateHarvestLog,
        isUpdating,
        deleteHarvestLog,
        isDeleting,
    };
}
