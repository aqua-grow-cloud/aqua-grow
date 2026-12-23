import { describe, expect, it } from 'vitest'

import { hasWarehouseAdmin, mayOrderFeed } from './roles'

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

  it('lets wh-operator order feed without making them an admin', () => {
    const token = { realm_access: { roles: ['wh-operator'] } }
    expect(mayOrderFeed(token)).toBe(true)
    expect(hasWarehouseAdmin(token)).toBe(false)
  })
})
