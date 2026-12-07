import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { canSeeMembership } from './tenantMenu.js'

describe('canSeeMembership', () => {
  it('shows the menu for tenant admin and a wildcard', () => {
    assert.equal(canSeeMembership(['user:assignTenantRole']), true)
    assert.equal(canSeeMembership(['hr:*', 'user:*']), true)
  })

  it('hides the menu without the admin permission', () => {
    assert.equal(canSeeMembership(['hr:*', 'user:registerInvitedEmployee']), false)
    assert.equal(canSeeMembership([]), false)
    assert.equal(canSeeMembership(null), false)
  })
})
