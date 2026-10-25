import { useState } from 'react'
import { useAuth } from '../../auth/AuthContext'
import { PageHeader } from '../../components/common/ui'
import { TadaPolicyGovernancePage } from '../admin/TadaPolicyGovernancePage'
import { TravelClaimPortalPage } from '../ess/TravelClaimPortalPage'
import { TravelClaimPhysicalBillReceiptWorkspacePage } from '../hr/TravelClaimPhysicalBillReceiptWorkspacePage'
import { TravelClaimFinanceWorkspacePage } from '../finance/TravelClaimFinanceWorkspacePage'

type TabKey = 'policy' | 'claims' | 'receipt' | 'sanction'

/** One role-aware TA/DA lifecycle surface. Employees normally enter Claims from the dashboard; HR and Finance use this workspace for their respective stages. */
export function TadaWorkspacePage() {
  const { hasPermission } = useAuth()
  const tabs = [
    ...(hasPermission('TADA_MASTER_VIEW') ? [{ key: 'policy' as const, label: 'TA/DA Policy & Entitlement' }] : []),
    { key: 'claims' as const, label: 'TA/DA Travel Claim' },
    ...(hasPermission('TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW') ? [{ key: 'receipt' as const, label: 'Receipt & Verification' }] : []),
    ...(hasPermission('TRAVEL_CLAIM_FINANCE_VIEW') ? [{ key: 'sanction' as const, label: 'Examination & Sanction' }] : []),
  ]
  const [tab, setTab] = useState<TabKey>(tabs[0]?.key ?? 'claims')

  return <div>
    <PageHeader title="TA/DA Workspace" description="One guided workspace for TA/DA policy, employee claims, HR receipt verification, and Finance examination and sanction." />
    <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
      {tabs.map(item => <button key={item.key} type="button" onClick={() => setTab(item.key)} className={`rounded-md px-3 py-1.5 text-sm font-medium ${tab === item.key ? 'bg-brand-forest text-white' : 'text-slate-600 hover:bg-slate-100'}`}>{item.label}</button>)}
    </div>
    {tab === 'policy' && hasPermission('TADA_MASTER_VIEW') && <TadaPolicyGovernancePage />}
    {tab === 'claims' && <TravelClaimPortalPage />}
    {tab === 'receipt' && hasPermission('TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW') && <TravelClaimPhysicalBillReceiptWorkspacePage />}
    {tab === 'sanction' && hasPermission('TRAVEL_CLAIM_FINANCE_VIEW') && <TravelClaimFinanceWorkspacePage />}
  </div>
}
