import { describe, expect, it } from 'vitest'
import { dashboardNavItemsForRoles, flatNavItemsForRoles, isNavGroup, navEntriesForRoles } from './nav-config'
import { PIMS_FUNCTIONS } from '../pims/pims-navigation'

const groups = (roles: string[], permissions: string[] = []) => navEntriesForRoles(roles, null, permissions).filter(isNavGroup)

it('keeps external-officer tours and TA/DA while excluding personal salary and benefit actions', () => {
  const paths = dashboardNavItemsForRoles(['USER'], 'EXTERNAL_OFFICER', []).map(item => item.to)
  expect(paths).toContain('/tours')
  expect(paths).toContain('/self-service/travel-claims')
  expect(paths).toContain('/self-service/tada-entitlement')
  for (const path of ['/leaves', '/ess/salary-slips', '/pf-statement', '/form16', '/loans', '/self-service/nps-declaration', '/self-service/cea-claims']) expect(paths).not.toContain(path)
})
const leaveGroup = (roles: string[], permissions: string[] = []) => groups(roles, permissions).find((g) => g.label === 'Leave Management')
const leaveLinks = (roles: string[], permissions: string[] = []) => leaveGroup(roles, permissions)?.children.map((c) => c.to) ?? []
const systemAdministrationGroup = (roles: string[], permissions: string[] = []) => groups(roles, permissions).find((g) => g.label === 'System Administration')

const pmGroup = (permissions: string[] = []) => groups([], permissions).find((g) => g.label === 'PIMS Workspace')
const pmLinks = (permissions: string[] = []) => pmGroup(permissions)?.children.filter((c) => c.label.startsWith('Post Management:')).map((c) => c.to) ?? []

