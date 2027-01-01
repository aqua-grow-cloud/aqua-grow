import { describe, it, expect, vi, beforeEach } from 'vitest';
import { mount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import HarvestCheckoutDialog from './HarvestCheckoutDialog.vue';

const fishTypes = vi.hoisted(() => ({
    value: undefined as { id: string; name: string; cultivationType: string }[] | undefined,
}));
type TestBatch = {
    id: string; name?: string; stockingDate: string; status: string;
    fishSeeds: { pondId: string; fishTypeId: string; status: string }[];
};
const batches = vi.hoisted(() => ({ value: undefined as TestBatch[] | undefined }));
const mutateAsync = vi.hoisted(() => vi.fn().mockResolvedValue({ id: 'harvest-1' }));

vi.mock('@tanstack/vue-query', () => ({
    useQueryClient: () => ({ invalidateQueries: vi.fn() }),
    useQuery: () => ({ data: { value: [] }, isLoading: { value: false } }),
}));

vi.mock('../../ponds/composables/usePonds', () => ({
    usePonds: () => ({
        ponds: { value: [{ id: 'pond-1', name: 'Pond 1', currentBatchId: 'batch-1' }] },
    }),
}));

vi.mock('../../batches/composables/useBatches', () => ({
    useBatches: () => ({ batches }),
}));

vi.mock('../../settings/api/fishTypeService', () => ({
    fishTypeService: {
        useGetAll: () => ({ data: fishTypes }),
    },
}));

vi.mock('../api/fishStockService', () => ({
    fishStockService: {
        useAvailableStock: () => ({
            data: {
                value: [
                    { fishTypeId: 'type-1', fishTypeName: 'Rohu', availableCount: 50 },
                    { fishTypeId: 'type-2', fishTypeName: 'Vannamei', availableCount: 800 },
                ],
            },
            isLoading: { value: false },
        }),
    },
}));

vi.mock('../api/harvestLogService', () => ({
    harvestLogService: {
        useRecord: () => ({
            mutateAsync,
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

/** An active batch with active fish of the given types in pond-1. */
function batch(id: string, name: string | undefined, ...fishTypeIds: string[]): TestBatch {
    return {
        id, name, stockingDate: '2026-07-07', status: 'Active',
        fishSeeds: fishTypeIds.map((fishTypeId) => ({ pondId: 'pond-1', fishTypeId, status: 'Active' })),
    };
}

describe('HarvestCheckoutDialog', () => {
    beforeEach(() => {
        setActivePinia(createPinia());
        mutateAsync.mockClear();
        batches.value = [batch('batch-1', 'Newest', 'type-1', 'type-2')];
        fishTypes.value = [
            { id: 'type-1', name: 'Rohu', cultivationType: 'FISH' },
            { id: 'type-2', name: 'Vannamei', cultivationType: 'SHRIMP' },
        ];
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

    async function pickFishType(wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>, id: string) {
        const selects = wrapper.findAll('select');
        await selects[selects.length - 1]!.setValue(id);
    }

    async function review(wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>) {
        const inputs = wrapper.findAll('input');
        await inputs[0]!.setValue(10); // count
        await inputs[1]!.setValue(20); // biomassWeight
        await inputs[2]!.setValue(100); // basicRate
        await wrapper.findAll('button').find((b) => b.text() === 'Next')!.trigger('click');
        return wrapper.find('[data-testid="harvest-preview"]').text();
    }

    const countValue = (wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>) =>
        (wrapper.findAll('input')[0]!.element as HTMLInputElement).value;

    it('fills the count with what is available for the chosen fish type', async () => {
        const wrapper = await mountOpenAtFishTypeStep();

        await pickFishType(wrapper, 'type-1');
        expect(countValue(wrapper)).toBe('50');

        await wrapper.findAll('input')[0]!.setValue(10);
        await pickFishType(wrapper, 'type-2');
        expect(countValue(wrapper)).toBe('800');
    });

    it('shows the 5% discount and the commission when reviewing fish', async () => {
        const wrapper = await mountOpenAtFishTypeStep();
        await pickFishType(wrapper, 'type-1');

        const text = await review(wrapper);

        expect(text).toContain('Discount (5%)-1.00 kg');
        expect(text).toContain('Weight after discount19.00 kg');
        expect(text).toContain('Commission (0.2%)-₹3.80');
        expect(text).toContain('₹1896.20');
    });

    // Without the type the review cannot tell shrimp from fish, so it must not be shown
    it('does not go to review before the fish types have loaded', async () => {
        fishTypes.value = undefined;
        const wrapper = await mountOpenAtFishTypeStep();
        await pickFishType(wrapper, 'type-2');
        const inputs = wrapper.findAll('input');
        await inputs[1]!.setValue(20); // biomassWeight
        await inputs[2]!.setValue(100); // basicRate

        const next = wrapper.findAll('button').find((b) => b.text() === 'Next')!;
        expect(next.attributes('disabled')).toBeDefined();
    });

    it('takes no discount or commission for shrimp', async () => {
        mutateAsync.mockClear();
        const wrapper = await mountOpenAtFishTypeStep();
        await pickFishType(wrapper, 'type-2');
        expect(wrapper.findAll('input')).toHaveLength(4); // count, weight, rate, buyer: no commission

        const text = await review(wrapper);
        expect(text).not.toContain('Discount');
        expect(text).not.toContain('Commission');
        expect(text).toContain('₹2000.00');

        await wrapper.findAll('button').find((b) => b.text() === 'Submit Harvest')!.trigger('click');
        expect(mutateAsync).toHaveBeenCalledWith({ data: expect.objectContaining({ commissionRate: 0 }) });
    });

    it('records an early-morning harvest under the day it is in India', async () => {
        vi.useFakeTimers({ now: new Date('2026-12-31T20:25:00Z'), toFake: ['Date'] });
        try {
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');
            await review(wrapper);
            await wrapper.findAll('button').find((b) => b.text() === 'Submit Harvest')!.trigger('click');
        } finally {
            vi.useRealTimers();
        }

        expect(mutateAsync).toHaveBeenCalledWith({ data: expect.objectContaining({ date: '2027-01-01' }) });
    });

    describe('the batch', () => {
        const batchSelect = (wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>) =>
            wrapper.find('[data-testid="batch"]');
        const next = (wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>) =>
            wrapper.findAll('button').find((b) => b.text() === 'Next')!;

        async function submit(wrapper: Awaited<ReturnType<typeof mountOpenAtFishTypeStep>>) {
            await wrapper.findAll('button').find((b) => b.text() === 'Submit Harvest')!.trigger('click');
        }

        it('is the one that holds the fish, not the newest of the pond', async () => {
            batches.value = [batch('batch-old', 'July', 'type-1'), batch('batch-1', 'Newest', 'type-2')];
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');

            expect(batchSelect(wrapper).exists()).toBe(false);
            expect(await review(wrapper)).toContain('BatchJuly');
            await submit(wrapper);

            expect(mutateAsync).toHaveBeenCalledWith({ data: expect.objectContaining({ batchId: 'batch-old' }) });
        });

        it('has to be chosen when two active batches hold the fish', async () => {
            batches.value = [batch('batch-old', 'July', 'type-1'), batch('batch-1', 'Newest', 'type-1')];
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');
            await review(wrapper).catch(() => undefined); // fills the fields; there is no review yet

            expect(wrapper.find('[data-testid="harvest-preview"]').exists()).toBe(false);
            expect(next(wrapper).attributes('disabled')).toBeDefined();

            await batchSelect(wrapper).setValue('batch-old');
            await next(wrapper).trigger('click');
            await submit(wrapper);

            expect(mutateAsync).toHaveBeenCalledWith({ data: expect.objectContaining({ batchId: 'batch-old' }) });
        });

        it('is asked again for another fish type', async () => {
            batches.value = [
                batch('batch-old', 'July', 'type-1', 'type-2'), batch('batch-1', 'Newest', 'type-1', 'type-2')];
            const wrapper = await mountOpenAtFishTypeStep();
            await wrapper.findAll('select')[0]!.setValue('type-1');
            await batchSelect(wrapper).setValue('batch-old');
            await wrapper.findAll('select')[0]!.setValue('type-2');
            await review(wrapper).catch(() => undefined);

            expect(next(wrapper).attributes('disabled')).toBeDefined();
        });

        it('leaves out finished batches, other ponds and harvested fish', async () => {
            const finished = { ...batch('finished', 'Finished', 'type-1'), status: 'Completed' };
            const elsewhere = batch('elsewhere', 'Elsewhere', 'type-1');
            elsewhere.fishSeeds[0]!.pondId = 'pond-2';
            const harvested = batch('harvested', 'Harvested', 'type-1', 'type-2');
            harvested.fishSeeds[0]!.status = 'Harvested';
            batches.value = [finished, elsewhere, harvested, batch('batch-old', undefined, 'type-1')];
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');

            expect(batchSelect(wrapper).exists()).toBe(false);
            expect(await review(wrapper)).toContain('Batch2026-07-07');
        });

        it('is chosen from all batches of the pond when none holds the fish any more', async () => {
            batches.value = [batch('batch-old', 'July', 'type-2'), batch('batch-1', 'Newest', 'type-2')];
            const wrapper = await mountOpenAtFishTypeStep();
            await wrapper.findAll('select')[0]!.setValue('type-1');

            expect(batchSelect(wrapper).findAll('option').map((o) => o.text())).toEqual(['July', 'Newest']);
        });

        it('stays the one of the pond when no batch is active there', async () => {
            batches.value = [];
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');
            await review(wrapper);
            await submit(wrapper);

            expect(mutateAsync).toHaveBeenCalledWith({ data: expect.objectContaining({ batchId: 'batch-1' }) });
        });

        it('blocks the review until the batches have loaded', async () => {
            batches.value = undefined;
            const wrapper = await mountOpenAtFishTypeStep();
            await pickFishType(wrapper, 'type-1');
            await review(wrapper).catch(() => undefined);

            expect(next(wrapper).attributes('disabled')).toBeDefined();
        });
    });
});
