import type { LucideIcon } from 'lucide-react'
import {
  BarChart3,
  Banknote,
  Building2,
  Calculator,
  CalendarCheck,
  CalendarClock,
  Camera,
  CircleDollarSign,
  ClipboardCheck,
  Coins,
  FileSignature,
  FileText,
  Gavel,
  GraduationCap,
  HandCoins,
  HeartPulse,
  History,
  Landmark,
  LayoutDashboard,
  LayoutGrid,
  ListChecks,
  MoveRight,
  PiggyBank,
  Plane,
  ReceiptText,
  Scale,
  ScrollText,
  ShieldAlert,
  ShieldCheck,
  TrendingUp,
  UploadCloud,
  UserCheck,
  Users,
  Wrench,
} from 'lucide-react'
import type { Role } from '../../types/auth'
import type { EmploymentCategory } from '../../types/api'
import { PIMS_FUNCTIONS, PIMS_GROUPS } from '../pims/pims-navigation'

export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  roles: Role[]
  /** DB-backed (GET /api/auth/me) any-of match, evaluated alongside `roles` (visible if either matches) - for items gated by real RBAC permissions rather than the legacy JWT-claim role vocabulary. See navEntriesForRoles. */
  permissions?: string[]
  /** Shown in the mobile bottom nav (kept short - max ~5 items fit comfortably). */
  primary?: boolean
  /** Baseline ESS item shown even when a token's roles couldn't be parsed at all (see navEntriesForRoles). */
  essDefault?: boolean
  /** Available to every signed-in account, independent of its assigned role vocabulary. Used only inside protected app navigation. */
  authenticatedDefault?: boolean
  /** Available from the dashboard's Employee Workspace actions, but deliberately omitted from the side menu. */
  dashboardOnly?: boolean
  /** Plain-language explanation shown when a dashboard action is hovered. */
  description?: string
  /** Shown only when the signed-in user's own EmploymentCategory (useMyEmploymentCategory) strictly equals this - e.g. e-Service Book, REGULAR only. Unset means no gating. */
  requiresEmploymentCategory?: EmploymentCategory
}

/**
 * A collapsible sidebar section (UAT issue #3 - "sidebar hierarchy cleanup",
 * replacing ~15 flat HR/admin links with grouped PIMS / ALMS sections).
 * `to`, if set, makes the group header itself a link (e.g. to that module's
 * own dashboard) in addition to the expand/collapse toggle - only
 * "PIMS Workspace" uses this, since it has a real landing page at /pims.
 */
export interface NavGroup {
  label: string
  icon: LucideIcon
  roles: Role[]
  /** Permission-based group visibility for DB-backed RBAC routes. */
  permissions?: string[]
  to?: string
  children: NavItem[]
}

export type NavEntry = NavItem | NavGroup

export function isNavGroup(entry: NavEntry): entry is NavGroup {
  return 'children' in entry
}

