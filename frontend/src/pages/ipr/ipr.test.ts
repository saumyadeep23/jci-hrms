import { describe, expect, it } from 'vitest'
import { compareReturns, emptyProperty, owner, type IprForm, type IprProfile } from './ipr'

describe('IPR annual comparisons', () => {
  const property = { ...emptyProperty(), description: 'House A', presentValue: 500000, annualIncome: 0 }
  const form = (properties: IprForm['properties']): IprForm => ({ nilReturn: !properties.length, properties, declaration: true, nilMovables: true, movableAssets: [], nilLiabilities: true, liabilities: [] })
  it('keeps carried-forward property identity and reports ownership, value and income changes', () => {
    const result = compareReturns(form([property]), form([{ ...property, ownerKey: 'SPOUSE', presentValue: 600000, annualIncome: 20000 }]))
    expect(result).toHaveLength(1)
    expect(result[0].kind).toBe('Changed')
    expect(result[0].fields).toEqual(expect.arrayContaining(['ownerKey', 'presentValue', 'annualIncome']))
  })
  it('distinguishes additions, omissions and unchanged properties', () => {
    const added = { ...property, id: 'new', description: 'Land B' }
    expect(compareReturns(form([property]), form([added])).map(c => c.kind)).toEqual(['Added', 'Omitted'])
    expect(compareReturns(form([property]), form([{ ...property }]))[0].kind).toBe('Unchanged')
  })
  it('keeps nil returns empty and does not fabricate absent property data', () => {
    expect(compareReturns(form([]), form([]))).toEqual([])
    expect(compareReturns(form([]), form([property]))[0].kind).toBe('Added')
  })
  it('resolves ownership from the supplied HR snapshot', () => {
    const p = { name: 'Employee', spouseName: 'Spouse', dependents: [{ id: 7, name: 'Child', relationship: 'SON' }] } as IprProfile
    expect(owner(p, 'SELF')).toBe('Employee (Self)')
    expect(owner(p, 'SPOUSE')).toBe('Spouse (Spouse)')
    expect(owner(p, 'DEPENDENT:7')).toBe('Child (Son)')
    expect(owner(p, 'DEPENDENT:99')).toContain('no longer')
  })
})