describe('Post Management navigation', () => {
  it('shows every PIMS Workspace submenu to HR_ADMIN_PERS', () => {
    const pims = groups(['HR_ADMIN_PERS']).find((g) => g.label === 'PIMS Workspace')
    expect(pims).toBeDefined()
    expect(pims?.children).toHaveLength(PIMS_FUNCTIONS.length)
  })

  it('keeps post inventory and movement operations out of Organisation & Career', () => {
    const pims = groups(['HR_ADMIN']).find((g) => g.label === 'PIMS Workspace')
    const labels = pims?.children.map((child) => child.label) ?? []
    expect(labels).not.toContain('Organisation & Career: Post Master')
    expect(labels).not.toContain('Organisation & Career: Career Movements')
    expect(labels).toContain('Post Management: Release, Joining & Payroll')
  })

  it('PIMS Workspace is hidden when user has no POST_* permissions (no roles required)', () => {
    expect(pmGroup([])).toBeUndefined()
    expect(pmGroup(['LEAVE_APPROVE'])).toBeUndefined()
  })

  it('PIMS Workspace exposes Post Management for any single Post Management permission', () => {
    expect(pmGroup(['POST_MASTER_VIEW'])).toBeDefined()
    expect(pmGroup(['POST_REQUEST_SUBMIT'])).toBeDefined()
    expect(pmGroup(['POST_REQUEST_VIEW'])).toBeDefined()
    expect(pmGroup(['POST_REQUEST_APPROVE'])).toBeDefined()
    expect(pmGroup(['POST_REPORT_VIEW'])).toBeDefined()
  })

  it('shows My LTC / Apply LTC as a dashboard action to an employee with the LTC self-service permission', () => {
    const permissions = ['LTC_APPLICATION_SUBMIT']
    expect(pmGroup(permissions)).toBeUndefined()
    expect(dashboardNavItemsForRoles(['USER'], null, permissions).map((item) => item.to)).toContain('/pims/ltc/my')
  })

  it('surfaces Service Book, LTC workbench and entitlements, promotion orders and recruitment for their permissions', () => {
    const permissions = [
      'SERVICE_BOOK_VIEW', 'LTC_APPLICATION_SANCTION', 'LTC_ENTITLEMENT_MANAGE',
      'POST_RP_ORDER_EXECUTE', 'RECRUITMENT_JOIN_EXECUTE',
    ]
    const pims = pmGroup(permissions)
    expect(pims).toBeDefined()
    expect(pims?.children.map((child) => child.to)).toEqual(expect.arrayContaining([
      '/service-book', '/pims/ltc/workbench', '/pims/ltc/entitlements',
      '/pims/post-management/promotion-orders', '/pims/post-management/recruitment',
    ]))
  })

  it('HR_ADMIN role alone (without any POST_* permission) does not surface the group', () => {
    // HR_ADMIN_EST and HR_MAKER_EST have no POST_* permissions — group must not appear
    expect(pmGroup([])).toBeUndefined()
    const withHrAdminOnly = navEntriesForRoles(['HR_ADMIN'], null, []).filter(isNavGroup)
    expect(withHrAdminOnly.find((g) => g.label === 'Post Management')).toBeUndefined()
  })

  it('POST_MASTER_VIEW → Dashboard, Post Register, Incumbency History and Audit Trail visible; Approvals and Reports hidden', () => {
    const links = pmLinks(['POST_MASTER_VIEW'])
    expect(links).toContain('/pims/post-management')
    expect(links).toContain('/pims/post-management/register')
    expect(links).toContain('/pims/post-management/incumbency')
    expect(links).toContain('/pims/post-management/audit')
    expect(links).not.toContain('/pims/post-management/approvals')
    expect(links).not.toContain('/pims/post-management/reports')
  })

  it('POST_REQUEST_SUBMIT → Post Requests and Reconciliation & Holds visible', () => {
    const links = pmLinks(['POST_REQUEST_SUBMIT'])
    expect(links).toContain('/pims/post-management/requests')
    expect(links).toContain('/pims/post-management/reconciliation')
  })

  it('POST_REQUEST_APPROVE → Approvals visible; no Dashboard, Register or Reports without other perms', () => {
    const links = pmLinks(['POST_REQUEST_APPROVE'])
    expect(links).toContain('/pims/post-management/approvals')
    expect(links).not.toContain('/pims/post-management')
    expect(links).not.toContain('/pims/post-management/register')
    expect(links).not.toContain('/pims/post-management/reports')
  })

  it('POST_REPORT_VIEW → Reports visible; Approvals not visible without POST_REQUEST_APPROVE', () => {
    const links = pmLinks(['POST_REPORT_VIEW'])
    expect(links).toContain('/pims/post-management/reports')
    expect(links).toContain('/pims/post-management/audit')
    expect(links).not.toContain('/pims/post-management/approvals')
    expect(links).not.toContain('/pims/post-management/requests')
  })

  it('full HR_ADMIN_PERS profile (POST_MASTER_VIEW + POST_REQUEST_SUBMIT) shows all relevant tabs except Approvals and Reports', () => {
    const links = pmLinks(['POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT'])
    expect(links).toContain('/pims/post-management')
    expect(links).toContain('/pims/post-management/register')
    expect(links).toContain('/pims/post-management/requests')
    expect(links).toContain('/pims/post-management/reconciliation')
    expect(links).toContain('/pims/post-management/incumbency')
    expect(links).not.toContain('/pims/post-management/approvals')
    expect(links).not.toContain('/pims/post-management/reports')
  })

  it('full HR_ADMIN checker profile shows Approvals, Audit Trail and Reports', () => {
    const links = pmLinks(['POST_REQUEST_APPROVE', 'POST_REPORT_VIEW'])
    expect(links).toContain('/pims/post-management/approvals')
    expect(links).toContain('/pims/post-management/reports')
    expect(links).toContain('/pims/post-management/audit')
  })

  it('no duplicate Post Management destination across any full-permission set', () => {
    const links = pmLinks(['POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW', 'POST_REQUEST_APPROVE', 'POST_REPORT_VIEW', 'POST_FREEZE', 'POST_UNFREEZE'])
    expect(new Set(links).size).toBe(links.length)
  })

  // ── POST-06 Roster permissions ───────────────────────────────────────────

  it('POST_ROSTER_VIEW alone surfaces the group and all three roster children', () => {
    expect(pmGroup(['POST_ROSTER_VIEW'])).toBeDefined()
    const links = pmLinks(['POST_ROSTER_VIEW'])
    expect(links).toContain('/pims/post-management/roster-mapping')
    expect(links).toContain('/pims/post-management/roster-register')
    expect(links).toContain('/pims/post-management/establishment')
  })

  it('POST_ROSTER_SUBMIT surfaces all three roster children (maker profile)', () => {
    const links = pmLinks(['POST_ROSTER_SUBMIT'])
    expect(links).toContain('/pims/post-management/roster-mapping')
    expect(links).toContain('/pims/post-management/roster-register')
    expect(links).toContain('/pims/post-management/establishment')
  })

  it('POST_ROSTER_APPROVE surfaces all three roster children (checker profile)', () => {
    const links = pmLinks(['POST_ROSTER_APPROVE'])
    expect(links).toContain('/pims/post-management/roster-mapping')
    expect(links).toContain('/pims/post-management/roster-register')
    expect(links).toContain('/pims/post-management/establishment')
  })

  it('no POST_ROSTER_* permissions → roster tabs hidden even for full POST_MASTER_VIEW profile', () => {
    const links = pmLinks(['POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT', 'POST_REQUEST_APPROVE', 'POST_REPORT_VIEW'])
    expect(links).not.toContain('/pims/post-management/roster-mapping')
    expect(links).not.toContain('/pims/post-management/roster-register')
    expect(links).not.toContain('/pims/post-management/establishment')
  })

  it('no duplicates with full POST-06 permission set', () => {
    const links = pmLinks([
      'POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW', 'POST_REQUEST_APPROVE',
      'POST_REPORT_VIEW', 'POST_FREEZE', 'POST_UNFREEZE',
      'POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE',
    ])
    expect(new Set(links).size).toBe(links.length)
  })

  // ── POST-07 Movement permissions ───────────────────────────────────────────

  it('POST_MOVEMENT_VIEW alone surfaces the group and both movement children', () => {
    expect(pmGroup(['POST_MOVEMENT_VIEW'])).toBeDefined()
    const links = pmLinks(['POST_MOVEMENT_VIEW'])
    expect(links).toContain('/pims/post-management/movement-requests')
    expect(links).toContain('/pims/post-management/incumbency-history')
  })

  it('POST_MOVEMENT_SUBMIT surfaces both movement children (maker profile)', () => {
    const links = pmLinks(['POST_MOVEMENT_SUBMIT'])
    expect(links).toContain('/pims/post-management/movement-requests')
    expect(links).toContain('/pims/post-management/incumbency-history')
  })

  it('POST_MOVEMENT_APPROVE surfaces both movement children (checker profile)', () => {
    const links = pmLinks(['POST_MOVEMENT_APPROVE'])
    expect(links).toContain('/pims/post-management/movement-requests')
    expect(links).toContain('/pims/post-management/incumbency-history')
  })

  it('no POST_MOVEMENT_* permissions → movement tabs hidden even for full POST_MASTER_VIEW profile', () => {
    const links = pmLinks(['POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT', 'POST_REQUEST_APPROVE', 'POST_REPORT_VIEW'])
    expect(links).not.toContain('/pims/post-management/movement-requests')
    expect(links).not.toContain('/pims/post-management/incumbency-history')
  })

  it('no duplicates with full POST-07 permission set', () => {
    const links = pmLinks([
      'POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW', 'POST_REQUEST_APPROVE',
      'POST_REPORT_VIEW', 'POST_FREEZE', 'POST_UNFREEZE',
      'POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE',
      'POST_MOVEMENT_VIEW', 'POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_APPROVE',
    ])
    expect(new Set(links).size).toBe(links.length)
  })
})

