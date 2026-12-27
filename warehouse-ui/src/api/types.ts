// The warehouse service's request and response shapes, as its DTOs in warehouse/src/main/java/.../dto declare them.
// Dates are ISO strings: LocalDate as 'YYYY-MM-DD', YearMonth as 'YYYY-MM', Instant as a full timestamp.
// BigDecimal arrives as a JSON number.

export interface ErrorResponse {
  message: string
  type: 'VALIDATION_ERROR' | 'BUSINESS_ERROR' | 'SYSTEM_ERROR'
  fieldErrors?: Record<string, string>
}

// --- Companies ---

export type CompanyStatus = 'REQUESTED' | 'REJECTED' | 'ENROLLED' | 'ACTIVE' | 'SUSPENDED'

export interface Company {
  companyId: string
  name: string
  status: CompanyStatus
}

export interface EnrolCompanyRequest {
  companyId: string
  name: string
}

// --- Access requests ---

export type AccessStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'REVOKED' | 'CLOSED'

/** A batch's access. It never carries the feed token: tokenIssued only says whether Aqua Grow collected one. */
export interface Access {
  id: string
  companyId: string
  companyName: string | null
  accountId: string
  batchId: string
  batchName: string
  pondNames: string[]
  requestedFeedTypes: string[]
  expectedKgPerDay: number
  requestedFrom: string
  requestedTo: string
  feedTypes: string[]
  maxKgPerDay: number | null
  validFrom: string | null
  validTo: string | null
  status: AccessStatus
  expired: boolean
  tokenIssued: boolean
  createdAt: string
  decidedAt: string | null
  /** Feeding can be entered now, late entry included. */
  drawable?: boolean
  /** The farm can ask to extend or widen it. */
  changeable?: boolean
}

export interface AccessApproval {
  feedTypes: string[]
  maxKgPerDay: number
  validFrom: string
  validTo: string
}

export type AccessChangeStatus = 'PENDING' | 'APPROVED' | 'DECLINED' | 'REPLACED' | 'CANCELLED'

/** A farm's request to extend or widen an approved access. Current: what the access is, or was when decided. */
export interface AccessChange {
  id: string
  accessId: string
  companyId: string
  companyName: string | null
  batchId: string
  batchName: string
  pondNames: string[]
  currentFeedTypes: string[]
  currentMaxKgPerDay: number
  currentValidTo: string
  askedFeedTypes: string[]
  askedMaxKgPerDay: number
  askedValidTo: string
  grantedFeedTypes: string[] | null
  grantedMaxKgPerDay: number | null
  grantedValidTo: string | null
  status: AccessChangeStatus
  createdAt: string
  decidedAt: string | null
}

export interface AccessChangeApproval {
  feedTypes: string[]
  maxKgPerDay: number
  validTo: string
}

// --- Usage ---

export interface UsageRow {
  companyId: string
  companyName: string | null
  batchId: string
  batchName: string | null
  /** 'YYYY-MM' */
  month: string
  feedType: string
  netKg: number
}

// --- Stock ---

export interface StockItem {
  id: string
  feedType: string
  onHandKg: number
  sellingPrice: number | null
  threshold: number | null
}

export type MovementType = 'RECEIPT' | 'ADJUSTMENT' | 'ISSUE' | 'RETURN'

export interface StockMovement {
  id: string
  feedType: string
  deltaKg: number
  balanceKg: number
  type: MovementType
  reference: string | null
  createdAt: string
}

export interface StockAdjustmentRequest {
  feedType: string
  deltaKg: number
  reason: string
}

/** Replaces both; a field left null clears it. */
export interface StockSettingsRequest {
  sellingPrice: number | null
  threshold: number | null
}

export interface Reservation {
  companyId: string
  companyName: string | null
  stockItemId: string
  feedType: string
  reservedKg: number
}

/** Sets how much of a feed type is held for a company; zero releases it. */
export interface ReservationRequest {
  companyId: string
  feedType: string
  kg: number
}

// --- Procurement ---

export type OrderStatus = 'PENDING' | 'CONFIRMED' | 'RECEIVED' | 'CANCELLED'
export type PaymentStatus = 'UNPAID' | 'PAID' | 'PARTIAL'

export interface PurchaseOrder {
  id: string
  supplierId: string
  feedType: string
  quantity: number
  pricePerKg: number
  status: OrderStatus
  paymentStatus: PaymentStatus
  orderDate: string
  confirmationDate: string | null
  receivedDate: string | null
  notes: string | null
}

export interface PurchaseOrderRequest {
  supplierId: string
  feedType: string
  quantity: number
  pricePerKg: number
  notes: string | null
}

/** The link and number are null when the supplier has no phone number. */
export interface OrderMessage {
  message: string
  whatsappLink: string | null
  phoneNumber: string | null
}

export interface Supplier {
  id: string
  name: string
  phone: string | null
  whatsappNumber: string | null
  email: string | null
  address: string | null
  externalId: string | null
  feedTypes: string[]
  orderTemplate: string | null
}

export type SupplierRequest = Omit<Supplier, 'id'>
