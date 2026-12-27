import type { Expense, Lease } from '@/api/types'
import { expense } from './expenses'

/** The expense of one instalment, unpaid and in the future unless told otherwise. */
export function instalment(id: string, date: string, partial: Partial<Expense> = {}) {
  return {
    id,
    expense: expense(`e-${id}`, {
      date, type: 'LEASE', source: 'LEASE', sourceId: id, amount: 592350, settled: 0, status: 'UPCOMING',
      payee: 'K. Rao', description: 'Pond 1, Pond 2', ...partial,
    }),
  }
}

/** K. Rao's lease of ponds 1 and 2 for 2027, in two halves, unless told otherwise. */
export function lease(id: string, partial: Partial<Lease> = {}): Lease {
  return {
    id, owner: 'K. Rao', ponds: [{ id: 'p1', name: 'Pond 1' }, { id: 'p2', name: 'Pond 2' }], acres: 10.77,
    ratePerAcre: 110000, start: '2027-01-01', end: '2027-12-31', endReason: null, endedBy: null, status: 'UPCOMING',
    total: 1184700, settled: 0, due: 1184700,
    instalments: [instalment('i1', '2027-01-01'), instalment('i2', '2027-07-01')],
    createdAt: '2026-12-27T06:00:00Z', createdBy: 'ravi', ...partial,
  }
}
