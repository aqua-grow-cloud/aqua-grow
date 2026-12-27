import type { Employee, PayMonthLine, Payslip, ServiceBill } from '@/api/types'
import { expense } from './expenses'

/** A supervisor on 40,000 a month, paid directly, who owes nothing, unless told otherwise. */
export function employee(id: string, name: string, partial: Partial<Employee> = {}): Employee {
  return {
    id, name, role: 'Supervisor', monthlySalary: 40000, joinedOn: null, leftOn: null, whatsappNumber: null,
    advanceBalance: 0, arrangements: [], version: 0, ...partial,
  }
}

export function monthLine(employeeId: string, name: string, partial: Partial<PayMonthLine> = {}): PayMonthLine {
  return {
    employeeId, name, role: 'Supervisor', monthlySalary: 40000, advanceBalance: 0, companyId: null, companyName: null,
    covered: false, ...partial,
  }
}

/** Ravi's December: 40,000 and 2,000 bonus, of which 5,000 was kept back. */
export function payslip(id: string, partial: Partial<Payslip> = {}): Payslip {
  return {
    id, employeeId: 'w1', employeeName: 'Ravi', month: '2026-12', base: 40000, bonus: 2000, recovered: 5000, coversMonth: true,
    expense: expense(`e-${id}`, { type: 'SALARY', source: 'SALARY', sourceId: id, amount: 42000, settled: 5000 }),
    ...partial,
  }
}

/** December's bill of Sample Services for Asha and Bala, with a fee, not paid. */
export function serviceBill(id: string, partial: Partial<ServiceBill> = {}): ServiceBill {
  return {
    id, companyId: 'c1', companyName: 'Sample Services', month: '2026-12',
    lines: [
      { employeeId: 'a', employeeName: 'Asha', amount: 25000 }, { employeeId: 'b', employeeName: 'Bala', amount: 35000 },
    ],
    fee: 5000,
    expense: expense(`e-${id}`, {
      type: 'SERVICE_COMPANY', source: 'SERVICE_BILL', sourceId: id, amount: 65000, settled: 0,
      payee: 'Sample Services', date: '2026-12-27',
    }),
    ...partial,
  }
}
