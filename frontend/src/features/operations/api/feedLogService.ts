import {
    type GetAllFeedLogsQueryResult,
    type LogFeedMutationResult,
    useGetAllFeedLogs,
    useGetFeedLogsByBatch
} from '@/api/generated/feed-log-controller/feed-log-controller.ts';
import {useCreateFeedLog, useDeleteFeedLog, useUpdateFeedLog} from '@/api/manual/hooks.ts';
import type {FeedLog} from '@/api/generated/model';

/**
 * Feed Log Service
 * Wraps Orval-generated hooks with business logic and error handling
 */
export const feedLogService = {
    useGetAll() {
        return useGetAllFeedLogs();
    },

    useGetByBatch(batchId: string) {
        return useGetFeedLogsByBatch(batchId);
    },

    useLog() {
        return useCreateFeedLog();
    },

    useUpdate() {
        return useUpdateFeedLog();
    },

    useDelete() {
        return useDeleteFeedLog();
    },
};

// Type exports for convenience
export type {
    FeedLog,
    GetAllFeedLogsQueryResult,
    LogFeedMutationResult
};
