import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { PageHeader } from '../../../components/common/ui'
import type { Page, PayrollBatchResponse, RegionalOfficeResponse } from '../../../types/api'
import { PayrollWorkspaceContext, type PayrollWorkspaceSelection } from './PayrollWorkspaceContext'
import { DashboardTab } from './tabs/DashboardTab'
import { PayrollReadinessEmbeddedTab } from './tabs/PayrollReadinessEmbeddedTab'
import { BatchInitiationEmbeddedTab } from './tabs/BatchInitiationEmbeddedTab'
import { ReviewEditTab } from './tabs/ReviewEditTab'
import { HrFinalisationTab } from './tabs/HrFinalisationTab'
import { SalaryRegisterTab } from './tabs/SalaryRegisterTab'
import { ReportsDistributionTab } from './tabs/ReportsDistributionTab'
import { FinanceDisbursalTab } from './tabs/FinanceDisbursalTab'
import { PayrollMastersEmbeddedTab } from './tabs/PayrollMastersEmbeddedTab'
import { HistoryAuditTab } from './tabs/HistoryAuditTab'

const TABS = [
  { key: 'dashboard', label: 'Dashboard' },
  { key: 'readiness', label: 'Payroll Readiness' },
  { key: 'batch-initiation', label: 'Batch Initiation' },
  { key: 'review-edit', label: 'Review & Edit' },
  { key: 'hr-finalisation', label: 'HR Finalisation' },
  { key: 'salary-register', label: 'Salary Register' },
  { key: 'reports', label: 'Reports & Distribution' },
  { key: 'finance-disbursal', label: 'Finance Disbursal' },
  { key: 'masters', label: 'Payroll Masters' },
  { key: 'history-audit', label: 'History & Audit' },
] as const

export type PayrollWorkspaceTabKey = (typeof TABS)[number]['key']
type TabKey = PayrollWorkspaceTabKey

function isTabKey(value: string | null): value is TabKey {
  return TABS.some((t) => t.key === value)
}

/**
 * Unified Payroll Workspace: one guided, role-aware home for the payroll cycle, built inside the
 * Employee Claims & Bill Workspace. Tabs/sub-navigation, same ?tab= deep-linking pattern as
 * PayrollMastersPage. Payroll Readiness, Batch Initiation, and Payroll Masters stay available here as
 * embedded tabs wrapping the pre-existing, independently-routed pages (ClaimsBillPayrollBatchPage,
 * PayrollReadinessPage, PayrollMastersPage) rather than duplicating their logic - their own standalone
 * routes/sidebar tiles remain unchanged for whoever already has those bookmarked.
 */
