import { describe, it, expect, vi } from 'vitest';
import { shallowMount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestPage from './HarvestPage.vue';
import { useAquaStore } from '../../stores/useAquaStore';

vi.mock('vue-router', () => ({
    useRoute: () => ({ query: {} }),
    useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
}));
vi.mock('../batches/composables/useBatches', () => ({
    useBatches: () => {
        const batch = { id: 'batch-1', status: 'Active', fishSeeds: [{ fishTypeId: 'rohu' }, { fishTypeId: 'vannamei' }] };
        return { batches: { value: [batch] }, getBatchById: () => batch };
    },
}));
vi.mock('../ponds/composables/usePonds', () => ({
    usePonds: () => ({ ponds: { value: [] }, getPondById: () => undefined }),
}));
vi.mock('../settings/api/fishTypeService', () => ({
    fishTypeService: {
        useGetAll: () => ({
            data: {
                value: [
                    { id: 'rohu', name: 'Rohu', cultivationType: 'FISH' },
                    { id: 'vannamei', name: 'Vannamei', cultivationType: 'SHRIMP' },
                ],
            },
        }),
    },
}));
vi.mock('./composables/useHarvestLogs', () => ({
    useHarvestLogs: () => ({ harvestLogs: { value: [] }, recordHarvest: vi.fn(), deleteHarvestLog: vi.fn() }),
}));

const slot = { template: '<div><slot /></div>' };

async function harvestForm(fishTypeId: string) {
    setActivePinia(createPinia());
    useAquaStore().setUserRole('Manager'); // the entry form is for managers
    const wrapper = shallowMount(HarvestPage, {
        global: {
            stubs: {
                'v-container': slot,
                'v-row': slot,
                'v-col': slot,
                'v-card': slot,
                'v-card-text': slot,
                'v-form': slot,
                'v-select': {
                    template:
                        '<select :data-label="label" @change="$emit(\'update:modelValue\', $event.target.value)">' +
                        '<option v-for="it in items" :key="it.id" :value="it.id">{{ it.name }}</option></select>',
                    props: ['items', 'label'],
                },
                'v-text-field': { template: '<input :data-label="label" />', props: ['label'] },
            },
        },
    });
    await wrapper.find('select[data-label="Select Batch"]').setValue('batch-1');
    await wrapper.find('select[data-label="Fish Type"]').setValue(fishTypeId);
    return wrapper;
}

describe('HarvestPage form', () => {
    it('offers commission and shows the discount for fish', async () => {
        const wrapper = await harvestForm('rohu');

        expect(wrapper.find('input[data-label="Commission Rate (%)"]').exists()).toBe(true);
        expect(wrapper.text()).toContain('Discount (5%):');
        expect(wrapper.text()).toContain('Commission (');
    });

    it('has no discount or commission for shrimp', async () => {
        const wrapper = await harvestForm('vannamei');

        expect(wrapper.html()).not.toContain('Commission');
        expect(wrapper.text()).not.toContain('Discount (5%):');
    });
});