describe('Leave Management navigation', () => {
  it('makes Leave Management available to every employee', () => {
    for (const roles of [['HR_ADMIN'], ['FINANCE_ADMIN'], ['EMPLOYEE'], ['USER']]) {
      const all = navEntriesForRoles(roles, null, [])
      expect(all.filter((e) => e.label === 'Leave Management')).toHaveLength(1)
    }
  })

  it('offers leave application and encashment from Employee Workspace', () => {
    const actions = dashboardNavItemsForRoles(['EMPLOYEE']).map((item) => item.to)
    expect(actions).toEqual(expect.arrayContaining(['/leaves', '/self-service/leave/encashment']))
    expect(leaveLinks(['EMPLOYEE'])).toContain('/leave-approvals')
  })

  it('keeps baseline leave actions available to an account that only holds USER', () => {
    expect(dashboardNavItemsForRoles(['USER']).map((item) => item.to)).toEqual(expect.arrayContaining(['/leaves', '/self-service/leave/encashment']))
    expect(leaveLinks(['USER'])).toContain('/leave-approvals')
  })

  it('shows the Workbench to every employee; route assignment governs its inbox and actions', () => {
    expect(leaveLinks(['USER'])).toContain('/leave-approvals')
    expect(leaveLinks(['EMPLOYEE'])).toContain('/leave-approvals')
  })

  it('gives HR the workbench, baseline take-on and leave-type screens; authority & routing only through its own permission', () => {
    const hr = leaveLinks(['HR_ADMIN'])
    expect(hr).toEqual(expect.arrayContaining(['/leave-approvals', '/admin/leave/baseline-takeon', '/admin/master/leave-types']))
    expect(hr).not.toContain('/leaves')
    expect(hr).not.toContain('/admin/leave/sanction-authority')
    expect(leaveLinks(['HR_ADMIN'], ['LEAVE_AUTHORITY_RULE_VIEW'])).toContain('/admin/leave/sanction-authority')
  })

  it('shows Leave Rules & Configuration only through LEAVE_POLICY_VIEW - never by HR_ADMIN or SUPER_ADMIN role alone', () => {
    expect(leaveLinks(['HR_ADMIN'])).not.toContain('/admin/leave/policy-governance')
    expect(leaveLinks(['SUPER_ADMIN'])).not.toContain('/admin/leave/policy-governance')
    expect(leaveLinks(['USER'], ['LEAVE_POLICY_VIEW'])).toContain('/admin/leave/policy-governance')
  })

  it('exposes Financial Processing to FINANCE_ADMIN or a disbursement permission - never to SUPER_ADMIN by role alone', () => {
    expect(leaveLinks(['FINANCE_ADMIN'])).toContain('/leave/financial-processing')
    expect(leaveLinks(['USER'], ['DISBURSEMENT_AUTHORIZE'])).toContain('/leave/financial-processing')
    expect(leaveLinks(['SUPER_ADMIN'])).not.toContain('/leave/financial-processing')
  })

  it('never lists the same Leave destination twice for any role', () => {
    const links = flatNavItemsForRoles(['HR_ADMIN', 'FINANCE_ADMIN', 'EMPLOYEE'], null, ['LEAVE_APPROVE', 'LEAVE_AUTHORITY_RULE_VIEW', 'DISBURSEMENT_PREPARE']).map((i) => i.to)
    const leave = links.filter((to) => /leave/i.test(to))
    expect(new Set(leave).size).toBe(leave.length)
  })
})

