import { customInstance } from '@/api/axios-instance';
import type { Expenditure } from '@/api/generated/model';
import { keycloak } from '@/plugins/keycloak';

/** What finance calls a type, with the words people read. */
const TYPE_LABELS: Record<string, string> = {
  FEED: 'Feed',
  SEED: 'Seed',
  LEASE: 'Lease',
  SALARY: 'Salary',
  SERVICE_COMPANY: 'Service company',
  MEDICINE: 'Medicine and pond treatment',
  POWER: 'Power',
  WATER: 'Water',
  REPAIRS: 'Repairs and maintenance',
  EQUIPMENT: 'Equipment',
  HARVEST: 'Harvest',
  TRANSPORT: 'Transport',
  EMPLOYEE_ADVANCE: 'Employee advance',
  OTHER: 'Other',
};

/** One expense as finance gives it; only what the farm app shows. */
interface FinanceEntry {
  id: string;
  date: string;
  type: string;
  detail: string | null;
  amount: number;
  description: string | null;
  batchId: string | null;
}

export interface ExpenseSummary {
  spent: number;
  settled: number;
  due: number;
  /** Every expense dated after today, paid ones included */
  upcoming: number;
}

interface TokenRoles {
  realm_access?: { roles?: string[] };
  resource_access?: Record<string, { roles?: string[] } | undefined>;
}

const setting = (value: string | undefined) => (value ?? '').trim().replace(/\/+$/, '');
const financeUrl = () => setting(import.meta.env.VITE_FINANCE_URL);
const financeAppUrl = () => setting(import.meta.env.VITE_FINANCE_APP_URL);

/** Whether money is kept in the finance service. Both addresses are needed; without them the farm app keeps it. */
export function isFinanceOn(): boolean {
  return financeUrl() !== '' && financeAppUrl() !== '';
}

/** A page of the finance app, with fields to fill in. Empty ones are left out. */
export function financeAppLink(path: string, fields: Record<string, string | undefined> = {}): string {
  const query = new URLSearchParams();
  Object.entries(fields).forEach(([name, value]) => { if (value) query.set(name, value); });
  return `${financeAppUrl()}${path}${query.size ? `?${query}` : ''}`;
}

/**
 * Whether finance answers this login. It counts the roles on the login itself, from the realm and every client; the
 * role in the menu is only simulated.
 */
export function mayUseFinance(): boolean {
  const token = keycloak.tokenParsed as TokenRoles | undefined;
  const roles = [
    ...(token?.realm_access?.roles ?? []),
    ...Object.values(token?.resource_access ?? {}).flatMap((client) => client?.roles ?? []),
  ];
  return roles.includes('Admin') || roles.includes('Manager');
}

// In the background: the pages say themselves when finance does not answer.
const get = <T>(path: string) => customInstance<T>({
  url: `${financeUrl()}${path}`, method: 'get', background: true, timeout: 15000,
});

export const financeClient = {
  /** Every expense up to today, without what was corrected or cancelled, in the shape the pages know. */
  async entries(): Promise<Expenditure[]> {
    const entries = await get<FinanceEntry[]>('/api/expenses/entries');
    return entries.map((entry) => ({
      id: entry.id,
      date: entry.date,
      category: TYPE_LABELS[entry.type] ?? entry.type,
      macroInvestment: '',
      subType: entry.detail ?? undefined,
      amount: entry.amount,
      description: entry.description ?? undefined,
      batchId: entry.batchId ?? undefined,
    }));
  },

  summary: () => get<ExpenseSummary>('/api/expenses/summary'),
};
