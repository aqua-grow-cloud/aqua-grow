import { describe, expect, it } from 'vitest'

import { isBranch, mayUseFinance } from './roles'

describe('mayUseFinance', () => {
  it.each(['Admin', 'Manager'])('lets %s in, by a realm role or any client\'s, as the service does', (role) => {
    expect(mayUseFinance({ realm_access: { roles: [role] } })).toBe(true)
    expect(mayUseFinance({ resource_access: { 'aqua-grow-app': { roles: [role] } } })).toBe(true)
  })

  it('refuses everyone else, or no token', () => {
    expect(mayUseFinance({ realm_access: { roles: ['Operator', 'harvester', 'admin'] } })).toBe(false)
    expect(mayUseFinance(undefined)).toBe(false)
  })
})

describe('isBranch', () => {
  it('is a login with a parent account', () => {
    expect(isBranch({ parent_tenant_id: 'main' })).toBe(true)
    expect(isBranch({ parent_tenant_id: ' ' })).toBe(false)
    expect(isBranch({})).toBe(false)
  })
})