describe('Regularization approval navigation', () => {
  it('shows the approval queue to a baseline employee because designated HoDs need no HR-admin role', () => {
    const attendance = groups(['USER']).find((g) => g.label === 'Attendance & Shifts')
    expect(attendance?.children.map((child) => child.to)).toEqual(['/attendance/regularization-approvals'])
  })

  it('keeps the other Attendance & Shifts administration links hidden from a baseline employee', () => {
    const attendance = groups(['USER']).find((g) => g.label === 'Attendance & Shifts')
    expect(attendance?.children.map((child) => child.to)).not.toContain('/attendance/periods')
    expect(attendance?.children.map((child) => child.to)).not.toContain('/admin/attendance/devices')
  })
})

describe('System Administration navigation', () => {
  it('keeps e-Personal File configuration out of Leave Management', () => {
    expect(leaveLinks(['SYSTEM_ADMIN'], ['PERSONAL_FILE_CONFIG_VIEW'])).not.toContain('/admin/personal-file/configuration')
  })

  it('groups e-Personal File Configuration, Employee Onboarding, and Device Management under System Administration', () => {
    const group = systemAdministrationGroup(['SYSTEM_ADMIN'], ['USER_VIEW', 'PERSONAL_FILE_CONFIG_VIEW', 'DEVICE_REVIEW_VIEW'])
    expect(group?.children.map((child) => child.to)).toEqual([
      '/admin/users',
      '/admin/personal-file/configuration',
      '/admin/attendance/devices',
    ])
  })

  it('renames the /admin/users entry to User Onboarding and Biometric Registration', () => {
    const group = systemAdministrationGroup(['SYSTEM_ADMIN'], ['USER_VIEW'])
    expect(group?.children.find((child) => child.to === '/admin/users')?.label).toBe('User Onboarding and Biometric Registration')
  })

  it('gates Device Management & Approvals on DEVICE_REVIEW_VIEW, not a role, and hides it without that permission', () => {
    expect(systemAdministrationGroup(['SYSTEM_ADMIN'], ['DEVICE_REVIEW_VIEW'])?.children.map((child) => child.to))
      .toContain('/admin/attendance/devices')
    expect(systemAdministrationGroup(['HR_ADMIN'], [])?.children.map((child) => child.to) ?? [])
      .not.toContain('/admin/attendance/devices')
  })
})

