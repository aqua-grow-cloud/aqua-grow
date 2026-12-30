// The finance service's request and response shapes, as its DTOs in finance/src/main/java/.../dto declare them.
// Dates are ISO strings: LocalDate as 'YYYY-MM-DD', Instant as a full timestamp. BigDecimal arrives as a JSON number.

export interface ErrorResponse {
  message: string
  type: 'VALIDATION_ERROR' | 'BUSINESS_ERROR' | 'SYSTEM_ERROR'
  fieldErrors?: Record<string, string>
}

/** The service's ExpenseType, with the words people read. */
export const EXPENSE_TYPES = {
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
} as const
export type ExpenseType = keyof typeof EXPENSE_TYPES

export const PAYMENT_METHODS = {
  CASH: 'Cash',
  UPI: 'PhonePe / UPI',
  BANK: 'Bank transfer',
  OTHER: 'Other',
} as const
export type PaymentMethod = keyof typeof PAYMENT_METHODS

export const EXPENSE_STATUSES = {
  UNPAID: 'Unpaid',
  PART_PAID: 'Part paid',
  PAID: 'Paid',
  UPCOMING: 'Upcoming',
  CANCELLED: 'Cancelled',
} as const
export type ExpenseStatus = keyof typeof EXPENSE_STATUSES

export type ExpenseSource = 'ENTERED' | 'LEASE' | 'SALARY' | 'SERVICE_BILL' | 'ADVANCE' | 'IMPORT'

export interface Expense {
  id: string
  date: string
  type: ExpenseType
  detail: string | null
  amount: number
  /** What is paid, or covered by a recovered advance */
  settled: number
  due: number
  status: ExpenseStatus
  description: string | null
  payee: string | null
  batchId: string | null
  /** Set without an id on expenses read from a file */
  batchName: string | null
  source: ExpenseSource
  sourceId: string | null
  needsReview: boolean
  /** The three labels a copied expense had in the farm app */
  legacyMacro: string | null
  legacyCategory: string | null
  legacySubType: string | null
  createdAt: string
  createdBy: string | null
}

export interface ExpenseRequest {
  date: string
  type: ExpenseType
  detail: string | null
  amount: number
  description: string | null
  payee: string | null
  batchId: string | null
  batchName: string | null
}

export interface CorrectionRequest {
  expense: ExpenseRequest
  reason: string
}

export interface ReasonRequest {
  reason: string
}

export interface ReviewRequest {
  type: ExpenseType
  detail: string | null
}

export interface PaymentRequest {
  date: string
  method: PaymentMethod
  amount: number
}

export interface Payment {
  id: string
  date: string
  method: PaymentMethod
  amount: number
  /** Whether it was taken back */
  reversed: boolean
  /** On a reversal, the payment it takes back */
  reversalOf: string | null
  reason: string | null
  createdAt: string
  createdBy: string | null
}

export interface HistoryEntry {
  id: string
  kind: 'ORIGINAL' | 'REVERSAL' | 'REPLACEMENT'
  date: string
  type: ExpenseType
  amount: number
  description: string | null
  reason: string | null
  createdAt: string
  createdBy: string | null
}

export interface ExpenseDetail {
  expense: Expense
  payments: Payment[]
  history: HistoryEntry[]
}

export interface ExpensePage {
  items: Expense[]
  total: number
  page: number
  size: number
}

export interface ExpenseSummary {
  spent: number
  settled: number
  due: number
  /** Every expense dated after today, whatever the period, paid ones included */
  upcoming: number
}

export interface ImportResult {
  imported: number
}

/** A batch of the farm's api; only what finance reads. */
export interface Batch {
  id: string
  name: string
  /** 'Completed' once all its fish are harvested */
  status: string
}

/** A pond of the farm's api; only what finance reads. */
export interface Pond {
  id: string
  name: string
}

export const LEASE_STATUSES = { UPCOMING: 'Not started', RUNNING: 'Running', ENDED: 'Ended' } as const
export type LeaseStatus = keyof typeof LEASE_STATUSES

export interface Instalment {
  id: string
  /** What it costs and what is paid; cancelled if the lease ended before it was due */
  expense: Expense
}

export interface Lease {
  id: string
  owner: string
  /** With their names at the time */
  ponds: Pond[]
  acres: number
  /** For a year; null if one sum was agreed */
  ratePerAcre: number | null
  start: string
  /** The last day, earlier than first agreed if the lease was ended early */
  end: string
  endReason: string | null
  endedBy: string | null
  status: LeaseStatus
  /** What the instalments that were not cancelled add up to */
  total: number
  settled: number
  /** The rest of the total, whenever it falls due */
  due: number
  /** In the order they fall due */
  instalments: Instalment[]
  createdAt: string
  createdBy: string | null
}

export interface InstalmentRequest {
  dueDate: string
  amount: number
  batchId: string | null
  batchName: string | null
}

export interface LeaseRequest {
  owner: string
  ponds: Pond[]
  acres: number
  ratePerAcre: number | null
  total: number
  start: string
  end: string
  instalments: InstalmentRequest[]
  /** A copied lease expense whose place the lease takes */
  replacesExpenseId: string | null
}

export interface ConfirmedLease {
  lease: Lease
  /** What looks wrong but was recorded all the same */
  warnings: string[]
}

export interface EndLeaseRequest {
  end: string
  reason: string
}

export interface InstalmentCorrectionRequest {
  /** The instalment's expense as it was shown, so that a correction made meanwhile is not undone */
  expenseId: string
  instalment: InstalmentRequest
  reason: string
}

