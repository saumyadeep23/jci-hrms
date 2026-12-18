import type { NavItem } from '../layout/nav-config'

const MODULES = {
  ipr: { label: 'Immovable Property Return', color: 'border-emerald-200 bg-emerald-50 text-emerald-900', iconColor: 'bg-emerald-100 text-emerald-800' },
  attendance: { label: 'Attendance & Shifts', color: 'border-cyan-200 bg-cyan-50 text-cyan-900', iconColor: 'bg-cyan-100 text-cyan-800' },
  claims: { label: 'Employee Claims & Reimbursements', color: 'border-orange-200 bg-orange-50 text-orange-900', iconColor: 'bg-orange-100 text-orange-800' },
  cpf: { label: 'CPF Trust', color: 'border-teal-200 bg-teal-50 text-teal-900', iconColor: 'bg-teal-100 text-teal-800' },
  coop: { label: 'JCIECCS Workspace', color: 'border-fuchsia-200 bg-fuchsia-50 text-fuchsia-900', iconColor: 'bg-fuchsia-100 text-fuchsia-800' },
  leave: { label: 'Leave Management', color: 'border-emerald-200 bg-emerald-50 text-emerald-900', iconColor: 'bg-emerald-100 text-emerald-800' },
  loans: { label: 'Loans & Advances', color: 'border-lime-200 bg-lime-50 text-lime-900', iconColor: 'bg-lime-100 text-lime-800' },
  masters: { label: 'Master Data Console', color: 'border-stone-200 bg-stone-50 text-stone-900', iconColor: 'bg-stone-200 text-stone-800' },
  payments: { label: 'Payments & Remittances', color: 'border-sky-200 bg-sky-50 text-sky-900', iconColor: 'bg-sky-100 text-sky-800' },
  payroll: { label: 'Payroll & Pension', color: 'border-violet-200 bg-violet-50 text-violet-900', iconColor: 'bg-violet-100 text-violet-800' },
  pims: { label: 'PIMS Workspace', color: 'border-indigo-200 bg-indigo-50 text-indigo-900', iconColor: 'bg-indigo-100 text-indigo-800' },
  reports: { label: 'ALMS Reports & Muster', color: 'border-amber-200 bg-amber-50 text-amber-900', iconColor: 'bg-amber-100 text-amber-800' },
  system: { label: 'System Administration', color: 'border-rose-200 bg-rose-50 text-rose-900', iconColor: 'bg-rose-100 text-rose-800' },
  tds: { label: 'TDS Workspace', color: 'border-blue-200 bg-blue-50 text-blue-900', iconColor: 'bg-blue-100 text-blue-800' },
} as const

type ModuleKey = keyof typeof MODULES
function moduleFor(path: string): ModuleKey {
  if (/^\/(self-service\/ipr|hr\/ipr|vigilance\/ipr)(\/|$)/.test(path)) return 'ipr'
  if (/^\/(tds-workspace|form16|self-service\/tax-regime-declaration)(\/|$)/.test(path)) return 'tds'
  if (/^\/(payroll\/trust|admin\/cpf|pf-statement)(\/|$)/.test(path)) return 'cpf'
  if (path.startsWith('/jcieccs')) return 'coop'
  if (path.startsWith('/remittance-workspace')) return 'payments'
  if (path === '/loans') return 'loans'
  if (/^\/(ess\/salary-slips|self-service\/nps-declaration)(\/|$)/.test(path)) return 'payroll'
  if (/^\/(claims-bill-workspace|medical-claims|self-service\/(cea-claims|travel-claims|tada-entitlement))(\/|$)/.test(path)) return 'claims'
  if (path === '/admin/reports/alms') return 'reports'
  if (/^\/(attendance|admin\/attendance)(\/|$)/.test(path)) return 'attendance'
  if (/^\/(leaves|leave|leave-approvals|self-service\/leave|admin\/leave)(\/|$)/.test(path)) return 'leave'
  if (path === '/reports/pims' || path === '/apar-cycles' || path.startsWith('/admin/pims/')) return 'pims'
  if (path === '/admin/masters' || path.startsWith('/admin/master/')) return 'masters'
  if (/^\/(pims|employees|onboarding|service-book|my-transfers|apar|disciplinary|ess\/(personal-particulars|qualifications|family-nominees|data-governance|personal-file))(\/|$)/.test(path)
      || /^\/admin\/(personal-particulars|qualifications|family|apar|posts)/.test(path)) return 'pims'
  return 'system'
}

const SPECIFIC_LABELS: Record<string, string> = {
  '/tds-workspace': 'TDS Overview & Salary Tax Review',
  '/pims': 'PIMS Overview',
  '/claims-bill-workspace': 'Claims & Payroll Overview',
  '/jcieccs': 'JCIECCS Overview',
}

/** Groups only already-authorized actions; destinations retain their existing access rules. */
export function personalWorkspaceGroups(items: NavItem[]) {
  const grouped = new Map<ModuleKey, NavItem[]>()
  const seen = new Set<string>()
  for (const item of items) {
    if (item.to === '/' || seen.has(item.to)) continue
    seen.add(item.to)
    const path = item.to.split('?')[0]
    const key = moduleFor(path)
    const actions = grouped.get(key) ?? []
    actions.push({ ...item, label: SPECIFIC_LABELS[path] ?? item.label })
    grouped.set(key, actions)
  }
  return [...grouped].map(([id, actions]) => ({
    id, ...MODULES[id], items: actions.sort((a, b) => a.label.localeCompare(b.label, 'en', { sensitivity: 'base', numeric: true })),
  })).sort((a, b) => a.label.localeCompare(b.label, 'en'))
}