describe('DB-backed finance and co-op navigation', () => {
  it('shows CPF Trust to the assigned CPF maker/checker roles', () => {
    expect(groups(['FIN_MAKER_CPF']).find((g) => g.label === 'CPF Trust')).toBeDefined()
    expect(groups(['FIN_ADMIN_CPF']).find((g) => g.label === 'CPF Trust')).toBeDefined()
    expect(groups(['FIN_ADMIN']).find((g) => g.label === 'CPF Trust')).toBeDefined()
    for (const role of ['FINANCE_ADMIN', 'CPF_ADMIN', 'SUPER_ADMIN']) {
      expect(groups([role]).find((g) => g.label === 'CPF Trust')).toBeUndefined()
    }
  })

  it('shows Co-op workspaces to the assigned JCIECCS maker/checker roles', () => {
    const labels = groups(['JCIECCS_MAKER']).map((g) => g.label)
    expect(labels).toContain('JCIECCS Workspace')
    expect(groups(['JCIECCS_MAKER']).find((g) => g.label === 'JCIECCS Workspace')?.children.map((item) => item.to))
      .toEqual(expect.arrayContaining(['/jcieccs', '/jcieccs/members/directory', '/jcieccs/loans/active', '/jcieccs/payroll-recovery/demands']))
    expect(flatNavItemsForRoles(['JCIECCS_ADMIN']).map((item) => item.to)).toContain('/jcieccs')
  })
})

describe('baseline employee navigation', () => {
  it('keeps Employee Workspace functions on the dashboard, not in the side menu', () => {
    const sidebar = flatNavItemsForRoles(['USER']).map((item) => item.to)
    const dashboard = dashboardNavItemsForRoles(['USER']).map((item) => item.to)
    expect(sidebar).not.toContain('/pf-statement')
    expect(sidebar).not.toContain('/attendance')
    expect(dashboard).toEqual(expect.arrayContaining(['/pf-statement', '/attendance', '/leaves', '/form16', '/loans']))
    // The former standalone "CPF Loans & Advances Simulator" dashboard action was merged into /loans
    // (Check Eligibility & Apply tab) - it must not reappear as its own dashboard entry.
    expect(dashboard).not.toContain('/ess/cpf/loan-simulator')
  })

  it('does not expose Profile as a side-menu entry', () => {
    expect(flatNavItemsForRoles(['EMPLOYEE']).map((item) => item.to)).not.toContain('/profile')
  })
})

describe('employee self-change navigation', () => {
  it('offers the four self-change pages as dashboard actions, not a side-menu group', () => {
    const selfChangePages = [
      '/ess/personal-particulars',
      '/ess/qualifications',
      '/ess/family-nominees',
      '/ess/data-governance',
    ]
    expect(groups(['EMPLOYEE']).find((g) => g.label === 'My Change Requests')).toBeUndefined()
    expect(dashboardNavItemsForRoles(['EMPLOYEE']).map((item) => item.to)).toEqual(expect.arrayContaining(selfChangePages))
    const flat = navEntriesForRoles(['EMPLOYEE'], null, []).filter((entry) => !isNavGroup(entry)).map((entry) => entry.to)
    expect(flat).not.toEqual(expect.arrayContaining([
      '/ess/personal-particulars',
      '/ess/qualifications',
      '/ess/family-nominees',
      '/ess/data-governance',
    ]))
  })
})