/** One way of paying a worker, from a month on. */
export interface Arrangement {
  /** 'YYYY-MM' */
  fromMonth: string
  /** Null for a worker paid directly */
  companyId: string | null
  companyName: string | null
}

export interface Employee {
  id: string
  name: string
  role: string | null
  monthlySalary: number
  joinedOn: string | null
  /** The last day of work, if it is known */
  leftOn: string | null
  whatsappNumber: string | null
  /** What the worker still owes the farm */
  advanceBalance: number
  /** The earliest first; paid directly before the first one */
  arrangements: Arrangement[]
  version: number
}

export interface EmployeeRequest {
  name: string
  role: string | null
  monthlySalary: number
  joinedOn: string | null
  leftOn: string | null
  whatsappNumber: string | null
  /** For a new worker: the company they are paid through, or null */
  companyId: string | null
  /** For a change: the version that was looked at */
  version: number | null
}

export interface ArrangementRequest {
  fromMonth: string
  companyId: string | null
}

export interface WriteOffRequest {
  amount: number
  reason: string
}

export const ADVANCE_KINDS = { GIVEN: 'Given', RECOVERED: 'Kept back from pay', WRITTEN_OFF: 'Written off' } as const

export interface Advance {
  id: string
  kind: keyof typeof ADVANCE_KINDS
  /** Less than zero when it lowers what the worker owes */
  amount: number
  date: string
  method: PaymentMethod | null
  /** Given before finance kept the records */
  preSwitchover: boolean
  reason: string | null
  takenBack: boolean
  /** Whether it takes another entry back */
  reversal: boolean
  createdAt: string
  createdBy: string | null
}

/** One worker in one month. */
export interface PayMonthLine {
  employeeId: string
  name: string
  role: string | null
  monthlySalary: number
  advanceBalance: number
  /** Null for a worker paid directly */
  companyId: string | null
  companyName: string | null
  /** Whether a pay slip or a bill already pays for the month */
  covered: boolean
}

export interface Payslip {
  id: string
  employeeId: string
  employeeName: string
  month: string
  base: number
  bonus: number
  recovered: number
  /** No more once it is cancelled: the month can then be paid again */
  coversMonth: boolean
  /** What it cost and what is paid; cancelled with the slip. None if copied from the farm app, as an expense of its own */
  expense: Expense | null
}

export interface PayRunRequest {
  month: string
  lines: { employeeId: string; base: number; bonus: number; recover: number }[]
  batchId: string | null
  batchName: string | null
  /** Null while the pay is still owed */
  paid: { date: string; method: PaymentMethod } | null
}

export interface ServiceCompany {
  id: string
  name: string
  phone: string | null
}

export interface ServiceCompanyRequest {
  name: string
  phone: string | null
}

export interface ServiceBill {
  id: string
  companyId: string
  companyName: string
  month: string
  lines: { employeeId: string; employeeName: string; amount: number }[]
  /** What the bill costs beyond its workers */
  fee: number
  /** What it costs in all and what is paid; cancelled with the bill */
  expense: Expense
}

export interface ServiceBillRequest {
  companyId: string
  month: string
  lines: { employeeId: string; amount: number }[]
  fee: number | null
  batchId: string | null
  batchName: string | null
  /** What was paid at once, or null */
  paid: PaymentRequest | null
}

export interface BillCorrectionRequest {
  /** The bill's expense as it was shown, so that a correction made meanwhile is not undone */
  expenseId: string
  bill: ServiceBillRequest
  reason: string
}

/** Something the farm still has to do. */
export type Todo =
  /** With the names of the ponds that are not rented for longer */
  | { kind: 'LEASE_ENDING'; leaseId: string; ponds: string[]; endsOn: string }
  | { kind: 'BILL_MISSING'; companyId: string; companyName: string; month: string }
  | { kind: 'PAY_NOT_CONFIRMED'; month: string; workers: number }

/** One harvest as a sale. */
export interface Sale {
  id: string
  date: string | null
  buyer: string | null
  batchId: string | null
  pondId: string | null
  weightKg: number | null
  amount: number
  paid: number
  /** What it is worth less what is paid: negative when overpaid */
  due: number
  status: SaleStatus
}

export const SALE_STATUSES = {
  UNPAID: 'Unpaid',
  PART_PAID: 'Part-paid',
  PAID: 'Paid',
  OVERPAID: 'Overpaid',
} as const
export type SaleStatus = keyof typeof SALE_STATUSES

/** Money a buyer paid for one harvest; negative when it was given back. */
export interface SalePayment extends Payment {
  harvestId: string
}

export interface SaleDetail {
  sale: Sale
  /** As recorded, the oldest first, reversals included */
  payments: SalePayment[]
}

export interface SaleSummary {
  /** By harvest date within the period */
  sold: number
  /** By payment date within the period */
  received: number
  /** For harvests of every date */
  owed: number
}

export interface SaleTodo {
  /** How many sales are unpaid or part-paid */
  open: number
  owed: number
  /** Standing payments whose harvest no longer exists */
  withoutHarvest: SalePayment[]
}

export interface PayInFullRequest {
  harvestIds: string[]
  method: PaymentMethod
  /** Null for each harvest's own date */
  date: string | null
  /** The sum the person confirmed; another one records nothing */
  expectedTotal: number
}

/** The amounts of every sale in the list, all pages. */
export interface SaleTotals {
  sold: number
  paid: number
  /** Only what is still due: an overpaid sale lowers nobody else's debt */
  owed: number
}

/** One page of the list, newest first; the total and totals cover every page. */
export interface SalePage {
  items: Sale[]
  total: number
  page: number
  size: number
  totals: SaleTotals
}
