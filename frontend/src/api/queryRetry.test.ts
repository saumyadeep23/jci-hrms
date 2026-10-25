import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it } from 'vitest'
import { shouldRetryQuery } from './queryRetry'

const failure = (status: number) => new AxiosError('failed', undefined, undefined, undefined, {
  status, statusText: 'failed', data: {}, headers: {}, config: { headers: new AxiosHeaders() },
})
describe('query retries', () => {
  it('does not repeat unauthorized or forbidden requests', () => {
    expect(shouldRetryQuery(0, failure(401))).toBe(false)
    expect(shouldRetryQuery(0, failure(403))).toBe(false)
  })
  it('retains one retry for transient failures', () => {
    expect(shouldRetryQuery(0, failure(503))).toBe(true)
    expect(shouldRetryQuery(1, failure(503))).toBe(false)
  })
})
