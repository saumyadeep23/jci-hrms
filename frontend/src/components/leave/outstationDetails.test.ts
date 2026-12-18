import { describe, expect, it } from 'vitest'
import { outstationComplete, outstationDateError, outstationPayload, type OutstationDetailsValue } from './outstationDetails'
const value: OutstationDetailsValue = { outstationIntent: true, departureAt: '', returnAt: '', address: '', contact: '' }
describe('Outstation editing and serialization', () => {
  it('safely serializes an enabled but empty or partially edited form', () => {
    expect(() => outstationPayload(value)).not.toThrow()
    expect(outstationPayload(value)).toMatchObject({ outstationIntent: true, outstationDepartureAt: null, outstationReturnAt: null })
    expect(outstationPayload({ ...value, departureAt: 'invalid' }).outstationDepartureAt).toBeNull()
    expect(outstationComplete(value)).toBe(false)
    expect(outstationComplete({ ...value, departureAt: 'invalid', returnAt: 'invalid', address: 'A', contact: 'C' })).toBe(false)
  })
  it('requires valid chronological dates and preserves ISO conversion for complete details', () => {
    const complete = { ...value, departureAt: '2026-11-06T08:00', returnAt: '2026-11-10T18:00', address: ' Siliguri ', contact: ' 9000012345 ' }
    expect(outstationComplete(complete)).toBe(true)
    expect(outstationPayload(complete)).toMatchObject({ outstationDepartureAt: new Date(complete.departureAt).toISOString(), outstationReturnAt: new Date(complete.returnAt).toISOString(), outstationAddress: 'Siliguri', outstationContact: '9000012345' })
    expect(outstationComplete({ ...complete, returnAt: complete.departureAt })).toBe(false)
    expect(outstationDateError({ ...complete, returnAt: '2026-11-05T08:00' })).toContain('after departure')
  })
  it('clears station permission fields when switched off', () => {
    expect(outstationPayload({ ...value, outstationIntent: false, departureAt: 'invalid' })).toEqual({ outstationIntent: false, outstationDepartureAt: null, outstationReturnAt: null, outstationAddress: null, outstationContact: null })
    expect(outstationComplete({ ...value, outstationIntent: false })).toBe(true)
  })
})
