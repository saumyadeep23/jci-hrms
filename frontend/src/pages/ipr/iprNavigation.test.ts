import { describe, expect, it } from 'vitest'
import { dashboardNavItemsForRoles } from '../../components/layout/nav-config'
describe('IPR navigation boundaries', () => {
  const routes = (permissions: string[]) => dashboardNavItemsForRoles(['USER'], null, permissions).map(i => i.to)
  it('exposes own IPR to employees without exposing confidential dashboards', () => {
    expect(routes([])).toContain('/self-service/ipr')
    expect(routes([])).not.toContain('/hr/ipr')
    expect(routes([])).not.toContain('/vigilance/ipr')
  })
  it('keeps collection permission separate from analytics', () => {
    expect(routes(['IPR_COLLECTION_MANAGE'])).toContain('/hr/ipr')
    expect(routes(['IPR_COLLECTION_MANAGE'])).not.toContain('/vigilance/ipr')
    expect(routes(['IPR_ANALYTICS_VIEW'])).toContain('/vigilance/ipr')
    expect(routes(['IPR_ANALYTICS_VIEW'])).not.toContain('/hr/ipr')
  })
})
