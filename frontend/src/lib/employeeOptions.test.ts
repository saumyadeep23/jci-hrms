import { describe, expect, it } from 'vitest'
import {
  BLOOD_GROUP_OPTIONS,
  COURSE_TYPE_OPTIONS,
  DISABILITY_BAND_OPTIONS,
  DIVISION_CLASS_OPTIONS,
  GENDER_OPTIONS,
  MARITAL_STATUS_OPTIONS,
  PAST_SERVICE_ORGANIZATION_TYPE_OPTIONS,
  QUALIFICATION_LEVEL_OPTIONS,
  RECRUITMENT_MODE_OPTIONS,
  bloodGroupLabel,
  normalisePersonName,
  normaliseUdid,
  personNameError,
  udidError,
  validatePersonNames,
  withCurrent,
  recruitmentModeLabel,
} from './employeeOptions'

const labels = (options: { label: string }[]) => options.map((o) => o.label)

describe('option lists shared by Onboarding and Edit Employee', () => {
  it('offers Transgender and Legally Separated', () => {
    expect(GENDER_OPTIONS).toContainEqual({ value: 'TRANSGENDER', label: 'Transgender' })
    expect(MARITAL_STATUS_OPTIONS).toContainEqual({ value: 'LEGALLY_SEPARATED', label: 'Legally Separated' })
    // nothing previously selectable was dropped
    expect(GENDER_OPTIONS.map((o) => o.value)).toEqual(expect.arrayContaining(['MALE', 'FEMALE', 'OTHER', 'PREFER_NOT_TO_SAY']))
  })

  it('has no Unknown blood group; a missing value reads "Not recorded"', () => {
    expect(labels(BLOOD_GROUP_OPTIONS).join(' ')).not.toMatch(/unknown/i)
    expect(BLOOD_GROUP_OPTIONS).toHaveLength(8)
    expect(bloodGroupLabel(null)).toBe('Not recorded')
    expect(bloodGroupLabel('')).toBe('Not recorded')
    expect(bloodGroupLabel('AB_NEGATIVE')).toBe('AB NEGATIVE')
  })

  it('does not offer Promotion as a recruitment mode but can still show a legacy value', () => {
    expect(RECRUITMENT_MODE_OPTIONS.map((o) => o.value)).not.toContain('PROMOTION')
    const shown = withCurrent(RECRUITMENT_MODE_OPTIONS, 'PROMOTION', recruitmentModeLabel)
    expect(shown.at(-1)).toEqual({ value: 'PROMOTION', label: 'Promotion (legacy)' })
    expect(withCurrent(RECRUITMENT_MODE_OPTIONS, 'DEPUTATION', recruitmentModeLabel)).toBe(RECRUITMENT_MODE_OPTIONS)
  })

  it('adds CA/CMA/CS, Private course type, PSBs and PSIs, and never offers FCD', () => {
    expect(QUALIFICATION_LEVEL_OPTIONS).toContainEqual({ value: 'CA_CMA_CS', label: 'CA/CMA/CS' })
    expect(COURSE_TYPE_OPTIONS).toContainEqual({ value: 'PRIVATE', label: 'Private' })
    expect(PAST_SERVICE_ORGANIZATION_TYPE_OPTIONS).toContainEqual({ value: 'PSB', label: 'PSBs' })
    expect(PAST_SERVICE_ORGANIZATION_TYPE_OPTIONS).toContainEqual({ value: 'PSI', label: 'PSIs' })
    const division = DIVISION_CLASS_OPTIONS.flatMap((o) => [o.value, o.label]).join(' ')
    expect(division).not.toMatch(/FCD/i)
  })

  it('offers the two disability bands', () => {
    expect(DISABILITY_BAND_OPTIONS).toEqual([
      { value: 'BELOW_40', label: 'Below 40%' },
      { value: 'AT_LEAST_40', label: '40% and above' },
    ])
  })
})

describe('person name rules (mirror of the backend)', () => {
  it('normalises whitespace', () => {
    expect(normalisePersonName('  Asha   Kumari ')).toBe('Asha Kumari')
    expect(normalisePersonName(null)).toBe('')
  })

  it.each(['Asha', 'Asha Kumari', 'Śrī Lakshmi', 'José', 'ராமன்'])('accepts %s', (name) => {
    expect(personNameError('First name', name, true)).toBeNull()
  })

  it.each(['Anne-Marie', "O'Neil", 'A.K.', 'Asha2', 'Asha_K', 'Asha@', '१२३'])('rejects %s', (name) => {
    expect(personNameError('First name', name, true)).toMatch(/letters and single spaces only/)
  })

  it('requires the first name only', () => {
    expect(personNameError('First name', '   ', true)).toBe('First name is required.')
    expect(personNameError('Middle name', '', false)).toBeNull()
    expect(personNameError('Last name', null, false)).toBeNull()
  })

  it('checks every part on create', () => {
    expect(validatePersonNames({ firstName: 'Asha', middleName: 'K1', lastName: 'Rao-Iyer' })).toEqual({
      firstName: null,
      middleName: expect.stringContaining('Middle name'),
      lastName: expect.stringContaining('Last name'),
    })
  })

  it('on edit is strict only for the parts that changed, so a legacy name does not block unrelated edits', () => {
    const original = { firstName: 'Anne-Marie', middleName: null, lastName: "D'Souza" }
    expect(validatePersonNames({ firstName: 'Anne-Marie', middleName: '', lastName: "D'Souza" }, original)).toEqual({
      firstName: null,
      middleName: null,
      lastName: null,
    })
    expect(validatePersonNames({ firstName: 'Anne-Marie', middleName: '', lastName: "D'Souza-Rao" }, original).lastName).not.toBeNull()
    // re-typing the same value with different spacing is not a change
    expect(validatePersonNames({ firstName: ' Anne-Marie ', middleName: null, lastName: "D'Souza" }, original).firstName).toBeNull()
    // but a blank first name is always an error
    expect(validatePersonNames({ firstName: '', middleName: null, lastName: null }, original).firstName).toBe('First name is required.')
  })
})

describe('UDID rules (mirror of the backend)', () => {
  it('trims and upper-cases', () => {
    expect(normaliseUdid(' ab1234567890123456 ')).toBe('AB1234567890123456')
  })

  it('accepts two letters followed by sixteen digits', () => {
    expect(udidError('ab1234567890123456', true)).toBeNull()
  })

  it.each(['A1234567890123456', 'AB123456789012345', 'AB12345678901234567', '1234567890123456AB', 'AB1234 67890123456', 'AB123456789012345X'])(
    'rejects %s',
    (value) => {
      expect(udidError(value, true)).toMatch(/2 letters followed by 16 digits/)
    },
  )

  it('is required only when asked', () => {
    expect(udidError('', true)).toMatch(/required/)
    expect(udidError('', false)).toBeNull()
  })
})