const ALL_STAFF: Role[] = ['EMPLOYEE', 'HR_ADMIN', 'FINANCE_ADMIN', 'CPF_ADMIN', 'COOP_ADMIN', 'SUPER_ADMIN']
// Every provisioned employee also has the baseline USER role. Leave routing is post-based, so a
// forwarding/sanctioning workbench must not be hidden merely because the incumbent has no HR role.
const LEAVE_WORKBENCH_ROLES: Role[] = [...ALL_STAFF, 'USER']
const HR_ADMIN: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST', 'SUPER_ADMIN']
// Gated purely by the BAS_IMPORT_VIEW permission (V249) so HR_ADMIN_PERS/HR_ADMIN_EST, who get
// that permission but not the HR_ADMIN/SYSTEM_ADMIN roles, can also reach the review screen.
const BAS_LOG_IMPORT_ROLES: Role[] = []
const BAS_LOG_IMPORT_PERMISSIONS = ['BAS_IMPORT_VIEW']
const HR_MASTER_DATA_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS']
const HR_DIRECTORY_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'HR_ADMIN_EST', 'HR_MAKER_EST', 'SUPER_ADMIN']
const FINANCE_ADMIN: Role[] = ['FINANCE_ADMIN', 'SUPER_ADMIN']
// Payroll Batch disbursement is also available to the designated HR Bill administrator and
// Finance Disbursement administrator; this list is intentionally narrower than FINANCE_ADMIN.
const ALMS_REPORT_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST', 'FINANCE_ADMIN', 'SUPER_ADMIN']
const SUPER_ADMIN: Role[] = ['SUPER_ADMIN']
/** Matches PayrollMasterController's own @PreAuthorize (HR_ADMIN_BILL added via its PAYROLL_MASTER_APPROVE permission grant - see V97/V203). */
const PAYROLL_MASTER_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_BILL', 'BILL_SUPERVISOR', 'FINANCE_ADMIN']
/** Employee Claims & Bill Workspace - CLAIMS_BILL_VIEW/PREPARE/REVIEW/FINALIZE and ARREAR_BILL_* are granted only to HR_ADMIN and HR_ADMIN_BILL (V203). Deliberately excludes FINANCE_ADMIN/BILL_SUPERVISOR: financial approval and disbursement stay on Finance's own screens, never this workspace's. */
const CLAIMS_BILL_WORKSPACE_PERMISSIONS = ['CLAIMS_BILL_VIEW', 'CLAIMS_BILL_PREPARE', 'ARREAR_BILL_PREPARE']
/** TA4 HR Bill Receipt and Verification workspace - granted to HR_MAKER_BILL/HR_ADMIN_BILL/HR_ADMIN (V217). */
const TRAVEL_CLAIM_PHYSICAL_RECEIPT_PERMISSIONS = ['TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW']
/** TA5 Finance Bill Examination, Approval, and Payment Recording workspace - granted to FIN_MAKER_DISB/FIN_ADMIN_DISB/FIN_ADMIN and (read-only) HR_ADMIN_BILL/HR_ADMIN (V219). */
const TRAVEL_CLAIM_FINANCE_PERMISSIONS = ['TRAVEL_CLAIM_FINANCE_VIEW']
const TADA_WORKSPACE_PERMISSIONS = ['TADA_MASTER_VIEW', ...TRAVEL_CLAIM_PHYSICAL_RECEIPT_PERMISSIONS, ...TRAVEL_CLAIM_FINANCE_PERMISSIONS]
/** Medical Bill Workspace (MED-1 through MED-11) - one combined page whose tabs self-gate by permission; this list covers every staff-facing role that needs the sidebar entry beyond the ESS dashboard tile every employee already gets via MEDICAL_CLAIM_SUBMIT. */
const MEDICAL_WORKSPACE_STAFF_PERMISSIONS = ['MEDICAL_RATE_MASTER_VIEW', 'MEDICAL_CLAIM_BILL_SECTION_VIEW', 'MEDICAL_CLAIM_FINANCE_VIEW']
/** CEA (Children Education Allowance) 7-tab workspace (V265) - replaces the former hardcoded roles=['HR_ADMIN', 'FINANCE_ADMIN'] gate (FINANCE_ADMIN was never a seeded role). The workspace page itself tab-gates further by the more specific CEA_* permission each tab needs. */
const CEA_WORKSPACE_PERMISSIONS = ['CEA_CLAIM_VIEW', 'CEA_HR_VIEW', 'CEA_FINANCE_VIEW', 'CEA_REGISTER_VIEW']
/** Matches CpfTrustController/CpfLoanController's own @PreAuthorize exactly. */
const CPF_TRUST_ROLES: Role[] = ['FIN_ADMIN_CPF', 'FIN_MAKER_CPF', 'FIN_ADMIN']
/** Matches JciEccsLoanController/JciEccsMemberController/JciEccsPayrollBatchController's own @PreAuthorize exactly. */
const JCIECCS_ROLES: Role[] = ['COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN', 'JCIECCS_ADMIN', 'JCIECCS_MAKER']
/** Matches JciEccsMigrationController's own @PreAuthorize exactly (narrower than JCIECCS_ROLES - no FINANCE_ADMIN). */
const JCIECCS_MIGRATION_ROLES: Role[] = ['COOP_ADMIN', 'SUPER_ADMIN', 'JCIECCS_ADMIN']
/** Separation/no-dues clearance is an HR-owned process as much as a co-op one - widened beyond JCIECCS_ROLES. Backed by JciEccsSettlementController, which itself only accepts JCIECCS_ROLES - HR_ADMIN can view/reach the page but the underlying API calls still enforce the narrower set. */
const JCIECCS_SETTLEMENT_ROLES: Role[] = ['HR_ADMIN', 'COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN']
/** Keep the PIMS Workspace parent aligned with its child routes: any permission that exposes a child also exposes its parent. */
const PIMS_WORKSPACE_PERMISSIONS = [...new Set(PIMS_FUNCTIONS.flatMap((functionDefinition) => functionDefinition.permissions ?? []))]

