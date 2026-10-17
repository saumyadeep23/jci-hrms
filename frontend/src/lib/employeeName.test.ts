import { describe, expect, it } from 'vitest'
import { employeeInitials, formatEmployeeName } from './employeeName'

describe('formatEmployeeName', () => {
  it('first name only', () => {
    expect(formatEmployeeName('Asha')).toBe('Asha')
    expect(formatEmployeeName('Asha', null, null)).toBe('Asha')
  })

  it('first + middle name', () => {
    expect(formatEmployeeName('Asha', 'Kumari', null)).toBe('Asha Kumari')
  })

  it('first + last name', () => {
    expect(formatEmployeeName('Asha', null, 'Rao')).toBe('Asha Rao')
    expect(formatEmployeeName('Asha', undefined, 'Rao')).toBe('Asha Rao')
  })

  it('all three names', () => {
    expect(formatEmployeeName('Asha', 'Kumari', 'Rao')).toBe('Asha Kumari Rao')
  })

  it.each([null, undefined, '', '   ', '\t\n'])('ignores a %j last name and leaves no trailing space', (last) => {
    expect(formatEmployeeName('Asha', 'Kumari', last)).toBe('Asha Kumari')
    expect(formatEmployeeName('Asha', null, last)).toBe('Asha')
  })

  it('trims each part and collapses inner whitespace', () => {
    expect(formatEmployeeName('  Asha ', ' Kumari   Devi ', ' Rao  ')).toBe('Asha Kumari Devi Rao')
  })

  it('never renders "null" or "undefined"', () => {
    for (const name of [
      formatEmployeeName('Asha', null, null),
      formatEmployeeName('Asha', undefined, undefined),
      formatEmployeeName(null, null, null),
      formatEmployeeName(undefined),
    ]) {
      expect(name).not.toMatch(/null|undefined/)
    }
    expect(formatEmployeeName(null, undefined, '  ')).toBe('')
  })
})

describe('employeeInitials', () => {
  it('uses first and last initials', () => {
    expect(employeeInitials('asha', 'rao')).toBe('AR')
  })

  it.each([null, undefined, '', '   '])('shows only the first initial when the last name is %j', (last) => {
    expect(employeeInitials('Asha', last)).toBe('A')
  })

  it('does not use the middle name and never throws without a last name', () => {
    expect(() => employeeInitials('Asha', undefined)).not.toThrow()
  })

  it('falls back to a neutral character when there is no name at all', () => {
    expect(employeeInitials(null, null)).toBe('?')
    expect(employeeInitials('  ', undefined)).toBe('?')
    expect(employeeInitials('', '', '-')).toBe('-')
  })

  it('handles non-Latin scripts by whole character and never yields "undefined"', () => {
    expect(employeeInitials('ஆஷா', null)).toBe('ஆ')
    expect(employeeInitials('Éva', 'Ōno')).toBe('ÉŌ')
    expect(employeeInitials('Asha', null)).not.toMatch(/undefined|null/)
  })
})
