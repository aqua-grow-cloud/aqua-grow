import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, shallowMount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import { switchFinanceOn } from '@/test/financeOn';
import HarvestPage from './HarvestPage.vue';
import { useAquaStore } from '../../stores/useAquaStore';

const push = vi.hoisted(() => vi.fn());
const recordHarvest = vi.hoisted(() => vi.fn());

vi.mock('vue-router', () => ({
    useRoute: () => ({ query: {} }),
    useRouter: () => ({ push, replace: vi.fn() }),
}));
vi.mock('../batches/composables/useBatches', () => ({
    useBatches: () => ({ batches: { value: [{ id: 'batch-1', status: 'Active', fishSeeds: [] }] }, getBatchById: () => undefined }),
}));
vi.mock('../ponds/composables/usePonds', () => ({
    usePonds: () => ({ ponds: { value: [] }, getPondById: () => undefined }),
}));
vi.mock('../settings/api/fishTypeService', () => ({
    fishTypeService: { useGetAll: () => ({ data: { value: [] } }) },
}));
vi.mock('./composables/useHarvestLogs', () => ({
    useHarvestLogs: () => ({ harvestLogs: { value: [] }, recordHarvest, deleteHarvestLog: vi.fn() }),
}));

const slot = { template: '<div><slot /></div>' };
const field = {
    props: ['label', 'modelValue'],
    template: '<input :data-label="label" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />',
};

/** Records a final harvest of batch-1 and gives the page as it is afterwards. */
async function recordFinal() {
    setActivePinia(createPinia());
    useAquaStore().setUserRole('Manager');
    const page = shallowMount(HarvestPage, {
        global: {
            stubs: {
                'v-container': slot, 'v-row': slot, 'v-col': slot, 'v-card': slot, 'v-card-text': slot, 'v-form': { template: '<form><slot /></form>' },
                'v-select': field,
                'v-text-field': field,
                'v-checkbox': {
                    props: ['modelValue'],
                    template: '<input type="checkbox" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked)" />',
                },
            },
        },
    });
    await page.find('[data-label="Select Batch"]').setValue('batch-1');
    await page.find('[data-label="Buyer Name"]').setValue('A buyer');
    await page.find('input[type="checkbox"]').setValue(true);
    await page.find('form').trigger('submit');
    await flushPromises();
    return page;
}

const value = (page: Awaited<ReturnType<typeof recordFinal>>, label: string) =>
    (page.find(`[data-label="${label}"]`).element as HTMLInputElement).value;

describe('HarvestPage after a final harvest', () => {
    beforeEach(() => vi.stubGlobal('alert', vi.fn()));
    afterEach(() => { vi.unstubAllEnvs(); vi.unstubAllGlobals(); push.mockClear(); recordHarvest.mockReset(); });

    it('opens the money page while finance is off', async () => {
        await recordFinal();
        expect(recordHarvest).toHaveBeenCalledWith(expect.objectContaining({ batchId: 'batch-1', isFinal: true }));
        expect(push).toHaveBeenCalledWith('/finance');
    });

    it('stays in the farm app with an empty form once finance is on', async () => {
        switchFinanceOn();
        const page = await recordFinal();
        expect(recordHarvest).toHaveBeenCalledWith(expect.objectContaining({ batchId: 'batch-1', isFinal: true }));
        expect(push).not.toHaveBeenCalled();
        expect(value(page, 'Select Batch')).toBe('');
        expect(value(page, 'Buyer Name')).toBe('');
        expect((page.find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
    });

    it('keeps what was typed when the harvest is not saved', async () => {
        switchFinanceOn();
        vi.spyOn(console, 'error').mockImplementation(() => {});
        recordHarvest.mockRejectedValue(new Error('down'));
        const page = await recordFinal();
        expect(value(page, 'Buyer Name')).toBe('A buyer');
    });
});
