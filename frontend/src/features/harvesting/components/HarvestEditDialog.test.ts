import { describe, it, expect, vi, beforeEach } from 'vitest';
import { mount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestEditDialog from './HarvestEditDialog.vue';

vi.mock('@tanstack/vue-query', () => ({
    useQueryClient: () => ({ invalidateQueries: vi.fn() }),
}));

vi.mock('../../settings/api/fishTypeService', () => ({
    fishTypeService: {
        useGetAll: () => ({
            data: {
                value: [
                    { id: 'type-1', name: 'Rohu', cultivationType: 'FISH' },
                    { id: 'type-2', name: 'Vannamei', cultivationType: 'SHRIMP' },
                ],
            },
        }),
    },
}));

vi.mock('../../batches/composables/useBatches', () => ({
    useBatches: () => ({
        batches: {
            value: [
                { id: 'batch-1', name: 'Batch 7', status: 'Completed' },
                { id: 'batch-2', name: 'Batch 9', status: 'Active' },
            ],
        },
    }),
}));

const mockUpdate = vi.fn().mockResolvedValue({ id: 'harvest-1' });

vi.mock('../api/harvestLogService', () => ({
    harvestLogService: {
        useGetAll: vi.fn(() => ({ data: { value: [] }, isLoading: { value: false }, error: { value: null }, refetch: vi.fn() })),
        useRecord: vi.fn(() => ({ mutateAsync: vi.fn(), isPending: { value: false } })),
        update: (...args: unknown[]) => mockUpdate(...args),
        delete: vi.fn(),
    },
}));

const stubs = {
    VSelect: {
        template:
            '<select :data-testid="$attrs[\'data-testid\']" :value="modelValue" :disabled="disabled" ' +
            '@change="$emit(\'update:modelValue\', $event.target.value)">' +
            '<option v-for="it in items" :key="it.id" :value="it.id">{{ it.label }}</option></select>' +
            '<button v-if="clearable !== undefined" data-testid="clear" @click="$emit(\'update:modelValue\', null)"></button>',
        props: ['modelValue', 'items', 'label', 'disabled', 'clearable'],
        inheritAttrs: false,
    },
    VDialog: { template: '<div v-if="modelValue"><slot /></div>', props: ['modelValue'] },
    VCard: { template: '<div><slot /></div>' },
    VCardTitle: { template: '<div><slot /></div>' },
    VCardText: { template: '<div><slot /></div>' },
    VDivider: { template: '<div />' },
    VSpacer: { template: '<span />' },
    VRow: { template: '<div><slot /></div>' },
    VCol: { template: '<div><slot /></div>' },
    VAlert: { template: '<div><slot /></div>' },
    VBtn: {
        template: '<button :disabled="disabled" @click="$emit(\'click\')"><slot /></button>',
        props: ['disabled', 'loading', 'icon', 'color', 'block', 'variant', 'density'],
    },
    VTextField: {
        template:
            '<input :data-testid="$attrs[\'data-testid\']" :value="modelValue" :readonly="readonly" ' +
            '@input="$emit(\'update:modelValue\', $event.target.value)" />',
        props: ['modelValue', 'label', 'type', 'readonly'],
        inheritAttrs: false,
    },
    VCheckbox: {
        template:
            '<input type="checkbox" :data-testid="$attrs[\'data-testid\']" :checked="modelValue" ' +
            '@change="$emit(\'update:modelValue\', $event.target.checked)" />',
        props: ['modelValue', 'label'],
        inheritAttrs: false,
    },
};

const baseLog = {
    id: 'harvest-1',
    pondId: 'pond-1',
    fishTypeId: 'type-1',
    batchId: 'batch-1',
    count: 100,
    biomassWeight: 50,
    basicRate: 100,
    commissionRate: 0.2,
    buyer: 'Oceanic Exports',
    date: '2026-01-01',
    isFinal: false,
};

describe('HarvestEditDialog', () => {
    beforeEach(() => {
        setActivePinia(createPinia());
        mockUpdate.mockClear();
    });

    it('shows pond and fish type as read-only', () => {
        const wrapper = mount(HarvestEditDialog, {
            props: { open: true, log: baseLog, pondName: 'Pond A', fishTypeName: 'Rohu' },
            global: { stubs },
        });

        const pondField = wrapper.find('[data-testid="pond-readonly"]');
        const fishTypeField = wrapper.find('[data-testid="fishtype-readonly"]');
        expect((pondField.element as HTMLInputElement).value).toBe('Pond A');
        expect((fishTypeField.element as HTMLInputElement).value).toBe('Rohu');
        expect(pondField.attributes('readonly')).toBeDefined();
    });

    it('allows saving without extra confirmation when isFinal is unchanged', async () => {
        const wrapper = mount(HarvestEditDialog, {
            props: { open: true, log: baseLog, pondName: 'Pond A', fishTypeName: 'Rohu' },
            global: { stubs },
        });

        const saveButton = () => wrapper.find('[data-testid="save-harvest-edit"]');
        expect(saveButton().attributes('disabled')).toBeUndefined();
        await saveButton().trigger('click');

        expect(mockUpdate).toHaveBeenCalledWith('harvest-1', expect.objectContaining({
            pondId: 'pond-1',
            fishTypeId: 'type-1',
        }));
    });

    it('has no commission for shrimp and saves none', async () => {
        const wrapper = mount(HarvestEditDialog, {
            props: { open: true, log: { ...baseLog, fishTypeId: 'type-2' }, pondName: 'Pond A', fishTypeName: 'Vannamei' },
            global: { stubs },
        });

        expect(wrapper.find('[data-testid="commission-rate"]').exists()).toBe(false);
        await wrapper.find('[data-testid="save-harvest-edit"]').trigger('click');

        expect(mockUpdate).toHaveBeenCalledWith('harvest-1', expect.objectContaining({ commissionRate: 0 }));
    });

    it('requires a second confirmation before saving an un-finalize (true -> false)', async () => {
        const finalLog = { ...baseLog, isFinal: true };
        const wrapper = mount(HarvestEditDialog, {
            props: { open: true, log: finalLog, pondName: 'Pond A', fishTypeName: 'Rohu' },
            global: { stubs },
        });

        // Uncheck "Final harvest for this batch" (first checkbox) — now un-finalizing
        const checkboxes = wrapper.findAll('input[type="checkbox"]');
        await checkboxes[0]!.setValue(false);

        const saveButton = () => wrapper.find('[data-testid="save-harvest-edit"]');
        expect(saveButton().attributes('disabled')).toBeDefined();

        const confirmCheckbox = wrapper.find('[data-testid="confirm-unfinalize-checkbox"]');
        expect(confirmCheckbox.exists()).toBe(true);
        await confirmCheckbox.setValue(true);
        expect(saveButton().attributes('disabled')).toBeUndefined();
    });

    function mountDialog(log: typeof baseLog) {
        return mount(HarvestEditDialog, {
            props: { open: true, log, pondName: 'Pond A', fishTypeName: 'Rohu' },
            global: { stubs },
        });
    }

    it('sends a changed date and batch', async () => {
        const wrapper = mountDialog(baseLog);
        const batch = wrapper.find('[data-testid="batch"]');
        expect((batch.element as HTMLSelectElement).value).toBe('batch-1');
        expect(batch.text()).toContain('Batch 7');

        await wrapper.find('[data-testid="date"]').setValue('2025-12-30');
        await batch.setValue('batch-2');
        await wrapper.find('[data-testid="save-harvest-edit"]').trigger('click');

        expect(mockUpdate).toHaveBeenCalledWith('harvest-1',
            expect.objectContaining({ date: '2025-12-30', batchId: 'batch-2' }));
    });

    it('takes a harvest off its batch', async () => {
        const wrapper = mountDialog(baseLog);

        await wrapper.find('[data-testid="clear"]').trigger('click');
        await wrapper.find('[data-testid="save-harvest-edit"]').trigger('click');

        expect(mockUpdate.mock.calls[0]![1].batchId).toBeUndefined();
    });

    it('does not save without a date', async () => {
        const wrapper = mountDialog(baseLog);

        await wrapper.find('[data-testid="date"]').setValue('');

        expect(wrapper.find('[data-testid="save-harvest-edit"]').attributes('disabled')).toBeDefined();
    });

    it('fixes the batch of a final harvest, even while it is being un-finalized', async () => {
        const wrapper = mountDialog({ ...baseLog, isFinal: true });
        const batch = () => wrapper.find('[data-testid="batch"]');
        expect(batch().attributes('disabled')).toBeDefined();

        await wrapper.findAll('input[type="checkbox"]')[0]!.setValue(false);

        expect(batch().attributes('disabled')).toBeDefined();
    });

    it('fixes the batch once the harvest is marked final', async () => {
        const wrapper = mountDialog(baseLog);

        await wrapper.findAll('input[type="checkbox"]')[0]!.setValue(true);

        expect(wrapper.find('[data-testid="batch"]').attributes('disabled')).toBeDefined();
    });
});