describe('TDS Workspace navigation', () => {
  it('shows the TDS Workspace Dashboard and Tax Regime Declaration to a baseline employee, in both the sidebar and the dashboard', () => {
    const tdsGroup = groups(['USER']).find((g) => g.label === 'TDS Workspace')
    expect(tdsGroup).toBeDefined()
    expect(tdsGroup?.to).toBe('/tds-workspace')
    expect(tdsGroup?.children.map((c) => c.to)).toEqual(['/tds-workspace', '/self-service/tax-regime-declaration'])

    expect(flatNavItemsForRoles(['USER']).map((item) => item.to)).toContain('/self-service/tax-regime-declaration')
    expect(dashboardNavItemsForRoles(['USER']).map((item) => item.to)).toContain('/self-service/tax-regime-declaration')
  })

  it('keeps TDS Workspace independent of the Payroll Workspace group', () => {
    const tdsGroup = groups(['EMPLOYEE']).find((g) => g.label === 'TDS Workspace')
    expect(tdsGroup).toBeDefined()
    expect(tdsGroup?.children.map((c) => c.to)).not.toContain('/claims-bill-workspace/payroll-workspace')
  })

  it('hides TDS Workspace from a role with no employee-facing access and no baseline USER role', () => {
    expect(groups(['JCIECCS_ADMIN']).find((g) => g.label === 'TDS Workspace')).toBeUndefined()
  })
})

describe('Payroll Workspace navigation', () => {
  const claimsBillGroup = (roles: string[] = [], permissions: string[] = []) =>
    groups(roles, permissions).find((g) => g.label === 'Employee Claims & Reimbursements')

  it('surfaces the unified Payroll Workspace tile for CLAIMS_BILL_* permissions, same as the rest of the group', () => {
    const group = claimsBillGroup([], ['CLAIMS_BILL_VIEW'])
    expect(group).toBeDefined()
    expect(group?.children.map((c) => c.to)).toContain('/claims-bill-workspace/payroll-workspace')
  })

  it('does not surface the Employee Claims & Reimbursement group (or the Payroll Workspace tile) for a role/permission set with neither', () => {
    expect(claimsBillGroup(['EMPLOYEE'], ['LEAVE_APPROVE'])).toBeUndefined()
  })

  it('hides an empty claims group for a Payroll Masters role until a child permission is granted', () => {
    const group = claimsBillGroup(['HR_ADMIN_BILL'])
    expect(group).toBeUndefined()

    const withPermission = claimsBillGroup(['HR_ADMIN_BILL'], ['CLAIMS_BILL_VIEW'])
    expect(withPermission?.children.map((c) => c.to)).toContain('/claims-bill-workspace/payroll-workspace')
  })
})


describe('Employee Claims & Reimbursement self-service access', () => {
  const claimGroup = (roles: string[], permissions: string[] = []) =>
    groups(roles, permissions).find((g) => g.label === 'Employee Claims & Reimbursements')
  it('shows all three workspaces to USER without granting staff-only navigation', () => {
    const group = claimGroup(['USER'])
    expect(group?.children.map((c) => c.to)).toEqual([
      '/claims-bill-workspace/cea', '/claims-bill-workspace/tada-workspace', '/medical-claims/workspace',
    ])
    expect(group?.to).toBeUndefined()
  })
  it('retains employee links alongside Personnel and Establishment roles', () => {
    const group = claimGroup(['USER', 'HR_ADMIN_PERS', 'HR_ADMIN_EST'])
    expect(group?.children.map((c) => c.to)).toContain('/claims-bill-workspace/tada-workspace')
    expect(group?.children.map((c) => c.to)).not.toContain('/claims-bill-workspace/payroll-workspace')
  })
  it('allows submission permissions to reveal their workspaces', () => {
    expect(claimGroup([], ['TRAVEL_CLAIM_SUBMIT', 'MEDICAL_CLAIM_SUBMIT'])?.children.map((c) => c.to)).toEqual([
      '/claims-bill-workspace/tada-workspace', '/medical-claims/workspace',
    ])
  })
  it('preserves staff access and hides the group from unrelated accounts', () => {
    expect(claimGroup(['USER'], ['CLAIMS_BILL_VIEW'])?.children.map((c) => c.to)).toEqual(expect.arrayContaining([
      '/claims-bill-workspace', '/claims-bill-workspace/payroll-workspace',
    ]))
    expect(claimGroup(['JCIECCS_ADMIN'])).toBeUndefined()
  })
})


