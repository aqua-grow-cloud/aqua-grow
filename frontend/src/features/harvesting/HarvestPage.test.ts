import { afterEach, describe, expect, it, vi } from 'vitest';
import { nextTick, shallowRef } from 'vue';
import { shallowMount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestPage from './HarvestPage.vue';
import HarvestEditDialog from './components/HarvestEditDialog.vue';
import { useAquaStore } from '../../stores/useAquaStore';

// A ref, as the real one: empty-handed until the harvests arrive
const mockLogs = shallowRef<Record<string, unknown>[] | undefined>([]);

const address = vi.hoisted(() => ({ query: {} as Record<string, string> }));
const replace = vi.hoisted(() => vi.fn());

vi.mock('vue-router', () => ({
    useRoute: () => address,
    useRouter: () => ({ push: vi.fn(), replace }),
}));
vi.mock('../batches/composables/useBatches', () => ({
    useBatches: () => ({ batches: { value: [] }, getBatchById: () => undefined }),
}));
vi.mock('../ponds/composables/usePonds', () => ({
    usePonds: () => ({ ponds: { value: [] }, getPondById: () => undefined }),
}));
vi.mock('../settings/api/fishTypeService', () => ({
    fishTypeService: { useGetAll: () => ({ data: { value: [] } }) },
}));
const deleteHarvestLog = vi.hoisted(() => vi.fn());

vi.mock('./composables/useHarvestLogs', () => ({
    useHarvestLogs: () => ({ harvestLogs: mockLogs, recordHarvest: vi.fn(), deleteHarvestLog }),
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

const HARVESTS = [
    { id: 'harvest-1', date: '2026-01-01', count: 100, buyer: 'First' },
    { id: 'harvest-2', date: '2026-01-02', count: 100, buyer: 'Second' },
];

function mountPage(query: Record<string, string> = {}, { arrived = true } = {}) {
    address.query = query;
    mockLogs.value = arrived ? HARVESTS : undefined;
    setActivePinia(createPinia());
    useAquaStore().setUserRole('Manager');
    return shallowMount(HarvestPage, {
        global: {
            stubs: {
                ...Object.fromEntries(VUETIFY.map((name) => [`v-${name}`, true])),
                'v-container': slot,
                'v-row': slot,
                'v-col': slot,
                'v-card': slot,
                'v-table': { template: '<table><slot /></table>' },
                'v-btn': { template: '<button @click="$emit(\'click\')"><slot /></button>' },
            },
        },
    });
}

describe('HarvestPage edit address', () => {
    afterEach(() => replace.mockClear());

    it('opens the form of the harvest in the address', () => {
        const dialog = mountPage({ edit: 'harvest-2' }).findComponent(HarvestEditDialog);

        expect(dialog.props('open')).toBe(true);
        expect(dialog.props('log')).toMatchObject({ id: 'harvest-2' });
    });

    it('opens the form once the harvests arrive after the page', async () => {
        const wrapper = mountPage({ edit: 'harvest-2' }, { arrived: false });
        expect(wrapper.findComponent(HarvestEditDialog).exists()).toBe(false);

        mockLogs.value = HARVESTS;
        await nextTick();

        const dialog = wrapper.findComponent(HarvestEditDialog);
        expect(dialog.props('open')).toBe(true);
        expect(dialog.props('log')).toMatchObject({ id: 'harvest-2' });
    });

    it('drops the address once the form closes, so that a reload does not open it again', async () => {
        const wrapper = mountPage({ edit: 'harvest-2', from: 'finance' });
        expect(replace).not.toHaveBeenCalled();

        wrapper.findComponent(HarvestEditDialog).vm.$emit('update:open', false);
        await nextTick();

        expect(replace).toHaveBeenCalledWith({ query: { from: 'finance' } });
    });

    it('opens nothing for a harvest that is not there', () => {
        expect(mountPage({ edit: 'gone' }).findComponent(HarvestEditDialog).exists()).toBe(false);
    });
});

describe('HarvestPage delete', () => {
    it('says that the fish go back into stock, and deletes nothing when declined', async () => {
        const ask = vi.fn().mockReturnValue(false);
        vi.stubGlobal('confirm', ask);

        await mountPage().find('[data-testid="delete-harvest-1"]').trigger('click');

        expect(ask).toHaveBeenCalledWith(expect.stringContaining("The fish go back into the pond's stock"));
        expect(deleteHarvestLog).not.toHaveBeenCalled();
        vi.unstubAllGlobals();
    });
});
