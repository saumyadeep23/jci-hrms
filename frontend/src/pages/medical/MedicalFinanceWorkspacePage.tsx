import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'
import type {
  MedicalClaimActionResponse,
  MedicalClaimBillSectionWorkspaceItem,
  MedicalClaimFinanceDetailResponse,
  MedicalClaimSanctionRequest,
} from '../../types/api'

const BASE = '/v1/medical-claims/finance'
const inputClass = 'mt-1 block w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm'

function admissibilityLabel(status: string): string {
  switch (status) {
    case 'MATCHED': return 'Matched to an active rate'
    case 'NO_RATE_MASTER_MATCH': return 'No matching rate - unresolved'
    case 'UNRESOLVED_NO_ITEM_CODE': return 'No item code - unresolved'
    case 'UNRESOLVED_NO_SERVICE_DATE': return 'No service date - unresolved'
    default: return status
  }
}

/**
 * MED-6: Finance Examination, Sanction & TDS workspace. Net payable is always the server's own
 * calculation from gross/TDS/advance (shown read-only after sanction), never computed client-side.
 * No disbursement action appears here - that happens only once the MED-7 authority gate (Director
 * Finance concurrence + Managing Director approval) has cleared, which this screen surfaces as
 * paymentReadyFromAuthorityGate rather than offering any payment button of its own.
 */