describe('requested sidebar order and nesting', () => {
  it('orders all visible workspaces and nests the moved destinations', () => {
    const roles = ['USER', 'HR_ADMIN', 'SUPER_ADMIN', 'FIN_ADMIN', 'COOP_ADMIN']
    const entries = navEntriesForRoles(roles, null, ['USER_VIEW', 'REMITTANCE_VIEW', 'POST_RP_CASE_VIEW'])
    expect(entries.map((entry) => entry.label)).toEqual([
      'Dashboard', 'IPR Workspace', 'System Administration', 'Master Data Console', 'PIMS Workspace',
      'Attendance & Shifts', 'Leave Management', 'ALMS Reports & Muster',
      'Employee Claims & Reimbursements', 'TDS Workspace', 'Payments & Remittances',
      'CPF Trust', 'JCIECCS Workspace',
    ])
    const children = (label: string) => entries.filter(isNavGroup).find((entry) => entry.label === label)?.children ?? []
    expect(children('System Administration').map((item) => item.to)).toContain('/migration')
    expect(children('System Administration').map((item) => item.to)).toContain('/audit-logs')
    expect(children('PIMS Workspace').map((item) => item.to)).toContain('/disciplinary')
    expect(children('PIMS Workspace').map((item) => item.to)).toContain('/pims/post-management/rp-cases')
    expect(children('CPF Trust').find((item) => item.to === '/payroll/trust/reports')?.label).toBe('CPF Reports & Registers')
  })
  it('preserves access restrictions for moved destinations', () => {
    const employee = flatNavItemsForRoles(['USER']).map((item) => item.to)
    expect(employee).not.toContain('/migration')
    expect(employee).not.toContain('/disciplinary')
    expect(employee).not.toContain('/payroll/trust/reports')
    expect(groups([], ['POST_RP_CASE_VIEW']).find((group) => group.label === 'PIMS Workspace')?.children.map((item) => item.to)).toContain('/pims/post-management/rp-cases')
  })
})

describe('Leave Application Log navigation', () => {
  it('shows the submenu only after the report access check grants it', () => {
    const path = '/leave/application-log'
    expect(flatNavItemsForRoles(['USER']).map(item => item.to)).not.toContain(path)
    expect(flatNavItemsForRoles(['USER'], null, ['LEAVE_APPLICATION_LOG_VIEW']).map(item => item.to)).toContain(path)
  })
})

describe('IPR employee and restricted workspace navigation', () => {
  it.each([['USER'], ['EMPLOYEE'], ['FIN_ADMIN_CPF'], ['HR_MAKER_PERS'], ['CUSTOM_STAFF'], []])(
    'shows My IPR in the workspace and dashboard regardless of assigned roles: %j', (...roles) => {
      const workspace = groups(roles).find((group) => group.label === 'IPR Workspace')
      expect(workspace?.children.map((item) => item.to)).toEqual(['/self-service/ipr'])
      const dashboard = dashboardNavItemsForRoles(roles).map((item) => item.to)
      expect(dashboard.filter((path) => path === '/self-service/ipr')).toHaveLength(1)
      expect(dashboard).not.toContain('/hr/ipr')
      expect(dashboard).not.toContain('/vigilance/ipr')
    },
  )

  it.each([
    ['IPR_COLLECTION_MANAGE', '/hr/ipr', '/vigilance/ipr'],
    ['IPR_ANALYTICS_VIEW', '/vigilance/ipr', '/hr/ipr'],
  ])('limits privileged siblings to their specific permission: %s', (permission, allowed, denied) => {
    const workspace = groups(['USER'], [permission]).find((group) => group.label === 'IPR Workspace')
    expect(workspace?.children.map((item) => item.to)).toEqual(['/self-service/ipr', allowed])
    const dashboard = dashboardNavItemsForRoles(['USER'], null, [permission]).map((item) => item.to)
    expect(dashboard).toContain(allowed)
    expect(dashboard).not.toContain(denied)
  })

  it('shows all three actions only when both administrative permissions are present', () => {
    const permissions = ['IPR_COLLECTION_MANAGE', 'IPR_ANALYTICS_VIEW']
    expect(groups(['HR_ADMIN'], permissions).find((group) => group.label === 'IPR Workspace')?.children.map((item) => item.to))
      .toEqual(['/self-service/ipr', '/hr/ipr', '/vigilance/ipr'])
  })
})
