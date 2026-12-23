/** The warehouse's Keycloak client. Its roles, besides realm roles, are the only ones that grant warehouse roles. */
export const WAREHOUSE_CLIENT_ID = 'aqua-grow-warehouse'

export const WAREHOUSE_ADMIN = 'warehouse-admin'

/** Orders feed and nothing else. */
export const WAREHOUSE_OPERATOR = 'wh-operator'

export interface RoleClaims {
  realm_access?: { roles?: string[] }
  resource_access?: Record<string, { roles?: string[] } | undefined>
}

/** Realm roles and the warehouse client's roles, as the backend reads them. */
function warehouseRoles(token: RoleClaims | undefined): string[] {
  return [
    ...(token?.realm_access?.roles ?? []),
    ...(token?.resource_access?.[WAREHOUSE_CLIENT_ID]?.roles ?? []),
  ]
}

/** Whether the signed-in user may use every operator screen. */
export function hasWarehouseAdmin(token: RoleClaims | undefined): boolean {
  return warehouseRoles(token).includes(WAREHOUSE_ADMIN)
}

/** Whether the signed-in user may order feed. */
export function mayOrderFeed(token: RoleClaims | undefined): boolean {
  const roles = warehouseRoles(token)
  return roles.includes(WAREHOUSE_ADMIN) || roles.includes(WAREHOUSE_OPERATOR)
}