export function MedicalFinanceWorkspacePage() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const qc = useQueryClient()
  const canExamine = hasPermission('MEDICAL_CLAIM_FINANCE_EXAMINE')
  const canDecide = hasPermission('MEDICAL_CLAIM_FINANCE_DECIDE')

  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [showHistory, setShowHistory] = useState(false)
  const [reasonAction, setReasonAction] = useState<'return' | 'reject' | null>(null)
  const [reasonText, setReasonText] = useState('')
  const [sanctionForm, setSanctionForm] = useState<{ grossSanctionedAmount: string; tdsAmount: string; advanceAdjustmentAmount: string; remarks: string }>({
    grossSanctionedAmount: '', tdsAmount: '', advanceAdjustmentAmount: '', remarks: '',
  })
  const [showSanctionForm, setShowSanctionForm] = useState(false)

  const listQuery = useQuery({
    queryKey: ['medical-finance-claims'],
    queryFn: async () => (await apiClient.get<MedicalClaimBillSectionWorkspaceItem[]>(`${BASE}/claims`)).data,
  })
  const items = listQuery.data ?? []

  const detailQuery = useQuery({
    queryKey: ['medical-finance-detail', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimFinanceDetailResponse>(`${BASE}/claims/${selectedId}`)).data,
    enabled: selectedId != null,
  })

  const historyQuery = useQuery({
    queryKey: ['medical-finance-history', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimActionResponse[]>(`${BASE}/claims/${selectedId}/history`)).data,
    enabled: selectedId != null && showHistory,
  })

  function invalidate() {
    qc.invalidateQueries({ queryKey: ['medical-finance-claims'] })
    qc.invalidateQueries({ queryKey: ['medical-finance-detail', selectedId] })
    qc.invalidateQueries({ queryKey: ['medical-finance-history', selectedId] })
  }

  const examineMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimFinanceDetailResponse>(`${BASE}/claims/${selectedId}/examination`, { reason: null })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Marked under examination.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not start examination.') }),
  })
  const sanctionMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimFinanceDetailResponse>(`${BASE}/claims/${selectedId}/sanction`, {
      grossSanctionedAmount: Number(sanctionForm.grossSanctionedAmount),
      tdsAmount: sanctionForm.tdsAmount.trim() ? Number(sanctionForm.tdsAmount) : null,
      advanceAdjustmentAmount: sanctionForm.advanceAdjustmentAmount.trim() ? Number(sanctionForm.advanceAdjustmentAmount) : null,
      remarks: sanctionForm.remarks.trim() || null,
    } satisfies MedicalClaimSanctionRequest)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Sanction recorded.' }); setShowSanctionForm(false); setSanctionForm({ grossSanctionedAmount: '', tdsAmount: '', advanceAdjustmentAmount: '', remarks: '' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the sanction.') }),
  })
  const returnMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimFinanceDetailResponse>(`${BASE}/claims/${selectedId}/return-to-bill-section`, { reason: reasonText.trim() })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Returned to Bill Section.' }); setReasonAction(null); setReasonText(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not return the claim.') }),
  })
  const rejectMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimFinanceDetailResponse>(`${BASE}/claims/${selectedId}/reject`, { reason: reasonText.trim() })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Claim rejected.' }); setReasonAction(null); setReasonText(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reject the claim.') }),
  })

  const detail = detailQuery.data
  const netPreview = (() => {
    const gross = Number(sanctionForm.grossSanctionedAmount) || 0
    const tds = Number(sanctionForm.tdsAmount) || 0
    const advance = Number(sanctionForm.advanceAdjustmentAmount) || 0
    return gross - tds - advance
  })()

  return (
    <div className="grid gap-6 lg:grid-cols-[360px_1fr]">
      <div>
        {listQuery.isLoading && <LoadingState label="Loading queue…" />}
        {listQuery.isError && <ErrorState message="Could not load the Finance queue." retry={() => listQuery.refetch()} />}
        {!listQuery.isLoading && items.length === 0 && <EmptyState message="No claims awaiting Finance." />}
        <div className="space-y-2">
          {items.map((item) => (
            <button key={item.id} type="button" onClick={() => { setSelectedId(item.id); setShowHistory(false); setShowSanctionForm(false) }}
              className={`block w-full rounded-lg border p-3 text-left text-sm ${selectedId === item.id ? 'border-brand-forest bg-brand-forest/5' : 'border-slate-200 hover:bg-slate-50'}`}>
              <div className="flex items-center justify-between gap-2">
                <span className="font-medium">{item.claimNumber}</span>
                <Badge tone="neutral">{item.status.replace(/_/g, ' ')}</Badge>
              </div>
              <p className="mt-1 text-xs text-slate-500">{item.employeeName} ({item.employeeCode}) · ₹{item.totalClaimedAmount.toFixed(2)}</p>
            </button>
          ))}
        </div>
      </div>

      <div>
        {selectedId == null && <EmptyState message="Select a claim from the queue." />}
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
              <p className="mt-2 text-sm text-slate-600">Claimed: ₹{detail.totalClaimedAmount.toFixed(2)} · HR-Allowed Total: {detail.totalAllowedAmount != null ? `₹${detail.totalAllowedAmount.toFixed(2)}` : 'Not yet decided'}</p>
              {detail.financeExaminationNote && <p className="mt-1 text-xs text-slate-500">Examination note: {detail.financeExaminationNote}</p>}
              {detail.financeReturnReason && <p className="mt-1 text-xs text-amber-700">Last return reason: {detail.financeReturnReason}</p>}
              <p className="mt-2 text-xs font-medium">
                {detail.paymentReadyFromAuthorityGate
                  ? <span className="text-emerald-700">Director Finance concurrence and Managing Director approval are both recorded for this sanction - ready for payment handoff.</span>
                  : <span className="text-amber-700">Not yet ready for payment - awaiting Director Finance / Managing Director authority decisions on this sanction.</span>}
              </p>
              <SecondaryButton className="mt-3" onClick={() => setShowHistory((v) => !v)}>{showHistory ? 'Hide' : 'Show'} Full History</SecondaryButton>
              {showHistory && (
                <div className="mt-3 space-y-1">
                  {historyQuery.isLoading && <LoadingState label="Loading history…" />}
                  {(historyQuery.data ?? []).map((h) => (
                    <p key={h.id} className="text-xs text-slate-500">
                      {formatInstantIST(h.actedAt)} · {h.actorEmployeeCode} · {h.actionType.replace(/_/g, ' ')}
                      {h.actionReason ? ` — ${h.actionReason}` : ''}
                    </p>
                  ))}
                </div>
              )}
            </Card>

            <Card>
              <h3 className="text-sm font-semibold text-slate-700">Versioned Admissibility Trail</h3>
              <div className="mt-3 space-y-2">
                {detail.admissibilityLines.map((line) => (
                  <div key={line.id} className="rounded-md border border-slate-200 p-3 text-sm">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-medium">{line.itemName}</span>
                      <Badge tone={line.status === 'MATCHED' ? 'success' : 'warning'}>{admissibilityLabel(line.status)}</Badge>
                    </div>
                    <dl className="mt-2 grid gap-2 text-xs sm:grid-cols-4">
                      <div><dt className="text-slate-500">Claimed</dt><dd>₹{line.claimedAmount.toFixed(2)}</dd></div>
                      <div><dt className="text-slate-500">System Reference</dt><dd>{line.allowedAmount != null ? `₹${line.allowedAmount.toFixed(2)}` : 'Unresolved'}</dd></div>
                      <div><dt className="text-slate-500">HR-Allowed</dt><dd>{line.hrAllowedAmount != null ? `₹${line.hrAllowedAmount.toFixed(2)}` : 'Not decided'}</dd></div>
                      <div><dt className="text-slate-500">HR Reason</dt><dd>{line.hrDecisionReason ?? '-'}</dd></div>
                    </dl>
                  </div>
                ))}
              </div>
            </Card>

            {detail.latestSanction && (
              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Latest Sanction</h3>
                <dl className="mt-2 grid gap-2 text-sm sm:grid-cols-2 lg:grid-cols-4">
                  <div><dt className="text-xs text-slate-500">Submission Version</dt><dd>v{detail.latestSanction.submissionVersion}</dd></div>
                  <div><dt className="text-xs text-slate-500">Gross Sanctioned</dt><dd>₹{detail.latestSanction.grossSanctionedAmount.toFixed(2)}</dd></div>
                  <div><dt className="text-xs text-slate-500">TDS</dt><dd>₹{detail.latestSanction.tdsAmount.toFixed(2)}</dd></div>
                  <div><dt className="text-xs text-slate-500">Advance Adjustment</dt><dd>₹{detail.latestSanction.advanceAdjustmentAmount.toFixed(2)}</dd></div>
                  <div><dt className="text-xs text-slate-500">Net Payable (server-calculated)</dt><dd className="font-semibold">₹{detail.latestSanction.netPayableAmount.toFixed(2)}</dd></div>
                  <div><dt className="text-xs text-slate-500">Sanctioned By</dt><dd>{detail.latestSanction.sanctionedByEmployeeCode}</dd></div>
                </dl>
                {detail.latestSanction.remarks && <p className="mt-2 text-xs text-slate-500">Remarks: {detail.latestSanction.remarks}</p>}
                <p className="mt-2 text-xs text-slate-400">Re-sanctioning (below) creates a new version and invalidates any stale authority decisions tied to the old one.</p>
              </Card>
            )}

            {canExamine && detail.financeBillStatus === 'PENDING_EXAMINATION' && (
              <Card>
                <PrimaryButton disabled={examineMutation.isPending} onClick={() => examineMutation.mutate()}>Start Examination</PrimaryButton>
              </Card>
            )}

            {canDecide && (
              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Sanction &amp; TDS</h3>
                {!showSanctionForm ? (
                  <PrimaryButton className="mt-2" onClick={() => setShowSanctionForm(true)}>
                    {detail.latestSanction ? 'Re-Sanction (New Version)' : 'Sanction This Claim'}
                  </PrimaryButton>
                ) : (
                  <div className="mt-3 grid gap-3 sm:grid-cols-2">
                    <label className="text-xs font-medium text-slate-600">Gross Sanctioned Amount *
                      <input type="number" min={0} step={0.01} className={inputClass} value={sanctionForm.grossSanctionedAmount}
                        onChange={(e) => setSanctionForm({ ...sanctionForm, grossSanctionedAmount: e.target.value })} />
                    </label>
                    <label className="text-xs font-medium text-slate-600">TDS Amount
                      <input type="number" min={0} step={0.01} className={inputClass} value={sanctionForm.tdsAmount}
                        onChange={(e) => setSanctionForm({ ...sanctionForm, tdsAmount: e.target.value })} />
                    </label>
                    <label className="text-xs font-medium text-slate-600">Advance Adjustment
                      <input type="number" min={0} step={0.01} className={inputClass} value={sanctionForm.advanceAdjustmentAmount}
                        onChange={(e) => setSanctionForm({ ...sanctionForm, advanceAdjustmentAmount: e.target.value })} />
                    </label>
                    <label className="text-xs font-medium text-slate-600">Net Payable (preview - server recalculates authoritatively)
                      <input className={inputClass} disabled value={`₹${netPreview.toFixed(2)}`} />
                    </label>
                    <label className="text-xs font-medium text-slate-600 sm:col-span-2">Remarks
                      <textarea rows={2} className={inputClass} value={sanctionForm.remarks} onChange={(e) => setSanctionForm({ ...sanctionForm, remarks: e.target.value })} />
                    </label>
                    <div className="sm:col-span-2 flex gap-2">
                      <PrimaryButton disabled={!sanctionForm.grossSanctionedAmount.trim() || sanctionMutation.isPending} onClick={() => sanctionMutation.mutate()}>Confirm Sanction</PrimaryButton>
                      <SecondaryButton onClick={() => setShowSanctionForm(false)}>Cancel</SecondaryButton>
                    </div>
                  </div>
                )}
                <div className="mt-4 flex flex-wrap gap-2">
                  <SecondaryButton onClick={() => setReasonAction('return')}>Return to Bill Section</SecondaryButton>
                  <SecondaryButton onClick={() => setReasonAction('reject')}>Reject</SecondaryButton>
                </div>
                {reasonAction && (
                  <div className="mt-3 rounded-md border border-slate-200 p-3">
                    <label className="text-xs font-medium text-slate-600">Reason *
                      <textarea rows={2} className={inputClass} value={reasonText} onChange={(e) => setReasonText(e.target.value)} />
                    </label>
                    <div className="mt-2 flex gap-2">
                      <PrimaryButton disabled={!reasonText.trim() || returnMutation.isPending || rejectMutation.isPending}
                        onClick={() => (reasonAction === 'return' ? returnMutation.mutate() : rejectMutation.mutate())}>
                        Confirm {reasonAction === 'return' ? 'Return' : 'Reject'}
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
  )
}
