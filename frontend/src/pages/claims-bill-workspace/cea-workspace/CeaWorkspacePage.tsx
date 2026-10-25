import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAuth } from '../../../auth/AuthContext'
import { PageHeader } from '../../../components/common/ui'
import { CeaWorkspaceContext } from './CeaWorkspaceContext'
import { currentAcademicYear } from './shared/ceaShared'
import { DashboardTab } from './tabs/DashboardTab'
import { EligibilityTab } from './tabs/EligibilityTab'
import { ClaimFormTab } from './tabs/ClaimFormTab'
import { ClaimLogTab } from './tabs/ClaimLogTab'
import { HrVerificationTab } from './tabs/HrVerificationTab'
import { FinanceSanctionTab } from './tabs/FinanceSanctionTab'
import { ClaimRegisterTab } from './tabs/ClaimRegisterTab'

const ALL_TABS = [
  { key: 'dashboard', label: 'Dashboard', permissions: [] as string[] },
  { key: 'eligibility', label: 'Employee Eligibility', permissions: ['CEA_CLAIM_VIEW'] },
  { key: 'claim-form', label: 'Employee Claim Form', permissions: ['CEA_CLAIM_SUBMIT'] },
  { key: 'claim-log', label: 'Claim Log & Trail', permissions: ['CEA_CLAIM_VIEW', 'CEA_HR_VIEW', 'CEA_FINANCE_VIEW', 'CEA_REGISTER_VIEW'] },
  { key: 'hr-verification', label: 'HR Verification', permissions: ['CEA_HR_VIEW'] },
  { key: 'finance-sanction', label: 'Finance Sanction', permissions: ['CEA_FINANCE_VIEW'] },
  { key: 'claim-register', label: 'Claim Register', permissions: ['CEA_REGISTER_VIEW'] },
] as const

export type CeaWorkspaceTabKey = (typeof ALL_TABS)[number]['key']

function isTabKey(value: string | null): value is CeaWorkspaceTabKey {
  return ALL_TABS.some((t) => t.key === value)
}

/**
 * Children Education Allowance - one guided workspace for eligibility, claims, HR verification,
 * Finance sanction, and official records. Tab visibility and backend authorisation agree: every
 * tab here is gated by the SAME permission the corresponding endpoint checks server-side (see
 * RbacPermission.CEA_*), never a role name alone.
 */
export function CeaWorkspacePage() {
  const { hasPermission } = useAuth()
  const [searchParams, setSearchParams] = useSearchParams()

  const tabs = ALL_TABS.filter((t) => t.permissions.length === 0 || hasPermission(...t.permissions))
  const requestedTab = searchParams.get('tab')
  const [tab, setTab] = useState<CeaWorkspaceTabKey>(isTabKey(requestedTab) && tabs.some((t) => t.key === requestedTab) ? requestedTab : tabs[0]?.key ?? 'dashboard')
  const [academicYear, setAcademicYear] = useState(currentAcademicYear())
  const [pendingDependentId, setPendingDependentId] = useState<number | undefined>(undefined)

  function selectTab(next: CeaWorkspaceTabKey) {
    setTab(next)
    setSearchParams((prev) => {
      const params = new URLSearchParams(prev)
      params.set('tab', next)
      return params
    }, { replace: true })
  }

  const workspaceContextValue = useMemo(() => ({ academicYear, setAcademicYear }), [academicYear])

  return (
    <CeaWorkspaceContext.Provider value={workspaceContextValue}>
      <div>
        <PageHeader
          title="Children Education Allowance"
          description="One guided workspace for eligibility, claims, HR verification, Finance sanction, and official records."
        />

        <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
          {tabs.map((t) => (
            <button
              key={t.key}
              type="button"
              onClick={() => selectTab(t.key)}
              className={`rounded-md px-3 py-1.5 text-sm font-medium ${tab === t.key ? 'bg-brand-forest text-white' : 'text-slate-600 hover:bg-slate-100'}`}
            >
              {t.label}
            </button>
          ))}
        </div>

        {tab === 'dashboard' && <DashboardTab onNavigateToTab={selectTab} />}
        {tab === 'eligibility' && (
          <EligibilityTab
            onNavigateToTab={selectTab}
            onSelectDependent={(dependentId) => setPendingDependentId(dependentId)}
          />
        )}
        {tab === 'claim-form' && <ClaimFormTab initialDependentId={pendingDependentId} onNavigateToTab={selectTab} />}
        {tab === 'claim-log' && <ClaimLogTab />}
        {tab === 'hr-verification' && <HrVerificationTab />}
        {tab === 'finance-sanction' && <FinanceSanctionTab />}
        {tab === 'claim-register' && <ClaimRegisterTab />}
      </div>
    </CeaWorkspaceContext.Provider>
  )
}
