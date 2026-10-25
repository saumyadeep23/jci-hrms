import { useQuery } from '@tanstack/react-query'
import { useAuth } from '../../../../auth/AuthContext'
import { Badge, Card, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import { describeApiError } from '../../../../lib/apiError'
import { fetchCeaDashboard, fetchAllCeaClaims, fetchMyCeaDashboard, fetchMyCeaClaims } from '../shared/ceaApi'
import { CLAIM_TYPE_LABELS, formatInr, STATUS_TONE } from '../shared/ceaShared'
import type { CeaWorkspaceTabKey } from '../CeaWorkspacePage'

function StatCard({ label, value }: { label: string; value: number }) {
  return (
    <div className="rounded-lg border border-slate-200 bg-white p-3">
      <p className="text-2xl font-bold text-slate-800">{value}</p>
      <p className="mt-0.5 text-xs text-slate-500">{label}</p>
    </div>
  )
}

/**
 * CEA Overview - role-scoped counts/amounts (admin view for HR/Finance/Register viewers, own-claims
 * view for an employee-only session), a 4-stage workflow summary, and a link into the Claim Log.
 * "Awaiting payroll" vs. "Disbursed" deliberately distinguishes payroll inclusion from actual
 * payment - see CeaClaimResponse.payrollInclusion/disbursedAt.
 */
export function DashboardTab({ onNavigateToTab }: { onNavigateToTab: (tab: CeaWorkspaceTabKey) => void }) {
  const { hasPermission } = useAuth()
  const isReviewer = hasPermission('CEA_HR_VIEW', 'CEA_FINANCE_VIEW', 'CEA_REGISTER_VIEW')
  const canSubmit = hasPermission('CEA_CLAIM_SUBMIT')

  const dashboardQuery = useQuery({
    queryKey: isReviewer ? ['cea-dashboard', 'admin'] : ['cea-my-dashboard'],
    queryFn: () => (isReviewer ? fetchCeaDashboard() : fetchMyCeaDashboard()),
  })
  const recentQuery = useQuery({
    queryKey: isReviewer ? ['cea-recent', 'admin'] : ['cea-my-claims'],
    queryFn: () => (isReviewer ? fetchAllCeaClaims() : fetchMyCeaClaims()),
  })

  if (dashboardQuery.isLoading) return <LoadingState label="Loading CEA overview..." />
  if (dashboardQuery.isError) {
    return <ErrorState message={describeApiError(dashboardQuery.error, 'Could not load the CEA dashboard.')} retry={dashboardQuery.refetch} />
  }
  const d = dashboardQuery.data
  const recent = (recentQuery.data ?? []).slice(0, 5)

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-sm font-semibold text-slate-700">CEA Overview</h2>
        {canSubmit && <PrimaryButton onClick={() => onNavigateToTab('claim-form')}>New claim</PrimaryButton>}
      </div>

      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <StatCard label="Awaiting HR Verification" value={d?.submittedCount ?? 0} />
        <StatCard label="Awaiting Finance Sanction" value={d?.verifiedCount ?? 0} />
        <StatCard label="Sanctioned - Awaiting Payroll" value={d?.awaitingPayrollCount ?? 0} />
        <StatCard label="Disbursed" value={d?.disbursedCount ?? 0} />
      </div>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Card>
          <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Claim value</h3>
          <div className="flex items-center justify-between py-1 text-sm">
            <span className="text-slate-600">Total claimed</span>
            <span className="font-semibold text-slate-800">{formatInr(d?.totalClaimedAmount ?? 0)}</span>
          </div>
          <div className="my-2 border-t border-slate-100" />
          <div className="flex items-center justify-between py-1 text-sm">
            <span className="text-slate-600">Finance sanctioned</span>
            <span className="font-semibold text-slate-800">{formatInr(d?.totalSanctionedAmount ?? 0)}</span>
          </div>
          <p className="mt-2 text-xs text-slate-400">Sanctioned amounts await payroll processing until actually disbursed.</p>
        </Card>
        <Card>
          <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Workflow</h3>
          <ol className="list-decimal space-y-1 pl-4 text-sm text-slate-600">
            <li>Employee checks eligibility and submits</li>
            <li>HR verifies eligibility and evidence</li>
            <li>Finance sanctions the payable amount</li>
            <li>Payroll processes the sanctioned bill</li>
          </ol>
        </Card>
      </div>

      <Card>
        <div className="mb-3 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-slate-700">Recent claims</h3>
          <SecondaryButton onClick={() => onNavigateToTab('claim-log')}>View claim log</SecondaryButton>
        </div>
        {recent.length === 0 ? (
          <p className="text-xs text-slate-400">No claims yet.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[800px] border-collapse text-xs">
              <thead>
                <tr className="border-b border-slate-300 text-left text-slate-500">
                  <th className="py-2 pr-3">Claim / Employee</th>
                  <th className="py-2 pr-3">Child / Type</th>
                  <th className="py-2 pr-3 text-right">Claimed</th>
                  <th className="py-2 pr-3 text-right">Admissible</th>
                  <th className="py-2 pr-3">Status</th>
                </tr>
              </thead>
              <tbody>
                {recent.map((c) => (
                  <tr key={c.id} className="border-b border-slate-100">
                    <td className="py-1.5 pr-3">
                      <span className="font-medium">#{c.claimNo}</span>
                      <span className="block text-slate-400">{c.employeeCode} · {c.fullName}</span>
                    </td>
                    <td className="py-1.5 pr-3">
                      {c.dependentName}
                      <span className="block text-slate-400">{CLAIM_TYPE_LABELS[c.claimType]}</span>
                    </td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.claimedAmount)}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.admissibleAmount)}</td>
                    <td className="py-1.5 pr-3">
                      <Badge tone={STATUS_TONE(c.claimStatus)}>{c.claimStatus}</Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  )
}
