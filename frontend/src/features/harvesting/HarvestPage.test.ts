import { describe, it, expect, vi } from 'vitest';
import { shallowMount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestPage from './HarvestPage.vue';

const mockLogs: { value: Record<string, unknown>[] } = { value: [] };

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }));
vi.mock('../batches/composables/useBatches', () => ({
    useBatches: () => ({ batches: { value: [] }, getBatchById: () => undefined }),
}));
vi.mock('../ponds/composables/usePonds', () => ({
    usePonds: () => ({ ponds: { value: [] }, getPondById: () => undefined }),
}));
vi.mock('../settings/api/fishTypeService', () => ({
    fishTypeService: { useGetAll: () => ({ data: { value: [] } }) },
}));
vi.mock('./composables/useHarvestLogs', () => ({
    useHarvestLogs: () => ({ harvestLogs: mockLogs, recordHarvest: vi.fn(), deleteHarvestLog: vi.fn() }),
}));

const slot = { template: '<div><slot /></div>' };
const VUETIFY = [
    'alert', 'btn', 'card-text', 'card-title', 'checkbox', 'chip', 'divider', 'form', 'icon', 'select', 'spacer',
    'text-field',
];

/** The Comm., Net Amount and Rate cells of the only history row. */
function moneyCells(log: Record<string, unknown>): string[] {
    mockLogs.value = [{ id: 'harvest-1', date: '2026-01-01', count: 100, ...log }];
    setActivePinia(createPinia());
    const wrapper = shallowMount(HarvestPage, {
        global: {
            stubs: {
                ...Object.fromEntries(VUETIFY.map((name) => [`v-${name}`, true])),
                'v-container': slot,
                'v-row': slot,
                'v-col': slot,
                'v-card': slot,
                'v-table': { template: '<table><slot /></table>' },
            },
        },
    });
    return wrapper.findAll('tbody td').slice(8, 11).map((cell) => cell.text());
}

describe('HarvestPage history', () => {
    it('shows the commission, net amount and rate of a harvest', () => {
        expect(moneyCells({ commission: 9, revenue: 4266, finalRate: 90 })).toEqual(['₹9', '₹4,266', '90.00']);
    });

    // The API leaves these out for a harvester-only account, so zero would be wrong.
    it('shows a dash for money the API did not send', () => {
        expect(moneyCells({})).toEqual(['—', '—', '—']);
    });
});
