import { describe, expect, it } from 'vitest'
import { formatInstantIST } from './date'

describe('formatInstantIST', () => {
  it('converts a UTC instant to IST (UTC+5:30)', () => {
    // 2026-09-25T09:00:00Z → IST 14:30 on 25/09/2026
    const result = formatInstantIST('2026-09-25T09:00:00Z')
    expect(result).toMatch(/14:30/)
    expect(result).toMatch(/25/)   // day
    expect(result).toMatch(/09/)   // month
    expect(result).toMatch(/2026/) // year
  })

  it('correctly shifts midnight UTC to IST 05:30 next day', () => {
    // 2026-01-01T00:00:00Z → IST 05:30 on 01/01/2026
    const result = formatInstantIST('2026-01-01T00:00:00Z')
    expect(result).toMatch(/05:30/)
    expect(result).toMatch(/01/)
    expect(result).toMatch(/2026/)
  })

  it('returns — for null', () => {
    expect(formatInstantIST(null)).toBe('--')
  })

  it('returns — for undefined', () => {
    expect(formatInstantIST(undefined)).toBe('--')
  })

  it('returns — for an empty string', () => {
    expect(formatInstantIST('')).toBe('--')
  })

  it('returns — for an unparseable string without throwing', () => {
    expect(formatInstantIST('not-a-date')).toBe('--')
  })
})
