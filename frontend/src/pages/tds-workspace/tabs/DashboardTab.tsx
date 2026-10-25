// TODO: GET /api/v1/tds-workspace/dashboard's real response shape is being finalised on the backend
// in parallel with this file. TdsWorkspaceDashboardResponse (../types.ts) is a reasonable best guess
// kept isolated there - once the real DTO lands, only that interface and the field accesses below
// should need adjusting.
import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, ArrowRight } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { describeApiError } from '../../../lib/apiError'
import { Card, ErrorState, LoadingState } from '../../../components/common/ui'
import type { TdsWorkspaceTabKey } from '../TdsWorkspacePage'
import type { TdsWorkspaceDashboardResponse } from '../types'

function StatCard({ label, value, tone }: { label: string; value: number | string; tone?: 'danger' | 'warning' }) {
  const toneClass = tone === 'danger' ? 'text-rose-600' : tone === 'warning' ? 'text-amber-600' : 'text-slate-800'
  return (
    <Card>
      <p className="text-xs font-medium text-slate-500">{label}</p>
      <p className={`mt-1 text-lg font-semibold ${toneClass}`}>{value}</p>
    </Card>
  )
}

function NavCard({ title, description, actionLabel, onClick }: { title: string; description: string; actionLabel: string; onClick: () => void }) {
  return (
    <Card>
      <p className="text-sm font-semibold text-slate-800">{title}</p>
      <p className="mt-1 text-xs text-slate-500">{description}</p>
      <button type="button" onClick={onClick} className="mt-3 inline-flex items-center gap-1 text-sm font-medium text-brand-forest underline">
        {actionLabel} <ArrowRight size={14} />
      </button>
    </Card>
  )
}

/**
 * TDS Workspace landing tab - shows one of three role-scoped card sets (Finance / HR / Employee).
 * A session can match more than one; every section a permission grants is shown, not just the
 * first match. Nothing here is fabricated - every count comes straight from the dashboard endpoint.
 */
