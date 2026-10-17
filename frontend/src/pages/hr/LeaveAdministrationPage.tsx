import { useState } from 'react'
import { useAuth } from '../../auth/AuthContext'
import { LateCondonationCyclePanel } from '../../components/leave/LateCondonationCyclePanel'
import { LatePenaltiesTab } from '../../components/leave/LatePenaltiesTab'
import { LeaveCategoryRegister } from '../../components/leave/LeaveCategoryRegister'
import { ErrorState, PageHeader } from '../../components/common/ui'
import { MONTHLY_PERMISSIONS } from '../../lib/lateCondonation'
import { PERM_APPROVE, PERM_REVERSE, PERM_VIEW } from '../../lib/latePenalty'

type View = 'monthly' | 'individual' | 'register'


/**
 * Leave Administration -> Late Attendance / CL Penalties. Authority is purely permission-driven (DB-backed RBAC): no role name - SYSTEM_ADMIN and SUPER_ADMIN included -
 * opens anything without a permission, and no data request is made without it. "Monthly cycle" is the HR Personnel governance workflow; "Individual penalties" keeps the
 * separately permissioned administrative correction of genuine errors.
 */
export function LeaveAdministrationPage() {
  const { hasPermission } = useAuth()
  const monthly = hasPermission(...MONTHLY_PERMISSIONS)
  const individual = hasPermission(PERM_VIEW, PERM_APPROVE, PERM_REVERSE)
  const register = hasPermission('LEAVE_AUTHORITY_RULE_VIEW')   // HR Personnel: category-wise leave register (aggregates only)
  const [view, setView] = useState<View>(monthly ? 'monthly' : individual ? 'individual' : 'register')
  if (!monthly && !individual && !register) {
    return (
      <div>
        <PageHeader title="Leave Administration" />
        <ErrorState message="You do not hold a permission for Leave Administration." />
      </div>
    )
  }
  const tab = (key: View, label: string) => (
    <button role="tab" aria-selected={view === key} onClick={() => setView(key)}
      className={`-mb-px border-b-2 px-3 py-2 text-sm font-medium ${view === key ? 'border-brand-forest text-brand-forest' : 'border-transparent text-slate-500'}`}>{label}</button>
  )
  return (
    <div>
      <PageHeader title="Leave Administration" description="Administrative controls over leave and attendance-driven leave deductions." />
      {(monthly || individual) && <h2 className="mb-2 text-sm font-semibold text-slate-700">Late Attendance / CL Penalties</h2>}
      <div className="mb-4 flex gap-2 border-b border-slate-200" role="tablist">
        {monthly && tab('monthly', 'Monthly condonation cycle')}
        {individual && tab('individual', 'Individual penalties & administrative correction')}
        {register && tab('register', 'Leave register by category')}
      </div>
      {view === 'monthly' && monthly && <LateCondonationCyclePanel />}
      {view === 'individual' && individual && <LatePenaltiesTab />}
      {view === 'register' && register && <LeaveCategoryRegister />}
    </div>
  )
}
