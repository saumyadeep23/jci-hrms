/** Shared HR action sequence for sidebar and workspace tabs; access rules stay unchanged. */
export const POST_MANAGEMENT_ACTION_ORDER = [
  '/pims/post-management',
  '/pims/post-management/sanctioned-strength',
  '/pims/post-management/requests',
  '/pims/post-management/approvals',
  '/pims/post-management/register',
  '/pims/post-management/legacy-reconciliation',
  '/pims/post-management/reconciliation',
  '/pims/post-management/authority',
  '/pims/post-management/hierarchy-health',
  '/pims/post-management/roster-mapping',
  '/pims/post-management/roster-register',
  '/pims/post-management/establishment',
  '/pims/post-management/rp-rules',
  '/pims/post-management/seniority-registers',
  '/pims/post-management/rp-eligibility',
  '/pims/post-management/rp-cases',
  '/pims/post-management/promotion-orders',
  '/pims/post-management/recruitment',
  '/pims/post-management/movement-requests',
  '/admin/pims/movements',
  '/pims/post-management/separations',
  '/pims/post-management/incumbency',
  '/pims/post-management/incumbency-history',
  '/pims/post-management/audit',
  '/pims/post-management/reports',
] as const

export function postManagementOrder(route: string): number {
  const index = POST_MANAGEMENT_ACTION_ORDER.findIndex(path => path === route)
  return index < 0 ? POST_MANAGEMENT_ACTION_ORDER.length : index
}