export function PayrollWorkspacePage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const requestedTab = searchParams.get('tab')
  const [tab, setTab] = useState<TabKey>(isTabKey(requestedTab) ? requestedTab : 'dashboard')

  const now = new Date()
  const [selection, setSelectionState] = useState<PayrollWorkspaceSelection>({
    cycleYear: Number(searchParams.get('year')) || now.getFullYear(),
    cycleMonth: Number(searchParams.get('month')) || now.getMonth() + 1,
    regionalOfficeId: searchParams.get('office') ? Number(searchParams.get('office')) : null,
    batchId: searchParams.get('batch') ? Number(searchParams.get('batch')) : null,
  })

  function selectTab(next: TabKey) {
    setTab(next)
    setSearchParams((prev) => {
      const params = new URLSearchParams(prev)
      params.set('tab', next)
      return params
    }, { replace: true })
  }

  function setSelection(next: Partial<PayrollWorkspaceSelection>) {
    setSelectionState((prev) => {
      const merged = { ...prev, ...next }
      setSearchParams((searchPrev) => {
        const params = new URLSearchParams(searchPrev)
        params.set('year', String(merged.cycleYear))
        params.set('month', String(merged.cycleMonth))
        if (merged.regionalOfficeId != null) params.set('office', String(merged.regionalOfficeId)); else params.delete('office')
        if (merged.batchId != null) params.set('batch', String(merged.batchId)); else params.delete('batch')
        return params
      }, { replace: true })
      return merged
    })
  }

  const batchesQuery = useQuery({
    queryKey: ['payroll-workspace-batches'],
    queryFn: async () => (await apiClient.get<Page<PayrollBatchResponse>>('/v1/payroll/batches', { params: { size: 100 } })).data.content,
  })

  const officesQuery = useQuery({
    queryKey: ['payroll-workspace-offices'],
    queryFn: async () => (await apiClient.get<Page<RegionalOfficeResponse>>('/v1/offices', { params: { size: 200 } })).data.content,
  })

  const batches = batchesQuery.data ?? []
  const selectedBatch = useMemo(() => {
    if (selection.batchId != null) {
      return batches.find((b) => b.id === selection.batchId) ?? null
    }
    return batches.find((b) => b.salYear === selection.cycleYear && b.salMonth === selection.cycleMonth) ?? null
  }, [batches, selection.batchId, selection.cycleYear, selection.cycleMonth])

  const contextValue = useMemo(
    () => ({ selection, setSelection, batches, batchesLoading: batchesQuery.isLoading, selectedBatch }),
    [selection, batches, batchesQuery.isLoading, selectedBatch],
  )

  return (
    <PayrollWorkspaceContext.Provider value={contextValue}>
      <div>
        <PageHeader
          title="Payroll Workspace"
          description="One guided home for the payroll cycle: readiness, preparation, review, finalisation, disbursal, reporting, and audit - all in one place."
        />

        <div className="mb-4 flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-slate-50 p-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Financial Year</label>
            <div className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm text-slate-600">
              {selectedBatch?.financialYear ?? `${selection.cycleYear}-${String(selection.cycleYear + 1).slice(-2)}`}
            </div>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Year</label>
            <input
              type="number"
              value={selection.cycleYear}
              onChange={(e) => setSelection({ cycleYear: Number(e.target.value), batchId: null })}
              className="w-24 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Month</label>
            <select
              value={selection.cycleMonth}
              onChange={(e) => setSelection({ cycleMonth: Number(e.target.value), batchId: null })}
              className="w-20 rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              {['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'].map((month, index) => (
                <option key={month} value={index + 1}>{month}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Regional Office</label>
            <select
              value={selection.regionalOfficeId ?? ''}
              onChange={(e) => setSelection({ regionalOfficeId: e.target.value ? Number(e.target.value) : null })}
              className="min-w-[10rem] rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">All Regional Offices</option>
              {(officesQuery.data ?? []).map((o) => (
                <option key={o.id} value={o.id}>{o.name}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Payroll Batch</label>
            <select
              value={selection.batchId ?? ''}
              onChange={(e) => setSelection({ batchId: e.target.value ? Number(e.target.value) : null })}
              className="min-w-[12rem] rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">Match by Cycle Year/Month</option>
              {batches.map((b) => (
                <option key={b.id} value={b.id}>{b.batchNo} - {b.historicalImport ? 'HISTORICAL' : b.status}</option>
              ))}
            </select>
          </div>
        </div>

        <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
          {TABS.map((t) => (
            <button
              key={t.key}
              type="button"
              onClick={() => selectTab(t.key)}
              className={`rounded-md px-3 py-1.5 text-sm font-medium ${
                tab === t.key ? 'bg-brand-forest text-white' : 'text-slate-600 hover:bg-slate-100'
              }`}
            >
              {t.label}
            </button>
          ))}
        </div>

        {tab === 'dashboard' && <DashboardTab onNavigateToTab={selectTab} />}
        {tab === 'readiness' && <PayrollReadinessEmbeddedTab />}
        {tab === 'batch-initiation' && <BatchInitiationEmbeddedTab />}
        {tab === 'review-edit' && <ReviewEditTab />}
        {tab === 'hr-finalisation' && <HrFinalisationTab />}
        {tab === 'salary-register' && <SalaryRegisterTab />}
        {tab === 'reports' && <ReportsDistributionTab />}
        {tab === 'finance-disbursal' && <FinanceDisbursalTab />}
        {tab === 'masters' && <PayrollMastersEmbeddedTab />}
        {tab === 'history-audit' && <HistoryAuditTab />}
      </div>
    </PayrollWorkspaceContext.Provider>
  )
}
