import { useQuery } from '@tanstack/vue-query'
import type { Ref } from 'vue'

import { sendKeyed } from '@/api/client'
import type { Advance, Employee, PayMonthLine, Payslip } from '@/api/types'
import { ALL, get } from '../../expenses/api/expensesApi'

const EMPLOYEES = '/api/employees'

const path = (id: string, action = '') => `${EMPLOYEES}/${encodeURIComponent(id)}${action}`

/** The form that confirms pay runs, under which its unanswered writes are kept, by month */
export const CONFIRM = 'pay-runs.confirm'

export const confirmPayRun = (key: string, body: string) =>
  sendKeyed<{ payslips: Payslip[] }>('post', '/api/pay-runs', key, body)

export const cancelPayslip = (id: string) => (key: string, body: string) =>
  sendKeyed<Payslip>('post', `/api/payslips/${encodeURIComponent(id)}/cancel`, key, body)

export const addEmployee = (key: string, body: string) => sendKeyed<Employee>('post', EMPLOYEES, key, body)

export const changeEmployee = (id: string) => (key: string, body: string) =>
  sendKeyed<Employee>('put', path(id), key, body)

export const arrangePay = (id: string) => (key: string, body: string) =>
  sendKeyed<Employee>('post', path(id, '/arrangement'), key, body)

export const giveAdvance = (id: string) => (key: string, body: string) =>
  sendKeyed<Employee>('post', path(id, '/advances'), key, body)

export const writeOffAdvance = (id: string) => (key: string, body: string) =>
  sendKeyed<Employee>('post', path(id, '/write-off'), key, body)

export const takeBackAdvance = (id: string) => (key: string, body: string) =>
  sendKeyed<Employee>('post', `/api/advances/${encodeURIComponent(id)}/reverse`, key, body)

// Pay and advances change together with expenses, so their queries are refreshed with those

export function useEmployees() {
  return useQuery({ queryKey: [...ALL, 'employees'], queryFn: () => get<Employee[]>(EMPLOYEES) })
}

export function useAdvances(employeeId: string) {
  return useQuery({
    queryKey: [...ALL, 'advances', employeeId], queryFn: () => get<Advance[]>(path(employeeId, '/advances')),
  })
}

export function usePayslips(employeeId: string) {
  return useQuery({
    queryKey: [...ALL, 'payslips', employeeId], queryFn: () => get<Payslip[]>('/api/payslips', { employeeId }),
  })
}

/** Everyone who worked in the month, also through a company, and whether they are paid for it. */
export function usePayMonth(month: Ref<string>) {
  return useQuery({
    queryKey: [...ALL, 'pay-month', month],
    queryFn: () => get<PayMonthLine[]>('/api/pay-runs', { month: month.value }),
  })
}