/**
 * The full sidebar, top to bottom: Dashboard followed by the regrouped
 * HR/PIMS/ALMS admin section, then Finance and Super Admin. Employee
 * self-service functions are available as dashboard actions instead of
 * competing for working space in the side menu.
 * (unaffected by the regrouping below - primary/essDefault only ever apply
 * here, so the mobile bottom nav and the no-roles-parsed fallback are both
 * untouched), then the regrouped HR/PIMS/ALMS admin section, then Finance
 * and Super Admin.
 *
 * Routes are this app's real registered routes (see App.tsx). The UAT
 * ticket's own shorthand paths (/directory, /onboarding, /leave,
 * /admin/sanctioned-posts, /leave/sanctions, /regularization-approvals,
 * /admin/master-data, /admin/apar-cycles) don't exist in this app and were
 * not created as new dead routes - the real, already-registered routes for
 * the same pages were reused instead.
 *
 * Three previously-flat links (Leave Types & Cadre Eligibility, Holiday &
 * RH Calendars) were removed entirely from this sidebar per the UAT ticket
 * and are now reachable only as tiles inside the Master Data Console (see
 * MasterDataConsolePage.tsx); Functional & Statutory Roles is both a
 * PIMS Workspace sub-item here and a console tile there, satisfying "no
 * duplicate top-level flat link" (its only sidebar appearance is nested,
 * not flat) while staying discoverable from the console too.
 */
