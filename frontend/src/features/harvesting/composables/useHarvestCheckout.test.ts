import { describe, it, expect, beforeEach, vi } from 'vitest';
import { setActivePinia, createPinia } from 'pinia';
import { calculateHarvestPreview, useHarvestCheckout } from './useHarvestCheckout';

vi.mock('@tanstack/vue-query', () => ({
    useQueryClient: () => ({ invalidateQueries: vi.fn() }),
}));

vi.mock('../api/fishStockService', () => ({
    fishStockService: {
        useAvailableStock: vi.fn(() => ({
            data: {
                value: [
                    { fishTypeId: 'type-1', fishTypeName: 'Rohu', availableCount: 120 },
                    { fishTypeId: 'type-2', fishTypeName: 'Catla', availableCount: 0 },
                ],
            },
            isLoading: { value: false },
        })),
    },
}));

vi.mock('../api/harvestLogService', () => ({
    harvestLogService: {
        useRecord: vi.fn(() => ({
            mutateAsync: vi.fn().mockResolvedValue({ id: 'harvest-1' }),
            isPending: { value: false },
        })),
    },
}));

describe('calculateHarvestPreview', () => {
    it('takes no commission for shrimp, whatever rate is passed', () => {
        const preview = calculateHarvestPreview({
            biomassWeight: 20, count: 10, basicRate: 100, commissionRate: 0.2, cultivationType: 'SHRIMP',
        });

        expect(preview.commission).toBe(0);
        expect(preview.discountWeight).toBe(0);
        expect(preview.revenue).toBe(2000);
    });

    it('applies the 5% discount and rate adjustment for non-shrimp fish below 1kg average weight', () => {
        const preview = calculateHarvestPreview({
            biomassWeight: 100,
            count: 200, // avg weight = 0.5kg = 500g
            basicRate: 100,
            commissionRate: 0.2,
            cultivationType: 'FISH',
        });

        expect(preview.avgWeightGrams).toBe(500);
        expect(preview.discountWeight).toBeCloseTo(5); // 5% of 100
        expect(preview.actualWeight).toBeCloseTo(95);
        expect(preview.finalRate).toBeCloseTo(90); // 100 - (1000-500)*0.02
    });

    it('applies no discount and no rate adjustment for shrimp', () => {
        const preview = calculateHarvestPreview({
            biomassWeight: 100,
            count: 200,
            basicRate: 100,
            commissionRate: 0,
            cultivationType: 'SHRIMP',
        });

        expect(preview.discountWeight).toBe(0);
        expect(preview.actualWeight).toBe(100);
        expect(preview.finalRate).toBe(100);
    });
});

describe('useHarvestCheckout', () => {
    beforeEach(() => {
        setActivePinia(createPinia());
    });

    it('exposes available stock including zero-balance fish types', () => {
        const { availableStock } = useHarvestCheckout('pond-1');

        expect(availableStock.value).toHaveLength(2);
        expect(availableStock.value.map((s) => s.fishTypeName)).toContain('Catla');
    });

    it('returns the available count for a given fish type', () => {
        const { availableCountFor } = useHarvestCheckout('pond-1');

        expect(availableCountFor('type-1')).toBe(120);
        expect(availableCountFor('type-2')).toBe(0);
    });

    it('returns 0 for an unknown fish type', () => {
        const { availableCountFor } = useHarvestCheckout('pond-1');

        expect(availableCountFor('unknown-type')).toBe(0);
        expect(availableCountFor(undefined)).toBe(0);
    });
});
