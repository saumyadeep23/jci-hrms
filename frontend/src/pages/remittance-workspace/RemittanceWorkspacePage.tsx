import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAuth } from '../../auth/AuthContext'
import { PageHeader } from '../../components/common/ui'
import { RemittanceWorkspaceContext, type RemittanceWorkspaceSelection } from './RemittanceWorkspaceContext'
import { OverviewTab } from './tabs/OverviewTab'
import { ReadyForPaymentTab } from './tabs/ReadyForPaymentTab'
import { PaymentPreparationTab } from './tabs/PaymentPreparationTab'
import { AuthorizationTab } from './tabs/AuthorizationTab'
import { BankSubmissionTab } from './tabs/BankSubmissionTab'
import { ReconciliationTab } from './tabs/ReconciliationTab'
import { PaymentRegisterTab } from './tabs/PaymentRegisterTab'

const ALL_TABS = [
  { key: 'overview', label: 'Overview', permissions: ['REMITTANCE_VIEW'] },
  { key: 'ready', label: 'Ready for Payment', permissions: ['REMITTANCE_VIEW'] },
  { key: 'preparation', label: 'Payment Preparation', permissions: ['REMITTANCE_PREPARE', 'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY'] },
  { key: 'authorization', label: 'Authorization', permissions: ['REMITTANCE_AUTHORIZE'] },
  { key: 'bank-submission', label: 'Bank Submission', permissions: ['REMITTANCE_BANK_SUBMIT'] },
  { key: 'reconciliation', label: 'Reconciliation', permissions: ['REMITTANCE_RECONCILE', 'REMITTANCE_REVERSE'] },
  { key: 'register', label: 'Payment Register', permissions: ['REMITTANCE_VIEW'] },
] as const

export type RemittanceWorkspaceTabKey = (typeof ALL_TABS)[number]['key']

function isTabKey(value: string | null): value is RemittanceWorkspaceTabKey {
  return ALL_TABS.some((t) => t.key === value)
}

/**
 * Payments & Remittance Workspace - manual bank submission and reconciliation (no live banking
 * integration is claimed anywhere here) for salary net pay, claim/leave supplementary bills, and
 * terminal-settlement beneficiary dues. Every tab beyond Overview is permission-gated here AND on
 * the backend (never a hidden-button-only gate), same convention as the TDS Workspace.
 */
export function RemittanceWorkspacePage() {
  const { hasPermission } = useAuth()
  const [searchParams, setSearchParams] = useSearchParams()

  const tabs = ALL_TABS.filter((t) => hasPermission(...t.permissions))
  const requestedTab = searchParams.get('tab')
  const [tab, setTab] = useState<RemittanceWorkspaceTabKey>(
    isTabKey(requestedTab) && tabs.some((t) => t.key === requestedTab) ? requestedTab : tabs[0]?.key ?? 'overview',
  )

  const [selection, setSelectionState] = useState<RemittanceWorkspaceSelection>({
    batchId: searchParams.get('batchId') ? Number(searchParams.get('batchId')) : null,
    officeId: null,
  })

  function selectTab(next: RemittanceWorkspaceTabKey) {
    setTab(next)
    setSearchParams((prev) => {
      const params = new URLSearchParams(prev)
      params.set('tab', next)
      return params
    }, { replace: true })
  }

  function setSelection(next: Partial<RemittanceWorkspaceSelection>) {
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

  if (tabs.length === 0) {
    return (
      <div>
        <PageHeader title="Payments &amp; Remittance" description="You do not have access to this workspace." />
      </div>
    )
  }

  return (
    <RemittanceWorkspaceContext.Provider value={contextValue}>
      <div>
        <PageHeader
          title="Payments & Remittance"
          description="Prepare, authorize, bank-submit and reconcile salary, claim/leave supplementary, and terminal-settlement payments. Manual bank submission only - no live banking integration."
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

        {tab === 'overview' && <OverviewTab onNavigateToTab={selectTab} />}
        {tab === 'ready' && <ReadyForPaymentTab />}
        {tab === 'preparation' && <PaymentPreparationTab />}
        {tab === 'authorization' && <AuthorizationTab />}
        {tab === 'bank-submission' && <BankSubmissionTab />}
        {tab === 'reconciliation' && <ReconciliationTab />}
        {tab === 'register' && <PaymentRegisterTab />}
      </div>
    </RemittanceWorkspaceContext.Provider>
  )
}
