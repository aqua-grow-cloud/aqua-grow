import { computed, type MaybeRef, unref } from 'vue';
import { useQueryClient } from '@tanstack/vue-query';
import { fishStockService } from '../api/fishStockService';
import { harvestLogService, type HarvestLog } from '../api/harvestLogService';
import { useApiAction } from '@/composables/useApiAction';

export interface HarvestPreviewInput {
    biomassWeight: number;
    count: number;
    basicRate: number;
    commissionRate: number;
    cultivationType?: string;
}

export interface HarvestPreview {
    avgWeightGrams: number;
    discountWeight: number;
    actualWeight: number;
    finalRate: number;
    commission: number;
    revenue: number;
}

/**
 * Pure calculation mirroring `HarvestService.validateAndRecalculateHarvest`
 * (backend) / the existing `calculated` computed in `HarvestPage.vue`, so
 * the checkout wizard can show a preview before submitting (FRS-004). The
 * backend recalculates authoritatively on save — this is display-only.
 */
export function calculateHarvestPreview(input: HarvestPreviewInput): HarvestPreview {
    const { biomassWeight, count, basicRate, commissionRate, cultivationType } = input;

    const avgWeight = count > 0 ? biomassWeight / count : 0;
    const avgWeightGrams = avgWeight * 1000;

    const discountPercentage = cultivationType === 'SHRIMP' ? 0 : 0.05;
    const discountWeight = biomassWeight * discountPercentage;
    const actualWeight = biomassWeight - discountWeight;

    let finalRate = basicRate;
    if (cultivationType !== 'SHRIMP' && avgWeightGrams > 0 && avgWeightGrams < 1000) {
        finalRate = basicRate - (1000 - avgWeightGrams) * 0.02;
    }

    const commission = cultivationType === 'SHRIMP' ? 0 : actualWeight * finalRate * (commissionRate / 100);
    const revenue = actualWeight * finalRate - commission;

    return { avgWeightGrams, discountWeight, actualWeight, finalRate, commission, revenue };
}

/**
 * Drives the guided harvest-checkout flow (STORY-008): live stock
 * availability for a selected pond, and submitting the harvest once the
 * operator confirms.
 */
export function useHarvestCheckout(pondId: MaybeRef<string | undefined>) {
    const queryClient = useQueryClient();

    const { data: availableStock, isLoading: isLoadingStock } = fishStockService.useAvailableStock(pondId);

    function availableCountFor(fishTypeId: string | undefined): number {
        if (!fishTypeId || !availableStock.value) return 0;
        const entry = availableStock.value.find((s) => s.fishTypeId === fishTypeId);
        return entry?.availableCount ?? 0;
    }

    const recordHarvestMutation = harvestLogService.useRecord();

    const { execute: submit, isLoading: isSubmitting, error } = useApiAction(
        async (payload: HarvestLog) => {
            const result = await recordHarvestMutation.mutateAsync({ data: payload });
            queryClient.invalidateQueries({ queryKey: ['api', 'harvest-logs'] });
            queryClient.invalidateQueries({ queryKey: ['api', 'batches'] });
            queryClient.invalidateQueries({ queryKey: ['api', 'ponds'] });
            queryClient.invalidateQueries({ queryKey: ['api', 'ponds', unref(pondId), 'available-fish-stock'] });
            return result;
        },
        { successMessage: 'Harvest recorded' }
    );

    return {
        availableStock: computed(() => availableStock.value ?? []),
        isLoadingStock,
        availableCountFor,
        submit,
        isSubmitting,
        error,
    };
}