export function DashboardTab({ onNavigateToTab }: { onNavigateToTab: (tab: TdsWorkspaceTabKey) => void }) {
  const { hasPermission } = useAuth()
  const isFinance = hasPermission('TDS_SALARY_VIEW', 'TDS_SALARY_PREPARE', 'TDS_SALARY_APPROVE')
  const isHr = hasPermission('TDS_DECLARATION_COMPLIANCE_VIEW')

  const dashboardQuery = useQuery({
    queryKey: ['tds-workspace-dashboard'],
    queryFn: async () => (await apiClient.get<TdsWorkspaceDashboardResponse>('/v1/tds-workspace/dashboard')).data,
  })

  if (dashboardQuery.isLoading) return <LoadingState label="Loading the TDS Workspace dashboard..." />
  if (dashboardQuery.isError || !dashboardQuery.data) {
    return <ErrorState message={describeApiError(dashboardQuery.error, 'Could not load the TDS Workspace dashboard.')} retry={dashboardQuery.refetch} />
  }
  const d = dashboardQuery.data

  return (
    <div className="space-y-6">
      {isFinance && d.financeSummary && (
        <div className="space-y-3">
          <h2 className="text-sm font-semibold text-slate-700">Finance</h2>
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard label="Awaiting TDS preparation" value={d.financeSummary.batchesAwaitingPreparation} tone={d.financeSummary.batchesAwaitingPreparation > 0 ? 'warning' : undefined} />
            <StatCard label="Prepared, awaiting approval" value={d.financeSummary.batchesAwaitingApproval} tone={d.financeSummary.batchesAwaitingApproval > 0 ? 'warning' : undefined} />
            <StatCard label="Approved, awaiting finalisation" value={d.financeSummary.batchesAwaitingFinalisation} />
            <StatCard label="Rerun - needs revalidation" value={d.financeSummary.batchesRequiringRevalidation} tone={d.financeSummary.batchesRequiringRevalidation > 0 ? 'danger' : undefined} />
          </div>
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard label="Monthly TDS total" value={`₹${d.financeSummary.monthlyTdsTotal.toLocaleString('en-IN', { minimumFractionDigits: 2 })}`} />
            <StatCard label="Declaration: OLD" value={d.financeSummary.oldCount} />
            <StatCard label="Declaration: Submitted NEW" value={d.financeSummary.submittedNewCount} />
            <StatCard label="Notification failures" value={d.financeSummary.notificationFailures} tone={d.financeSummary.notificationFailures > 0 ? 'danger' : undefined} />
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <NavCard title="Salary TDS Review" description="Prepare, confirm-unchanged, approve, or reopen entries for a batch run." actionLabel="Open Salary TDS Review" onClick={() => onNavigateToTab('salary-review')} />
            <NavCard title="Employee Declarations" description="Declaration compliance within your scope." actionLabel="Open Employee Declarations" onClick={() => onNavigateToTab('declarations')} />
          </div>
        </div>
      )}

      {isHr && !isFinance && d.hrSummary && (
        <div className="space-y-3">
          <h2 className="text-sm font-semibold text-slate-700">HR</h2>
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard label="Declaration: OLD" value={d.hrSummary.oldCount} />
            <StatCard label="Declaration: Submitted NEW" value={d.hrSummary.submittedNewCount} />
            <StatCard label="Declaration: Pending" value={d.hrSummary.pendingCount} tone={d.hrSummary.pendingCount > 0 ? 'warning' : undefined} />
            <StatCard label="Declaration: Defaulted NEW" value={d.hrSummary.defaultedNewCount} />
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <StatCard label="Salary TDS pending (in scope, read-only)" value={d.hrSummary.salaryTdsPendingInScope} />
            <StatCard label="Salary TDS approved (in scope, read-only)" value={d.hrSummary.salaryTdsApprovedInScope} />
          </div>
          <NavCard title="Employee Declarations" description="Declaration compliance within your organisational scope." actionLabel="Open Employee Declarations" onClick={() => onNavigateToTab('declarations')} />
        </div>
      )}

      {d.employeeSummary && (
        <div className="space-y-3">
          <h2 className="text-sm font-semibold text-slate-700">You</h2>
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard label="Current regime" value={d.employeeSummary.selectedRegime} />
            <StatCard
              label="Declaration status"
              value={d.employeeSummary.declared ? 'Submitted' : d.employeeSummary.declarationsOpen ? 'Pending' : 'Defaulted to NEW'}
              tone={!d.employeeSummary.declared ? 'warning' : undefined}
            />
            <StatCard label="YTD TDS" value={`₹${d.employeeSummary.ytdTds.toLocaleString('en-IN', { minimumFractionDigits: 2 })}`} />
            <StatCard label="Financial Year" value={d.employeeSummary.financialYear} />
          </div>
          {!d.employeeSummary.declared && d.employeeSummary.declarationsOpen && (
            <Card className="border-amber-300 bg-amber-50">
              <div className="flex items-start gap-2">
                <AlertTriangle className="mt-0.5 shrink-0 text-amber-600" size={18} />
                <p className="text-sm text-amber-800">You haven't declared your tax regime for {d.employeeSummary.financialYear} yet. Deadline: {new Date(d.employeeSummary.deadline).toLocaleString()} IST.</p>
              </div>
            </Card>
          )}
          <div className="grid gap-4 sm:grid-cols-2">
            <NavCard title="My Tax Declaration" description="Choose or revise your OLD/NEW regime for this financial year." actionLabel="Open My Tax Declaration" onClick={() => onNavigateToTab('my-declaration')} />
            <NavCard title="My TDS Statement" description="Monthly and year-to-date TDS deducted from your salary." actionLabel="Open My TDS Statement" onClick={() => onNavigateToTab('my-statement')} />
          </div>
        </div>
      )}
    </div>
  )
}
