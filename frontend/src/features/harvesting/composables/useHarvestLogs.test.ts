import { describe, it, expect, beforeEach, vi } from 'vitest';
import { setActivePinia, createPinia } from 'pinia';
import { useHarvestLogs } from './useHarvestLogs';

vi.mock('@tanstack/vue-query', () => ({
    useQueryClient: () => ({ invalidateQueries: vi.fn() }),
}));

const mockUpdate = vi.fn().mockResolvedValue({ id: 'harvest-1', count: 120 });
const mockDelete = vi.fn().mockResolvedValue(undefined);

vi.mock('../api/harvestLogService', () => ({
    harvestLogService: {
        useGetAll: vi.fn(() => ({
            data: { value: [] },
            isLoading: { value: false },
            error: { value: null },
            refetch: vi.fn(),
        })),
        useRecord: vi.fn(() => ({
            mutateAsync: vi.fn(),
            isPending: { value: false },
        })),
        update: (...args: unknown[]) => mockUpdate(...args),
        delete: (...args: unknown[]) => mockDelete(...args),
    },
}));

describe('useHarvestLogs — edit/delete (STORY-009)', () => {
    beforeEach(() => {
        setActivePinia(createPinia());
        mockUpdate.mockClear();
        mockDelete.mockClear();
    });

    it('updateHarvestLog calls the service with id and payload', async () => {
        const { updateHarvestLog } = useHarvestLogs();

        await updateHarvestLog('harvest-1', { count: 120 });

        expect(mockUpdate).toHaveBeenCalledWith('harvest-1', { count: 120 });
    });

    it('deleteHarvestLog calls the service with the id', async () => {
        const { deleteHarvestLog } = useHarvestLogs();

        await deleteHarvestLog('harvest-1');

        expect(mockDelete).toHaveBeenCalledWith('harvest-1');
    });
});
