/** The warehouse's Keycloak client. Its roles, besides realm roles, are the only ones that grant warehouse-admin. */
export const WAREHOUSE_CLIENT_ID = 'aqua-grow-warehouse'

export const WAREHOUSE_ADMIN = 'warehouse-admin'

export interface RoleClaims {
  realm_access?: { roles?: string[] }
  resource_access?: Record<string, { roles?: string[] } | undefined>
}

/** Whether the signed-in user may operate the warehouse, read as the backend reads it. */
export function hasWarehouseAdmin(token: RoleClaims | undefined): boolean {
  if (!token) {
    return false
  }
  const realmRoles = token.realm_access?.roles ?? []
  const clientRoles = token.resource_access?.[WAREHOUSE_CLIENT_ID]?.roles ?? []
  return realmRoles.includes(WAREHOUSE_ADMIN) || clientRoles.includes(WAREHOUSE_ADMIN)
}
