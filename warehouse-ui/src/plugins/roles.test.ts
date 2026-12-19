import { describe, expect, it } from 'vitest'

import { hasWarehouseAdmin } from './roles'

describe('hasWarehouseAdmin', () => {
  it('accepts the realm role', () => {
    expect(hasWarehouseAdmin({ realm_access: { roles: ['warehouse-admin'] } })).toBe(true)
  })

  it("accepts the role of the warehouse's own client", () => {
    expect(hasWarehouseAdmin({ resource_access: { 'aqua-grow-warehouse': { roles: ['warehouse-admin'] } } }))
      .toBe(true)
  })

  it("refuses the role of another client, as the warehouse's backend does", () => {
    expect(hasWarehouseAdmin({ resource_access: { 'some-customer': { roles: ['warehouse-admin'] } } }))
      .toBe(false)
  })

  it('refuses a user without the role, or no token', () => {
    expect(hasWarehouseAdmin({ realm_access: { roles: ['admin'] } })).toBe(false)
    expect(hasWarehouseAdmin(undefined)).toBe(false)
  })

  it("refuses the warehouse's own system login, as the backend does, even with warehouse-admin", () => {
    expect(hasWarehouseAdmin({ realm_access: { roles: ['warehouse-admin', 'warehouse-system'] } })).toBe(false)
    expect(hasWarehouseAdmin({
      realm_access: { roles: ['warehouse-admin'] },
      resource_access: { 'aqua-grow-warehouse': { roles: ['warehouse-system'] } },
    })).toBe(false)
  })

  it("ignores warehouse-system from another client, as the backend does", () => {
    expect(hasWarehouseAdmin({
      realm_access: { roles: ['warehouse-admin'] },
      resource_access: { 'some-customer': { roles: ['warehouse-system'] } },
    })).toBe(true)
  })
})
