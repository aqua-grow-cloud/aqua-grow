export const NEW_BILL = '/service-companies/bills/new'

/** The form for the bill of this company and month. */
export const billForm = (companyId: string, month: string) =>
  `${NEW_BILL}?company=${encodeURIComponent(companyId)}&month=${encodeURIComponent(month)}`

export const correctionForm = (billId: string) => `/service-companies/bills/${encodeURIComponent(billId)}/correct`
