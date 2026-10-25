import { useState } from 'react'
import { useAuth } from '../../auth/AuthContext'
import { PageHeader } from '../../components/common/ui'
import { MedicalDashboardPage } from './MedicalDashboardPage'
import { MyMedicalClaimsPage } from './MyMedicalClaimsPage'
import { MedicalEligibilityLookupPage } from './MedicalEligibilityLookupPage'
import { MedicalRateMasterAdminPage } from './MedicalRateMasterAdminPage'
import { MedicalBillSectionWorkspacePage } from './MedicalBillSectionWorkspacePage'
import { MedicalFinanceWorkspacePage } from './MedicalFinanceWorkspacePage'
import { MedicalAuthorityWorkspacePage } from './MedicalAuthorityWorkspacePage'

type TabKey = 'dashboard' | 'claims' | 'eligibility' | 'policy' | 'billSection' | 'finance' | 'authority'

/**
 * MED-11: one role-aware Medical Bill Workspace surface, mirroring TadaWorkspacePage's pattern.
 * Every employee sees Dashboard/My Claims/Eligibility; Bill Section/Finance tabs are permission-gated;
 * the Director Finance/Managing Director tab is always shown (its own screens render the backend's
 * identity-based refusal honestly when the signed-in user is not the currently resolved authority).
 */
export function MedicalWorkspacePage() {
  const { hasPermission } = useAuth()
  const tabs: { key: TabKey; label: string }[] = [
    { key: 'dashboard', label: 'Dashboard' },
    { key: 'claims', label: 'My Medical Claims' },
    { key: 'eligibility', label: 'Check My Eligibility' },
    ...(hasPermission('MEDICAL_RATE_MASTER_VIEW') ? [{ key: 'policy' as const, label: 'Policy & Rate Masters' }] : []),
    ...(hasPermission('MEDICAL_CLAIM_BILL_SECTION_VIEW') ? [{ key: 'billSection' as const, label: 'Bill Section' }] : []),
    ...(hasPermission('MEDICAL_CLAIM_FINANCE_VIEW') ? [{ key: 'finance' as const, label: 'Finance' }] : []),
    { key: 'authority', label: 'Director Finance / Managing Director' },
  ]
  const [tab, setTab] = useState<TabKey>('dashboard')

  function goTo(key: string) {
    if (tabs.some((t) => t.key === key)) setTab(key as TabKey)
  }

  return (
    <div>
      <PageHeader title="Medical Bill Workspace" description="Submit and track medical reimbursement claims, review policy and rate masters, and work the Bill Section, Finance, and authority approval queues." />
      <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
        {tabs.map((item) => (
          <button key={item.key} type="button" onClick={() => setTab(item.key)}
            className={`rounded-md px-3 py-1.5 text-sm font-medium ${tab === item.key ? 'bg-brand-forest text-white' : 'text-slate-600 hover:bg-slate-100'}`}>
            {item.label}
          </button>
        ))}
      </div>
      {tab === 'dashboard' && <MedicalDashboardPage onNavigateToTab={goTo} />}
      {tab === 'claims' && <MyMedicalClaimsPage />}
      {tab === 'eligibility' && <MedicalEligibilityLookupPage />}
      {tab === 'policy' && hasPermission('MEDICAL_RATE_MASTER_VIEW') && <MedicalRateMasterAdminPage />}
      {tab === 'billSection' && hasPermission('MEDICAL_CLAIM_BILL_SECTION_VIEW') && <MedicalBillSectionWorkspacePage />}
      {tab === 'finance' && hasPermission('MEDICAL_CLAIM_FINANCE_VIEW') && <MedicalFinanceWorkspacePage />}
      {tab === 'authority' && <MedicalAuthorityWorkspacePage />}
    </div>
  )
}
