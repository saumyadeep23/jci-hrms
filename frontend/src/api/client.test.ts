import { describe, expect, it, vi } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'
import { setToastDispatcher } from '../lib/toastBridge'
import { apiClient, shouldAttachLegacyBearer } from './client'

describe('legacy Bearer attachment', () => {
  it('never sends a stale developer token to the cookie-backed password-login endpoints', () => {
    expect(shouldAttachLegacyBearer('/auth/login')).toBe(false)
    expect(shouldAttachLegacyBearer('/auth/logout')).toBe(false)
    expect(shouldAttachLegacyBearer('/public/activation')).toBe(false)
    expect(shouldAttachLegacyBearer('/public/password/setup')).toBe(false)
  })

  it('retains Bearer support for protected API calls', () => {
    expect(shouldAttachLegacyBearer('/auth/me')).toBe(true)
    expect(shouldAttachLegacyBearer('/v1/employees')).toBe(true)
  })
})


describe('forbidden notifications', () => {
  it('coalesces concurrent forbidden responses without swallowing failures', async () => {
    const toast = vi.fn()
    setToastDispatcher(toast)
    const adapter = async () => {
      throw new AxiosError('forbidden', undefined, undefined, undefined, {
        status: 403, statusText: 'Forbidden', data: {}, headers: {}, config: { headers: new AxiosHeaders() },
      })
    }
    try {
      const results = await Promise.allSettled([
        apiClient.get('/jcieccs/loan-requests/mine', { adapter }),
        apiClient.get('/jcieccs/loans/1/schedule', { adapter }),
      ])
      expect(results.every(result => result.status === 'rejected')).toBe(true)
      expect(toast).toHaveBeenCalledTimes(1)
    } finally {
      setToastDispatcher(null)
    }
  })
})
