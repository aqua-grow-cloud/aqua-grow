const FINANCE_ROLES = ['Admin', 'Manager']

export interface FinanceClaims {
  realm_access?: { roles?: string[] }
  resource_access?: Record<string, { roles?: string[] } | undefined>
  /** On the login of a branch: the main account it belongs to. */
  parent_tenant_id?: unknown
}

/** Whether the signed-in user manages the farm. Roles count from the realm and every client, as in the service. */
export function mayUseFinance(token: FinanceClaims | undefined): boolean {
  const roles = [
    ...(token?.realm_access?.roles ?? []),
    ...Object.values(token?.resource_access ?? {}).flatMap((client) => client?.roles ?? []),
  ]
  return roles.some((role) => FINANCE_ROLES.includes(role))
}

/** Whether the login belongs to a branch, which has no employees, pay or service companies here. */
export function isBranch(token: FinanceClaims | undefined): boolean {
  const parent = token?.parent_tenant_id
  return typeof parent === 'string' && parent.trim() !== ''
}
