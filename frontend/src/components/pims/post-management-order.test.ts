import { describe, expect, it } from 'vitest'
import { PIMS_FUNCTIONS, pimsFunctionsForAccess } from './pims-navigation'
import { postManagementOrder } from './post-management-order'

describe('Post Management action sequence', () => {
  it('orders capacity before posts, seniority before cases, and movements before history', () => {
    const before = (a: string, b: string) => expect(postManagementOrder(`/pims/post-management/${a}`)).toBeLessThan(postManagementOrder(`/pims/post-management/${b}`))
    before('sanctioned-strength', 'requests'); before('requests', 'approvals'); before('approvals', 'register')
    before('roster-mapping', 'establishment'); before('rp-rules', 'rp-eligibility'); before('seniority-registers', 'rp-cases')
    before('movement-requests', 'incumbency-history'); before('incumbency-history', 'reports')
  })
  it('keeps the sidebar catalogue in the shared sequence', () => {
    const ranks = PIMS_FUNCTIONS.filter(f => f.group === 'post-management').map(f => postManagementOrder(f.route))
    expect(ranks).toEqual([...ranks].sort((a, b) => a - b))
  })
  it('does not reveal setup functions without their permissions', () => {
    const routes = pimsFunctionsForAccess([], ['POST_MASTER_VIEW']).map(f => f.route)
    expect(routes).not.toContain('/pims/post-management/sanctioned-strength')
    expect(routes).not.toContain('/pims/post-management/rp-rules')
    expect(routes).toContain('/pims/post-management/register')
  })
})
