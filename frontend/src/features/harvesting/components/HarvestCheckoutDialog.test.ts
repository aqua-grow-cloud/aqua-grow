import { describe, it, expect, vi, beforeEach } from 'vitest';
import { mount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestCheckoutDialog from './HarvestCheckoutDialog.vue';

vi.mock('@tanstack/vue-query', () => ({
    useQueryClient: () => ({ invalidateQueries: vi.fn() }),
    useQuery: () => ({ data: { value: [] }, isLoading: { value: false } }),
}));

vi.mock('../../ponds/composables/usePonds', () => ({
    usePonds: () => ({
        ponds: { value: [{ id: 'pond-1', name: 'Pond 1', currentBatchId: 'batch-1' }] },
    }),
}));

vi.mock('../api/fishStockService', () => ({
    fishStockService: {
        useAvailableStock: () => ({
            data: {
                value: [
                    { fishTypeId: 'type-1', fishTypeName: 'Rohu', availableCount: 50 },
                ],
            },
            isLoading: { value: false },
        }),
    },
}));

vi.mock('../api/harvestLogService', () => ({
    harvestLogService: {
        useRecord: () => ({
            mutateAsync: vi.fn().mockResolvedValue({ id: 'harvest-1' }),
            isPending: { value: false },
        }),
    },
}));

const stubs = {
    VDialog: { template: '<div v-if="modelValue"><slot /></div>', props: ['modelValue'] },
    VCard: { template: '<div><slot /></div>' },
    VCardTitle: { template: '<div><slot /></div>' },
    VCardText: { template: '<div><slot /></div>' },
    VDivider: { template: '<div />' },
    VSpacer: { template: '<span />' },
    VRow: { template: '<div><slot /></div>' },
    VCol: { template: '<div><slot /></div>' },
    VListItem: { template: '<div><slot /></div>' },
    VAlert: { template: '<div><slot /></div>' },
    VBtn: {
        template: '<button :disabled="disabled" @click="$emit(\'click\')"><slot /></button>',
        props: ['disabled', 'loading', 'color', 'variant', 'icon', 'block'],
    },
    VSelect: {
        template:
            '<select :value="modelValue" @change="$emit(\'update:modelValue\', $event.target.value)">' +
            '<option v-for="it in items" :key="itemKey(it)" :value="itemKey(it)">{{ itemLabel(it) }}</option></select>',
        props: ['modelValue', 'items', 'itemTitle', 'itemValue', 'label'],
        methods: {
            itemKey(this: { itemValue: string }, it: string | Record<string, string>): string {
                return typeof it === 'object' ? (it[this.itemValue] ?? '') : it;
            },
            itemLabel(this: { itemTitle: string }, it: string | Record<string, string>): string {
                return typeof it === 'object' ? (it[this.itemTitle] ?? '') : it;
            },
        },
    },
    VTextField: {
        template: '<input :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />',
        props: ['modelValue', 'label', 'type'],
    },
    VCheckbox: {
        template:
            '<input type="checkbox" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked)" />',
        props: ['modelValue', 'label'],
    },
};

async function mountOpenAtFishTypeStep() {
    const wrapper = mount(HarvestCheckoutDialog, {
        props: { open: true },
        global: { stubs },
    });

    // Step 1 -> select pond -> Next
    await wrapper.find('select').setValue('pond-1');
    await wrapper.findAll('button').find((b) => b.text() === 'Next')!.trigger('click');
    return wrapper;
}

describe('HarvestCheckoutDialog', () => {
    beforeEach(() => {
        setActivePinia(createPinia());
    });

    it('flags an over-stock request and disables proceeding to preview', async () => {
        const wrapper = await mountOpenAtFishTypeStep();

        // Step 2: pick the fish type, enter a count above the available 50
        const selects = wrapper.findAll('select');
        await selects[selects.length - 1]!.setValue('type-1');
        const inputs = wrapper.findAll('input');
        await inputs[0]!.setValue(999); // count

        expect(wrapper.find('[data-testid="over-stock-alert"]').exists()).toBe(true);
        const nextButtons = wrapper.findAll('button').filter((b) => b.text() === 'Next');
        expect(nextButtons[nextButtons.length - 1]!.attributes('disabled')).toBeDefined();
    });

    it('requires the second confirmation checkbox before submitting a final harvest', async () => {
        const wrapper = await mountOpenAtFishTypeStep();

        const selects = wrapper.findAll('select');
        await selects[selects.length - 1]!.setValue('type-1');
        const inputs = wrapper.findAll('input');
        await inputs[0]!.setValue(10); // count
        await inputs[1]!.setValue(5); // biomassWeight
        await inputs[2]!.setValue(100); // basicRate

        await wrapper.findAll('button').find((b) => b.text() === 'Next')!.trigger('click'); // -> step 3

        const submitButton = () => wrapper.findAll('button').find((b) => b.text() === 'Submit Harvest')!;
        expect(submitButton().attributes('disabled')).toBeUndefined(); // not final yet, allowed

        const checkboxes = wrapper.findAll('input[type="checkbox"]');
        await checkboxes[0]!.setValue(true); // "mark as final harvest"
        expect(submitButton().attributes('disabled')).toBeDefined(); // now blocked pending second confirmation

        const confirmCheckbox = wrapper.find('[data-testid="confirm-final-checkbox"]');
        expect(confirmCheckbox.exists()).toBe(true);
        await confirmCheckbox.setValue(true);
        expect(submitButton().attributes('disabled')).toBeUndefined();
    });
});
