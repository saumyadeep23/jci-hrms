import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAuth } from '../../auth/AuthContext'
import { PageHeader } from '../../components/common/ui'
import { currentFinancialYear, TdsWorkspaceContext, type TdsWorkspaceSelection } from './TdsWorkspaceContext'
import { DashboardTab } from './tabs/DashboardTab'
import { SalaryTdsReviewTab } from './tabs/SalaryTdsReviewTab'
import { EmployeeDeclarationsTab } from './tabs/EmployeeDeclarationsTab'
import { MyTaxDeclarationTab } from './tabs/MyTaxDeclarationTab'
import { MyTdsStatementTab } from './tabs/MyTdsStatementTab'

const ALL_TABS = [
  { key: 'dashboard', label: 'Dashboard', permissions: [] as string[] },
  { key: 'salary-review', label: 'Salary TDS Review', permissions: ['TDS_SALARY_VIEW'] },
  { key: 'declarations', label: 'Employee Declarations', permissions: ['TDS_DECLARATION_COMPLIANCE_VIEW'] },
  { key: 'my-declaration', label: 'My Tax Declaration', permissions: [] as string[] },
  { key: 'my-statement', label: 'My TDS Statement', permissions: [] as string[] },
] as const

export type TdsWorkspaceTabKey = (typeof ALL_TABS)[number]['key']

function isTabKey(value: string | null): value is TdsWorkspaceTabKey {
  return ALL_TABS.some((t) => t.key === value)
}

/**
 * TDS Workspace - independent of the (admin-facing) Payroll Workspace. Dashboard is the landing
 * tab; every other tab is permission-gated here AND on the backend (never a hidden-button-only
 * gate). Salary TDS Review (maker/checker), Employee Declarations (HR/Finance compliance), and the
 * two always-visible self-service tabs (every employee keeps access to their own declaration and
 * statement regardless of operational role).
 */
export function TdsWorkspacePage() {
  const { hasPermission } = useAuth()
  const [searchParams, setSearchParams] = useSearchParams()

  const tabs = ALL_TABS.filter((t) => t.permissions.length === 0 || hasPermission(...t.permissions))
  const requestedTab = searchParams.get('tab')
  const [tab, setTab] = useState<TdsWorkspaceTabKey>(isTabKey(requestedTab) && tabs.some((t) => t.key === requestedTab) ? requestedTab : tabs[0]?.key ?? 'dashboard')

  const [selection, setSelectionState] = useState<TdsWorkspaceSelection>({
    financialYear: currentFinancialYear(),
    batchId: searchParams.get('batchId') ? Number(searchParams.get('batchId')) : null,
  })

  function selectTab(next: TdsWorkspaceTabKey) {
    setTab(next)
    setSearchParams((prev) => {
      const params = new URLSearchParams(prev)
      params.set('tab', next)
      return params
    }, { replace: true })
  }

  function setSelection(next: Partial<TdsWorkspaceSelection>) {
    setSelectionState((prev) => {
      const merged = { ...prev, ...next }
      setSearchParams((searchPrev) => {
        const params = new URLSearchParams(searchPrev)
        if (merged.batchId != null) params.set('batchId', String(merged.batchId)); else params.delete('batchId')
        return params
      }, { replace: true })
      return merged
    })
  }

  const contextValue = useMemo(() => ({ selection, setSelection }), [selection])

  return (
    <TdsWorkspaceContext.Provider value={contextValue}>
      <div>
        <PageHeader
          title="TDS Workspace"
          description="Salary TDS review and approval, employee tax-declaration compliance, and your own declaration and statement - all in one place."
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
        {tab === 'salary-review' && <SalaryTdsReviewTab />}
        {tab === 'declarations' && <EmployeeDeclarationsTab />}
        {tab === 'my-declaration' && <MyTaxDeclarationTab />}
        {tab === 'my-statement' && <MyTdsStatementTab />}
      </div>
    </TdsWorkspaceContext.Provider>
  )
}
