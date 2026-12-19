/** The warehouse's Keycloak client. Its roles, besides realm roles, are the only ones that grant warehouse-admin. */
export const WAREHOUSE_CLIENT_ID = 'aqua-grow-warehouse'

export const WAREHOUSE_ADMIN = 'warehouse-admin'

/** The api's own service login. The backend refuses it everywhere but /api/system, warehouse-admin or not. */
export const WAREHOUSE_SYSTEM = 'warehouse-system'

export interface RoleClaims {
  realm_access?: { roles?: string[] }
  resource_access?: Record<string, { roles?: string[] } | undefined>
}

/**
 * Whether the signed-in user may operate the warehouse, read as the backend reads it: warehouse-admin, and not the
 * system login. Of client roles, only the warehouse client's count.
 */
export function hasWarehouseAdmin(token: RoleClaims | undefined): boolean {
  if (!token) {
    return false
  }
  const realmRoles = token.realm_access?.roles ?? []
  const clientRoles = token.resource_access?.[WAREHOUSE_CLIENT_ID]?.roles ?? []
  const roles = [...realmRoles, ...clientRoles]
  return roles.includes(WAREHOUSE_ADMIN) && !roles.includes(WAREHOUSE_SYSTEM)
}
