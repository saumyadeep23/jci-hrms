import { describe, expect, it } from 'vitest'
import { shouldAttachLegacyBearer } from './client'

describe('legacy Bearer attachment', () => {
  it('never sends a stale developer token to the cookie-backed password-login endpoints', () => {
    expect(shouldAttachLegacyBearer('/auth/login')).toBe(false)
    expect(shouldAttachLegacyBearer('/auth/logout')).toBe(false)
    expect(shouldAttachLegacyBearer('/public/password/setup')).toBe(false)
  })

  it('retains Bearer support for protected API calls', () => {
    expect(shouldAttachLegacyBearer('/auth/me')).toBe(true)
    expect(shouldAttachLegacyBearer('/v1/employees')).toBe(true)
  })
})
