import type { ReactNode } from 'react'
import { NavLink } from 'react-router-dom'
import { Banknote, History, ListChecks, Wallet } from 'lucide-react'
import { useAuth } from '../../auth/AuthContext'

interface TabDef {
  to: string
  label: string
  icon: typeof Wallet
  permissions: string[]
}

const TABS: TabDef[] = [
  { to: '/pims/basic-pay/register', label: 'Basic Pay Register', icon: ListChecks, permissions: ['BASIC_PAY_VIEW'] },
  { to: '/pims/basic-pay/batch', label: 'Annual Increment Batch Run', icon: Banknote, permissions: ['BASIC_PAY_BATCH_MANAGE'] },
  { to: '/pims/basic-pay/history', label: 'Batch Run History', icon: History, permissions: ['BASIC_PAY_BATCH_MANAGE'] },
]

/** Basic Pay Management module shell. HR_ADMIN_BILL holds only BASIC_PAY_VIEW, so the batch
 *  tabs never render for it - this is the UI-level half of the module's read-only enforcement;
 *  BasicPayManagementController enforces the same split server-side. */
export function BasicPayManagementLayout({ children }: { children: ReactNode }) {
  const { me } = useAuth()
  const userPermissions = me?.permissions ?? []

  const visibleTabs = TABS.filter((tab) => tab.permissions.some((p) => userPermissions.includes(p)))

  return (
    <div>
      <div className="mb-6 flex items-center gap-2">
        <Wallet size={20} className="text-brand-forest" />
        <span className="text-sm font-semibold text-slate-700">Basic Pay Management</span>
      </div>

      <nav className="mb-6 flex flex-wrap gap-1 border-b border-slate-200 pb-0" aria-label="Basic Pay Management sections">
        {visibleTabs.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            className={({ isActive }) =>
              `flex items-center gap-1.5 rounded-t-md border-b-2 px-3 py-2 text-sm font-medium transition-colors ${
                isActive ? 'border-brand-forest text-brand-forest' : 'border-transparent text-slate-500 hover:text-slate-700'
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
