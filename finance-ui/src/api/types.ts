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
}
