import type { ReactNode } from 'react'
import { NavLink } from 'react-router-dom'
import { BarChart3, BookOpen, FileText, History, ShieldCheck, Settings } from 'lucide-react'
import { useAuth } from '../../auth/AuthContext'

interface TabDef {
  to: string
  label: string
  icon: typeof BookOpen
  permissions: string[]
}

const TABS: TabDef[] = [
  { to: '/pims/ltc/my', label: 'My LTC / Apply', icon: FileText, permissions: ['LTC_APPLICATION_SUBMIT'] },
  { to: '/pims/ltc/workbench', label: 'Scrutiny & Sanction', icon: ShieldCheck, permissions: ['LTC_APPLICATION_VIEW'] },
  { to: '/pims/ltc/entitlements', label: 'Entitlement Management', icon: Settings, permissions: ['LTC_ENTITLEMENT_VIEW', 'LTC_ENTITLEMENT_MANAGE'] },
  { to: '/pims/ltc/register', label: 'LTC Register', icon: FileText, permissions: ['LTC_REGISTER_VIEW'] },
  { to: '/pims/ltc/reports', label: 'Reports', icon: BarChart3, permissions: ['LTC_REPORT_VIEW'] },
  { to: '/pims/ltc/audit', label: 'Audit Trail', icon: History, permissions: ['LTC_AUDIT_VIEW'] },
  { to: '/pims/ltc/govt-notifications', label: 'Government Rule Administration', icon: ShieldCheck, permissions: ['LTC_POLICY_VIEW', 'LTC_GOVT_NOTIFICATION_SUBMIT', 'LTC_GOVT_NOTIFICATION_APPROVE'] },
]

export function LtcLayout({ children }: { children: ReactNode }) {
  const { me } = useAuth()
  const userPermissions = me?.permissions ?? []

  const visibleTabs = TABS.filter((tab) =>
    tab.permissions.some((p) => userPermissions.includes(p))
  )

  return (
    <div>
      <div className="mb-6 flex items-center gap-2">
        <BookOpen size={20} className="text-brand-forest" />
        <span className="text-sm font-semibold text-slate-700">Leave Travel Concession</span>
      </div>

      <nav
        className="mb-6 flex flex-wrap gap-1 border-b border-slate-200 pb-0"
        aria-label="LTC sections"
      >
        {visibleTabs.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            className={({ isActive }) =>
              `flex items-center gap-1.5 rounded-t-md border-b-2 px-3 py-2 text-sm font-medium transition-colors ${
                isActive
                  ? 'border-brand-forest text-brand-forest'
                  : 'border-transparent text-slate-500 hover:text-slate-700'
              }`
            }
          >
            <tab.icon size={14} />
            {tab.label}
          </NavLink>
        ))}
      </nav>

      <div>{children}</div>
    </div>
  )
}