export const NAV_ENTRIES: NavEntry[] = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, roles: ALL_STAFF, primary: true, essDefault: true },
  { label: 'IPR Workspace', icon: ShieldCheck, roles: [], permissions: ['IPR_COLLECTION_MANAGE', 'IPR_ANALYTICS_VIEW'], children: [
    { to: '/self-service/ipr', label: 'My IPR', icon: FileSignature, roles: [], essDefault: true, authenticatedDefault: true, description: 'File your annual Immovable Property Return, download submitted PDFs and check access history.' },
    { to: '/hr/ipr', label: 'Collection & Compliance', icon: ClipboardCheck, roles: [], permissions: ['IPR_COLLECTION_MANAGE'] },
    { to: '/vigilance/ipr', label: 'Confidential Analytics', icon: BarChart3, roles: [], permissions: ['IPR_ANALYTICS_VIEW'] },
  ] },
  {
    label: 'System Administration',
    icon: ShieldCheck,
    roles: HR_ADMIN,
    permissions: ['USER_VIEW', 'PERSONAL_FILE_CONFIG_VIEW', 'DEVICE_REVIEW_VIEW'],
    children: [
      { to: '/migration', label: 'Legacy Migration Workbench', icon: UploadCloud, roles: HR_ADMIN },
      { to: '/audit-logs', label: 'Audit Trail Logs', icon: ShieldCheck, roles: SUPER_ADMIN },
      { to: '/admin/users', label: 'User Onboarding and Biometric Registration', icon: UserCheck, roles: [], permissions: ['USER_VIEW'] },
      { to: '/admin/personal-file/configuration', label: 'e-Personal File Configuration', icon: FileText, roles: [], permissions: ['PERSONAL_FILE_CONFIG_VIEW'] },
      { to: '/admin/attendance/devices', label: 'Device Management & Approvals', icon: Wrench, roles: [], permissions: ['DEVICE_REVIEW_VIEW'] },
    ],
  },
  { to: '/admin/masters', label: 'Master Data Console', icon: Building2, roles: HR_MASTER_DATA_ROLES },
  { label: 'PIMS Workspace', icon: LayoutGrid, roles: HR_DIRECTORY_ROLES, permissions: [...PIMS_WORKSPACE_PERMISSIONS, 'POST_RP_CASE_VIEW', 'POST_RP_CASE_CREATE', 'POST_RP_CASE_RECORD', 'POST_RP_CASE_APPROVE'], to: '/pims', children: [ ...PIMS_FUNCTIONS.map<NavItem>((f) => ({ to: f.route, label: `${PIMS_GROUPS.find((g) => g.id === f.group)?.label}: ${f.shortLabel}`, icon: f.icon, roles: [...f.roles, 'HR_ADMIN_PERS'], permissions: f.permissions, description: f.description, dashboardOnly: f.id === 'ltc-my' })), { to: '/disciplinary', label: 'Disciplinary Case', icon: Gavel, roles: HR_ADMIN }, { to: '/pims/post-management/rp-cases', label: 'R&P Case Management', icon: Scale, roles: [], permissions: ['POST_RP_CASE_VIEW', 'POST_RP_CASE_CREATE', 'POST_RP_CASE_RECORD', 'POST_RP_CASE_APPROVE'] } ] },
  {
    label: 'Attendance & Shifts',
    icon: Camera,
    // Regularization approval is routed to the designated HoD, who may have only the
    // baseline USER/EMPLOYEE role. Other attendance administration remains HR-only below.
    roles: LEAVE_WORKBENCH_ROLES,
    children: [
      { to: '/attendance', label: 'Biometric Attendance', icon: Camera, roles: HR_ADMIN },
      { to: '/attendance/regularization-approvals', label: 'Regularization Approvals', icon: Wrench, roles: LEAVE_WORKBENCH_ROLES },
      { to: '/attendance/periods', label: 'Payroll Period Finalisation', icon: CalendarClock, roles: HR_ADMIN, permissions: ['ATTENDANCE_PERIOD_VIEW'] },
      { to: '/attendance/bas-log-import', label: 'BAS Log Import', icon: UploadCloud, roles: BAS_LOG_IMPORT_ROLES, permissions: BAS_LOG_IMPORT_PERMISSIONS },
      { to: '/attendance/office-concessions', label: 'Office Attendance Concessions', icon: CalendarClock, roles: HR_ADMIN, permissions: ['ATTENDANCE_OFFICE_CONCESSION_MANAGE'] },
      { to: '/admin/attendance/rosters', label: 'Duty Rosters & Shifts', icon: CalendarClock, roles: HR_ADMIN },
    ],
  },
  {
    // ONE Leave Management group for every leave screen. The workbench is visible to every employee;
    // its backend exposes only applications currently assigned to the signed-in employee's route.
    label: 'Leave Management',
    icon: CalendarCheck,
    roles: ALL_STAFF,
    children: [
      { to: '/leaves', label: 'Apply & My Leaves', icon: CalendarCheck, roles: ALL_STAFF, primary: true, essDefault: true, dashboardOnly: true, description: 'Apply for leave and follow the status of your requests.' },
      { to: '/self-service/leave/encashment', label: 'EL Encashment', icon: CircleDollarSign, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Apply to receive payment for eligible earned leave.' },
      { to: '/self-service/leave/encashment', label: 'EL Encashment Finance Queue', icon: CircleDollarSign, roles: ['FINANCE_ADMIN', 'FIN_ADMIN_DISB', 'FIN_MAKER_DISB'], description: 'Review HR-cleared in-service EL encashment applications.' },
      { to: '/tours', label: 'Apply & My Tours', icon: Plane, roles: LEAVE_WORKBENCH_ROLES, essDefault: true, description: 'Apply for local and outstation tours and track sanction.' },
      { to: '/tour-approvals', label: 'Tour Approval / Forwarding', icon: ClipboardCheck, roles: LEAVE_WORKBENCH_ROLES },
      { to: '/leave-approvals', label: 'Sanction / Forwarding Workbench', icon: ClipboardCheck, roles: LEAVE_WORKBENCH_ROLES },
      { to: '/leave/application-log', label: 'Leave Application Log', icon: History, roles: [], permissions: ['LEAVE_APPLICATION_LOG_VIEW'] },
      { to: '/leave/administration', label: 'Leave Administration (Late Attendance / CL Penalties)', icon: ShieldCheck, roles: [], permissions: ['ATTENDANCE_LATE_CONDONATION_VIEW', 'ATTENDANCE_LATE_CONDONATION_APPROVE', 'ATTENDANCE_CL_PENALTY_REVERSE', 'LATE_CONDONATION_VIEW', 'LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_SUBMIT', 'LATE_CONDONATION_HR_REVIEW', 'LATE_CONDONATION_RETURN_TO_MAKER', 'LATE_CONDONATION_FORWARD', 'LATE_CONDONATION_COMPILE', 'LATE_CONDONATION_POST_REVERSAL', 'LATE_CONDONATION_CLOSE_CYCLE', 'LATE_CONDONATION_REPORT'] },
      { to: '/leave/financial-processing', label: 'Financial Processing & Supplementary Disbursement', icon: Banknote, roles: ['FINANCE_ADMIN'], permissions: ['DISBURSEMENT_PREPARE', 'DISBURSEMENT_AUTHORIZE', 'DISBURSEMENT_REVERSE'] },
      { to: '/admin/leave/baseline-takeon', label: 'Leave Baseline Take-On', icon: History, roles: ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS'] },
      { to: '/admin/master/leave-types', label: 'Leave Types & Eligibility', icon: ClipboardCheck, roles: HR_ADMIN },
      { to: '/admin/leave/sanction-authority', label: 'Sanction Authority & Routing', icon: ShieldCheck, roles: [], permissions: ['LEAVE_AUTHORITY_RULE_VIEW'] },
      { to: '/admin/leave/policy-governance', label: 'Leave Rules & Configuration', icon: ShieldCheck, roles: [], permissions: ['LEAVE_POLICY_VIEW'] },
    ],
  },
  { to: '/admin/reports/alms', label: 'ALMS Reports & Muster', icon: BarChart3, roles: ALMS_REPORT_ROLES },
  {
    label: 'Employee Claims & Reimbursements',
    icon: Banknote,
    roles: ['USER', ...PAYROLL_MASTER_ROLES, ...FINANCE_ADMIN],
    permissions: ['TRAVEL_CLAIM_SUBMIT', 'MEDICAL_CLAIM_SUBMIT', ...CLAIMS_BILL_WORKSPACE_PERMISSIONS, ...TADA_WORKSPACE_PERMISSIONS, ...MEDICAL_WORKSPACE_STAFF_PERMISSIONS, ...CEA_WORKSPACE_PERMISSIONS],
    // Employees expand this group; the Overview child remains staff-only.
    children: [
      { to: '/claims-bill-workspace', label: 'Overview', icon: Banknote, roles: [], permissions: CLAIMS_BILL_WORKSPACE_PERMISSIONS },
      { to: '/claims-bill-workspace/payroll-workspace', label: 'Payroll Workspace', icon: LayoutDashboard, roles: [], permissions: CLAIMS_BILL_WORKSPACE_PERMISSIONS },
      { to: '/claims-bill-workspace/cea', label: 'Children Education Allowance', icon: GraduationCap, roles: ['USER'], permissions: CEA_WORKSPACE_PERMISSIONS },
      { to: '/claims-bill-workspace/tada-workspace', label: 'TA/DA Workspace', icon: ReceiptText, roles: ['USER'], permissions: ['TRAVEL_CLAIM_SUBMIT', ...TADA_WORKSPACE_PERMISSIONS] },
      { to: '/medical-claims/workspace', label: 'Medical Bill Workspace', icon: HeartPulse, roles: ['USER'], permissions: ['MEDICAL_CLAIM_SUBMIT', ...MEDICAL_WORKSPACE_STAFF_PERMISSIONS] },
    ],
  },
  {
    label: 'TDS Workspace',
    icon: Calculator,
    roles: ALL_STAFF,
    to: '/tds-workspace',
    children: [
      { to: '/tds-workspace', label: 'Dashboard', icon: Calculator, roles: ALL_STAFF, essDefault: true, description: 'Salary TDS review and approval, declaration compliance, and your own declaration and statement.' },
      { to: '/self-service/tax-regime-declaration', label: 'Tax Regime Declaration', icon: Calculator, roles: ALL_STAFF, essDefault: true, description: 'Choose your Old or New income-tax regime for the current financial year.' },
    ],
  },
  {
    label: 'Payments & Remittances',
    icon: Landmark,
    roles: [],
    permissions: ['REMITTANCE_VIEW', 'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY'],
    to: '/remittance-workspace',
    children: [
      { to: '/remittance-workspace', label: 'Workspace', icon: Landmark, roles: [], permissions: ['REMITTANCE_VIEW', 'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY'], description: 'Prepare, authorize, bank-submit and reconcile salary and claim/leave/terminal-settlement payments.' },
    ],
  },
  {
    label: 'CPF Trust',
    icon: Landmark,
    roles: CPF_TRUST_ROLES,
    children: [
      { to: '/payroll/trust/reports', label: 'CPF Reports & Registers', icon: BarChart3, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/members', label: 'CPF Trust Members', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/passbook', label: 'CPF Passbook', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/interest-rates', label: 'CPF Rate of Interest Entry', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/interest-management', label: 'CPF Interest Management', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/withdrawal-rules', label: 'CPF Withdrawal Rule Engine', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/incoming-transfers', label: 'Incoming Fund Transfers', icon: Landmark, roles: CPF_TRUST_ROLES },
      { to: '/payroll/trust/loans', label: 'CPF Loan & Recovery Desk', icon: HandCoins, roles: CPF_TRUST_ROLES },
      { to: '/admin/cpf/disputes', label: 'CPF Transaction Disputes', icon: Gavel, roles: CPF_TRUST_ROLES },
    ],
  },
  {
    label: 'JCIECCS Workspace',
    icon: Landmark,
    roles: JCIECCS_ROLES,
    children: [
      { to: '/jcieccs', label: 'Overview', icon: LayoutDashboard, roles: JCIECCS_ROLES },
      { to: '/jcieccs/members/directory', label: 'Member Directory', icon: Users, roles: JCIECCS_ROLES },
      { to: '/jcieccs/members/thrift-ledger', label: 'Thrift Fund Ledger', icon: PiggyBank, roles: JCIECCS_ROLES },
      { to: '/jcieccs/members/staging', label: 'Migration / Staging', icon: UploadCloud, roles: JCIECCS_MIGRATION_ROLES },
      { to: '/jcieccs/admin/loan-masters', label: 'Loan Products & Interest Rates', icon: Wrench, roles: ['JCIECCS_ADMIN'] },
      { to: '/jcieccs/loans/active', label: 'Active Loans', icon: ListChecks, roles: JCIECCS_ROLES },
      { to: '/jcieccs/loans/apply', label: 'New Loan Application & Disbursal', icon: FileSignature, roles: JCIECCS_ROLES },
      { to: '/jcieccs/loans/restructure', label: 'Restructure & Top-up', icon: TrendingUp, roles: JCIECCS_ROLES },
      { to: '/jcieccs/loans/requests', label: 'Loan Requests (Employee Submitted)', icon: ListChecks, roles: JCIECCS_ROLES },
      { to: '/jcieccs/loans/cash-repayment', label: 'Cash Repayments', icon: Banknote, roles: JCIECCS_ROLES },
      { to: '/jcieccs/payroll-recovery/demands', label: 'Monthly Demand Schedules', icon: ClipboardCheck, roles: JCIECCS_ROLES },
      { to: '/jcieccs/payroll-recovery/reconciliation', label: 'Deduction Reconciliation', icon: BarChart3, roles: JCIECCS_ROLES },
      { to: '/jcieccs/payroll-recovery/audit-trail', label: 'Priority Cascade Audit Trail', icon: History, roles: JCIECCS_ROLES },
      { to: '/jcieccs/payroll-recovery/integrity-check', label: 'Integrity Checker', icon: ShieldAlert, roles: JCIECCS_ROLES },
      { to: '/jcieccs/settlement/no-dues', label: 'Separation Clearance', icon: Scale, roles: JCIECCS_SETTLEMENT_ROLES },
    ],
  },
  { to: '/attendance', label: 'Attendance & Facial Punch', icon: Camera, roles: ALL_STAFF, primary: true, essDefault: true, dashboardOnly: true, description: 'Record your attendance or check your daily punch details.' },
  { to: '/ess/salary-slips', label: 'Salary Slips', icon: ScrollText, roles: ALL_STAFF, primary: true, essDefault: true, dashboardOnly: true, description: 'View your latest salary summary, download its PDF, or find archived slips.' },
  { to: '/service-book', label: 'e-Service Book & Career Timeline', icon: History, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Review your official service and career records.', requiresEmploymentCategory: 'REGULAR' },
  { to: '/my-transfers', label: 'My Transfers & Promotions', icon: MoveRight, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Track your transfer and promotion history.' },
  { to: '/apar', label: 'APAR Evaluation', icon: ClipboardCheck, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'View your performance appraisal information.' },
  { to: '/loans', label: 'Loans & Advances', icon: FileText, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'View your CPF and JCIECCS loans, check eligibility, and apply.' },
  { to: '/self-service/cea-claims', label: 'CEA / Hostel Subsidy', icon: GraduationCap, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Apply for or follow up on child education and hostel support.' },
  { to: '/self-service/nps-declaration', label: 'NPS Declaration', icon: FileSignature, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Declare your NPS contribution percentage for the current financial year.' },
  { to: '/self-service/tada-entitlement', label: 'My TA/DA Entitlement', icon: Plane, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'View the TA/DA rate ceiling and journey entitlement that apply to your Pay Scale and posting office.' },
  { to: '/self-service/travel-claims', label: 'TA/DA Travel Claims', icon: Plane, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Submit and track your TA/DA tour claims, journey legs, and overnight stays.' },
  { to: '/medical-claims/workspace', label: 'Medical Reimbursement Claims', icon: HeartPulse, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Submit and track your medical reimbursement claims, check policy-based eligibility, and view submitted versions.' },
  {
    label: 'My Change Requests',
    icon: UserCheck,
    roles: LEAVE_WORKBENCH_ROLES,
    children: [
      { to: '/ess/personal-particulars', label: 'Personal Particulars', icon: UserCheck, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Request an update to your personal details.' },
      { to: '/ess/qualifications', label: 'Qualifications', icon: GraduationCap, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Add or update your education and qualifications.' },
      { to: '/ess/family-nominees', label: 'Family & Nominees', icon: Users, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Maintain your family details and nominations.' },
      { to: '/ess/data-governance', label: 'Data Changes & Discrepancies', icon: ShieldAlert, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Report a correction needed in your employee records.' },
    ],
  },
  { to: '/ess/personal-file', label: 'My e-Personal File', icon: FileText, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'View the documents kept in your personnel file.' },
  { to: '/pf-statement', label: 'CPF Passbook', icon: Coins, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Check your CPF contributions and balance.' },
  { to: '/form16', label: 'Form-16', icon: ReceiptText, roles: ALL_STAFF, essDefault: true, dashboardOnly: true, description: 'Download your annual tax certificate.' },
]

function flattenLeaves(entries: NavEntry[]): NavItem[] {
  return entries.flatMap((entry) => (isNavGroup(entry) ? entry.children : [entry]))
}

function passesEmploymentCategoryGate(item: NavItem, employmentCategory: EmploymentCategory | null): boolean {
  if (employmentCategory === 'EXTERNAL_OFFICER' && [
    '/leaves', '/ess/salary-slips', '/service-book', '/attendance', '/pf-statement', '/form16', '/loans',
    '/self-service/leave/encashment', '/self-service/cea-claims', '/self-service/nps-declaration', '/self-service/tax-regime-declaration',
  ].some(path => item.to === path || item.to.startsWith(path + '/'))) return false
  return item.requiresEmploymentCategory === undefined || item.requiresEmploymentCategory === employmentCategory
}

function itemMatchesAccess(item: NavItem, roles: string[], employmentCategory: EmploymentCategory | null, permissions: string[]): boolean {
  return (item.authenticatedDefault || item.roles.some((r) => roles.includes(r))
    || (item.essDefault && roles.includes('USER'))
    || (item.permissions?.some((p) => permissions.includes(p)) ?? false))
    && passesEmploymentCategoryGate(item, employmentCategory)
}

/**
 * Role-filtered, group-aware sidebar tree - a group with zero visible children after filtering is
 * dropped entirely. Every provisioned HRMS account receives the DB-backed USER role; that baseline
 * role makes the flat ESS links visible even when the account also has a technical role such as
 * SYSTEM_ADMIN (which is intentionally not part of the old browser-role vocabulary). `employmentCategory`
 * (from useMyEmploymentCategory - defaults null, i.e. "not yet known/not REGULAR") additionally
 * strictly gates any item carrying requiresEmploymentCategory (currently just e-Service Book & Career
 * Timeline).
 */
export function navEntriesForRoles(roles: string[], employmentCategory: EmploymentCategory | null = null, permissions: string[] = []): NavEntry[] {
  const matchesItem = (item: NavItem) => !item.dashboardOnly && itemMatchesAccess(item, roles, employmentCategory, permissions)

  if (roles.length === 0 && permissions.length === 0) {
    // Keep universally available self-service links in their workspace even
    // while roles are unresolved; privileged siblings must remain hidden.
    return NAV_ENTRIES.flatMap<NavEntry>((entry) => {
      if (isNavGroup(entry)) {
        const children = entry.children.filter((item) => item.authenticatedDefault && matchesItem(item))
        return children.length ? [{ ...entry, children }] : []
      }
      return entry.essDefault && !entry.dashboardOnly && passesEmploymentCategoryGate(entry, employmentCategory) ? [entry] : []
    })
  }
  return NAV_ENTRIES.map((entry) => {
    if (isNavGroup(entry)) {
      const baselineEss = entry.children.some((child) => child.authenticatedDefault)
        || (roles.includes('USER') && entry.children.some((child) => child.essDefault))
      if (!entry.roles.some((r) => roles.includes(r))
        && !(entry.permissions?.some((p) => permissions.includes(p)) ?? false)
        && !baselineEss) return null
      const children = entry.children.filter((child) => matchesItem(child))
      return children.length > 0 ? { ...entry, children } : null
    }
    return matchesItem(entry) ? entry : null
  }).filter((entry): entry is NavEntry => entry !== null)
}

/** Mobile bottom nav's fixed 5-item set - flattened so a primary item would still surface even if it ever lived inside a group (none currently do). */
export function primaryNavItemsForRoles(roles: string[], employmentCategory: EmploymentCategory | null = null, permissions: string[] = []): NavItem[] {
  return flatNavItemsForRoles(roles, employmentCategory, permissions).filter((item) => item.primary)
}

/** Every leaf link visible to `roles`/`permissions`, groups flattened - for consumers (e.g. DashboardPage's quick-action tiles) that just want a flat clickable list, not the sidebar's grouped presentation. */
export function flatNavItemsForRoles(roles: string[], employmentCategory: EmploymentCategory | null = null, permissions: string[] = []): NavItem[] {
  return flattenLeaves(navEntriesForRoles(roles, employmentCategory, permissions))
}

/** Every permitted leaf action for the dashboard. This intentionally includes Employee Workspace actions that are hidden from the side menu. */
export function dashboardNavItemsForRoles(roles: string[], employmentCategory: EmploymentCategory | null = null, permissions: string[] = []): NavItem[] {
  if (roles.length === 0 && permissions.length === 0) {
    return flattenLeaves(NAV_ENTRIES).filter((item) => item.essDefault && passesEmploymentCategoryGate(item, employmentCategory))
  }
  return flattenLeaves(NAV_ENTRIES).filter((item) => itemMatchesAccess(item, roles, employmentCategory, permissions))
}
