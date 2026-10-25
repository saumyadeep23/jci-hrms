import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../../components/common/ToastProvider'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'
import type {
  MedicalClaimAuthorityDecisionResponse,
  MedicalClaimDirectorFinanceDashboardResponse,
  MedicalClaimFinanceDetailResponse,
  MedicalClaimManagingDirectorDashboardResponse,
} from '../../types/api'

const DASHBOARD_BASE = '/v1/medical-claims/dashboard'
const AUTHORITY_BASE = '/v1/medical-claims/authority'
const FINANCE_BASE = '/v1/medical-claims/finance'
const inputClass = 'mt-1 block w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm'

/**
 * MED-7: Director Finance Concurrence + Managing Director Approval. Deliberately NOT gated by any
 * RBAC permission - every control here is reachable to any authenticated user, but every action and
 * every queue read performs the real identity check server-side (caller's employee id must equal
 * whoever PostAuthorityResolver currently resolves as the post holder). A user who is not that
 * incumbent sees the backend's own refusal message here, never a fabricated empty queue.
 */
export function MedicalAuthorityWorkspacePage() {
  const { show } = useToast()
  const qc = useQueryClient()
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [reasonAction, setReasonAction] = useState<'df-concur' | 'df-non-concur' | 'md-approve' | 'md-non-approve' | null>(null)
  const [reasonText, setReasonText] = useState('')

  const dfDashboard = useQuery({
    queryKey: ['medical-authority-df-dashboard'],
    queryFn: async () => (await apiClient.get<MedicalClaimDirectorFinanceDashboardResponse>(`${DASHBOARD_BASE}/director-finance`)).data,
    retry: false,
  })
  const mdDashboard = useQuery({
    queryKey: ['medical-authority-md-dashboard'],
    queryFn: async () => (await apiClient.get<MedicalClaimManagingDirectorDashboardResponse>(`${DASHBOARD_BASE}/managing-director`)).data,
    retry: false,
  })

  const awaitingIds = [...new Set([...(dfDashboard.data?.awaitingClaimIds ?? []), ...(mdDashboard.data?.awaitingClaimIds ?? [])])]

  const detailQuery = useQuery({
    queryKey: ['medical-authority-claim-detail', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimFinanceDetailResponse>(`${FINANCE_BASE}/claims/${selectedId}`)).data,
    enabled: selectedId != null,
  })
  const authorityHistoryQuery = useQuery({
    queryKey: ['medical-authority-history', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimAuthorityDecisionResponse[]>(`${AUTHORITY_BASE}/claims/${selectedId}/history`)).data,
    enabled: selectedId != null,
  })

  function invalidate() {
    qc.invalidateQueries({ queryKey: ['medical-authority-df-dashboard'] })
    qc.invalidateQueries({ queryKey: ['medical-authority-md-dashboard'] })
    qc.invalidateQueries({ queryKey: ['medical-authority-claim-detail', selectedId] })
    qc.invalidateQueries({ queryKey: ['medical-authority-history', selectedId] })
  }

  const decisionMutation = useMutation({
    mutationFn: async (action: NonNullable<typeof reasonAction>) => {
      const path = action === 'df-concur' ? 'director-finance-concurrence' : action === 'df-non-concur' ? 'director-finance-non-concurrence'
        : action === 'md-approve' ? 'managing-director-approval' : 'managing-director-non-approval'
      return (await apiClient.post<MedicalClaimAuthorityDecisionResponse>(`${AUTHORITY_BASE}/claims/${selectedId}/${path}`, { reason: reasonText.trim() || null })).data
    },
    onSuccess: () => { show({ tone: 'success', message: 'Decision recorded.' }); setReasonAction(null); setReasonText(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the decision. You may not be the currently resolved authority for this post, or this sanction version may have been superseded.') }),
  })

  const detail = detailQuery.data

  return (
    <div>
      <div className="mb-4 grid gap-3 sm:grid-cols-2">
        <Card>
          <h3 className="text-sm font-semibold text-slate-700">Director Finance</h3>
          {dfDashboard.isLoading && <LoadingState label="Loading…" />}
          {dfDashboard.isError && <p className="mt-1 text-sm text-amber-700">{describeApiError(dfDashboard.error, 'You are not the currently resolved Director Finance, or that post is not configured.')}</p>}
          {dfDashboard.data && <p className="mt-1 text-2xl font-semibold text-slate-800">{dfDashboard.data.awaitingConcurrenceCount} <span className="text-sm font-normal text-slate-500">awaiting concurrence</span></p>}
        </Card>
        <Card>
          <h3 className="text-sm font-semibold text-slate-700">Managing Director</h3>
          {mdDashboard.isLoading && <LoadingState label="Loading…" />}
          {mdDashboard.isError && <p className="mt-1 text-sm text-amber-700">{describeApiError(mdDashboard.error, 'You are not the currently resolved Managing Director, or that post is not configured.')}</p>}
          {mdDashboard.data && (
            <>
              <p className="mt-1 text-2xl font-semibold text-slate-800">{mdDashboard.data.awaitingApprovalCount} <span className="text-sm font-normal text-slate-500">awaiting approval</span></p>
              <p className="mt-1 text-xs text-slate-500">Current cycle {mdDashboard.data.currentCutoffCycleMonth}/{mdDashboard.data.currentCutoffCycleYear} · {mdDashboard.data.approvedInCurrentCycleCount} approved so far this cycle</p>
            </>
          )}
        </Card>
      </div>

      {dfDashboard.isError && mdDashboard.isError && (
        <Card className="mb-4 bg-amber-50">
          <p className="text-sm text-amber-800">
            Neither authority queue is reachable for your account. This workspace never grants Director Finance or Managing
            Director access through a general role or permission - only whoever is actually resolved as the current post holder
            can act here. If you believe you should hold one of these posts, check the Post Authority configuration rather than
            requesting a permission grant.
          </p>
        </Card>
      )}

      {awaitingIds.length === 0 && !dfDashboard.isLoading && !mdDashboard.isLoading && (dfDashboard.data || mdDashboard.data) && (
        <EmptyState message="Nothing is currently awaiting your decision." />
      )}

      <div className="grid gap-6 lg:grid-cols-[220px_1fr]">
        <div className="space-y-2">
          {awaitingIds.map((id) => (
            <button key={id} type="button" onClick={() => setSelectedId(id)}
              className={`block w-full rounded-lg border p-3 text-left text-sm ${selectedId === id ? 'border-brand-forest bg-brand-forest/5' : 'border-slate-200 hover:bg-slate-50'}`}>
              Claim #{id}
            </button>
          ))}
        </div>

        <div>
          {selectedId == null && awaitingIds.length > 0 && <EmptyState message="Select a claim." />}
          {detailQuery.isLoading && <LoadingState label="Loading claim…" />}
          {detailQuery.isError && <ErrorState message="Could not load this claim." />}
          {detail && (
            <div className="space-y-6">
              <Card>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <h2 className="text-lg font-semibold text-slate-800">{detail.claimNumber}</h2>
                    <p className="text-sm text-slate-500">{detail.employeeName} ({detail.employeeCode})</p>
                  </div>
                  <Badge tone="neutral">{detail.financeBillStatus.replace(/_/g, ' ')}</Badge>
                </div>
                {detail.latestSanction && (
                  <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-2 lg:grid-cols-4">
                    <div><dt className="text-xs text-slate-500">Sanction Version</dt><dd>v{detail.latestSanction.submissionVersion}</dd></div>
                    <div><dt className="text-xs text-slate-500">Gross Sanctioned</dt><dd>₹{detail.latestSanction.grossSanctionedAmount.toFixed(2)}</dd></div>
                    <div><dt className="text-xs text-slate-500">TDS</dt><dd>₹{detail.latestSanction.tdsAmount.toFixed(2)}</dd></div>
                    <div><dt className="text-xs text-slate-500">Net Payable</dt><dd className="font-semibold">₹{detail.latestSanction.netPayableAmount.toFixed(2)}</dd></div>
                  </dl>
                )}
                {!detail.latestSanction && <p className="mt-2 text-sm text-amber-700">No sanction exists yet for this claim - nothing to concur or approve.</p>}
              </Card>

              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Admissibility &amp; Evidence</h3>
                <div className="mt-2 space-y-2">
                  {detail.admissibilityLines.map((line) => (
                    <div key={line.id} className="rounded-md border border-slate-200 p-2 text-xs">
                      <span className="font-medium">{line.itemName}</span> — Claimed ₹{line.claimedAmount.toFixed(2)}, HR-Allowed {line.hrAllowedAmount != null ? `₹${line.hrAllowedAmount.toFixed(2)}` : 'not decided'}
                    </div>
                  ))}
                </div>
              </Card>

              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Authority Decision History (this claim)</h3>
                <div className="mt-2 space-y-1">
                  {(authorityHistoryQuery.data ?? []).map((d) => (
                    <p key={d.id} className="text-xs text-slate-500">
                      {formatInstantIST(d.decidedAt)} · {d.decidingEmployeeCode} ({d.authorityType}) · {d.decisionType.replace(/_/g, ' ')}
                      {d.remarks ? ` — ${d.remarks}` : ''}
                      {d.cutoffCycleMonth != null ? ` · cycle ${d.cutoffCycleMonth}/${d.cutoffCycleYear}` : ''}
                    </p>
                  ))}
                  {(authorityHistoryQuery.data ?? []).length === 0 && <p className="text-xs text-slate-400">No authority decisions recorded yet for this claim.</p>}
                </div>
              </Card>

              {detail.latestSanction && (
                <Card>
                  <h3 className="text-sm font-semibold text-slate-700">Record Your Decision</h3>
                  <p className="mt-1 text-xs text-slate-500">
                    Your decision applies to sanction version v{detail.latestSanction.submissionVersion} only. If Finance
                    re-sanctions this claim afterward, this decision no longer covers the new version and must be recorded again.
                  </p>
                  <div className="mt-3 flex flex-wrap gap-2">
                    <PrimaryButton onClick={() => setReasonAction('df-concur')}>Director Finance: Concur</PrimaryButton>
                    <SecondaryButton onClick={() => setReasonAction('df-non-concur')}>Director Finance: Non-Concur</SecondaryButton>
                    <PrimaryButton onClick={() => setReasonAction('md-approve')}>Managing Director: Approve</PrimaryButton>
                    <SecondaryButton onClick={() => setReasonAction('md-non-approve')}>Managing Director: Non-Approve</SecondaryButton>
                  </div>
                  {reasonAction && (
                    <div className="mt-3 rounded-md border border-slate-200 p-3">
                      <label className="text-xs font-medium text-slate-600">Remarks {reasonAction.includes('non') ? '(required)' : '(optional)'}
                        <textarea rows={2} className={inputClass} value={reasonText} onChange={(e) => setReasonText(e.target.value)} />
                      </label>
                      <div className="mt-2 flex gap-2">
                        <PrimaryButton disabled={(reasonAction.includes('non') && !reasonText.trim()) || decisionMutation.isPending}
                          onClick={() => decisionMutation.mutate(reasonAction)}>
                          Confirm
                        </PrimaryButton>
                        <SecondaryButton onClick={() => { setReasonAction(null); setReasonText('') }}>Cancel</SecondaryButton>
                      </div>
                    </div>
                  )}
                </Card>
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
