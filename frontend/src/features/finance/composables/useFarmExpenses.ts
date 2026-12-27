import { useQuery } from '@tanstack/vue-query';
import { computed, type Ref } from 'vue';
import { useAquaStore } from '@/stores/useAquaStore';
import type { Expenditure } from '@/api/generated/model';
import { expenditureService } from '../api/expenditureService';
import { type ExpenseSummary, financeClient, isFinanceOn, mayUseFinance } from '../api/financeClient';

interface FarmExpenses {
  expenses: Ref<Expenditure[]>;
  /** Only from finance */
  summary: Ref<ExpenseSummary | null>;
  /** Finance did not answer: show no figure that needs expenses */
  unavailable: Ref<boolean>;
  isLoading: Ref<boolean>;
  retry: () => Promise<void>;
}

/** The farm's expenses, from finance once it keeps them, else from the farm app's own records. */
export function useFarmExpenses(): FarmExpenses {
  return isFinanceOn() ? fromFinance() : fromFarmApp();
}

function fromFinance(): FarmExpenses {
  const store = useAquaStore();
  const enabled = computed(() => store.isManager && mayUseFinance());
  const shared = {
    enabled,
    retry: 1,
    // Without a connection, fail and say so instead of waiting
    networkMode: 'always' as const,
  };
  const entries = useQuery({ queryKey: ['finance', 'entries'], queryFn: financeClient.entries, ...shared });
  const summary = useQuery({ queryKey: ['finance', 'summary'], queryFn: financeClient.summary, ...shared });
  const unavailable = computed(() => entries.isError.value || summary.isError.value);

  return {
    expenses: computed(() => entries.data.value ?? []),
    summary: computed(() => summary.data.value ?? null),
    unavailable,
    // Not the queries' own isLoading, which is false while a retry waits for the tab to be looked at
    isLoading: computed(() => enabled.value && !unavailable.value && (!entries.data.value || !summary.data.value)),
    retry: async () => { await Promise.all([entries.refetch(), summary.refetch()]); },
  };
}

function fromFarmApp(): FarmExpenses {
  const { data, isLoading, refetch } = expenditureService.useGetAll();
  return {
    expenses: computed(() => (data.value as Expenditure[] | undefined) ?? []),
    summary: computed(() => null),
    unavailable: computed(() => false),
    isLoading,
    retry: async () => { await refetch(); },
  };
}
