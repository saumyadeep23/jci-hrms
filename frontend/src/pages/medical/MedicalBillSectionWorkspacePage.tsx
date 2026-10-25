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
  MedicalClaimBillSectionDetailResponse,
  MedicalClaimBillSectionWorkspaceItem,
} from '../../types/api'

const BASE = '/v1/medical-claims/bill-section'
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
 * MED-5: Bill Section Scrutiny & HR Approval workspace. The physical-receipt custody checkpoint
 * (_RECORD) is kept visibly separate from every approval/override/forward/reject action (_DECIDE),
 * matching the backend's own maker/checker permission split - a user with only _RECORD sees the
 * receipt checklist but none of the decision buttons.
 */
export function MedicalBillSectionWorkspacePage() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const qc = useQueryClient()
  const canRecord = hasPermission('MEDICAL_CLAIM_BILL_SECTION_RECORD')
  const canDecide = hasPermission('MEDICAL_CLAIM_BILL_SECTION_DECIDE')

  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [overrideLineId, setOverrideLineId] = useState<number | null>(null)
  const [overrideAmount, setOverrideAmount] = useState('')
  const [overrideReason, setOverrideReason] = useState('')
  const [reasonAction, setReasonAction] = useState<'return' | 'reject' | null>(null)
  const [reasonText, setReasonText] = useState('')
  const [showHistory, setShowHistory] = useState(false)

  const listQuery = useQuery({
    queryKey: ['medical-bill-section-claims'],
    queryFn: async () => (await apiClient.get<MedicalClaimBillSectionWorkspaceItem[]>(`${BASE}/claims`)).data,
  })
  const items = listQuery.data ?? []

  const detailQuery = useQuery({
    queryKey: ['medical-bill-section-detail', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}`)).data,
    enabled: selectedId != null,
  })

  const historyQuery = useQuery({
    queryKey: ['medical-bill-section-history', selectedId],
    queryFn: async () => (await apiClient.get<MedicalClaimActionResponse[]>(`${BASE}/claims/${selectedId}/history`)).data,
    enabled: selectedId != null && showHistory,
  })

  function invalidate() {
    qc.invalidateQueries({ queryKey: ['medical-bill-section-claims'] })
    qc.invalidateQueries({ queryKey: ['medical-bill-section-detail', selectedId] })
    qc.invalidateQueries({ queryKey: ['medical-bill-section-history', selectedId] })
  }

  const receiptMutation = useMutation({
    mutationFn: async (decision: 'RECEIVED' | 'NOT_RECEIVED') =>
      (await apiClient.post<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}/physical-receipt`, { decision, remarks: null })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Physical receipt recorded.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the physical receipt.') }),
  })
  const confirmCheckMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}/physical-receipt/confirm`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Custody check confirmed complete.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not confirm the check.') }),
  })
  const overrideMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillSectionDetailResponse>(
      `${BASE}/claims/${selectedId}/lines/${overrideLineId}/override`, { hrAllowedAmount: Number(overrideAmount), reason: overrideReason.trim() },
    )).data,
    onSuccess: () => { show({ tone: 'success', message: 'Line decision recorded.' }); setOverrideLineId(null); setOverrideAmount(''); setOverrideReason(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the line decision.') }),
  })
  const returnMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}/return-to-employee`, { reason: reasonText.trim() })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Claim returned to employee.' }); setReasonAction(null); setReasonText(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not return the claim.') }),
  })
  const forwardMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}/forward-to-finance`, { reason: null })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Forwarded to Finance.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not forward to Finance - the custody check may still be incomplete.') }),
  })
  const rejectMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillSectionDetailResponse>(`${BASE}/claims/${selectedId}/reject`, { reason: reasonText.trim() })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Claim rejected.' }); setReasonAction(null); setReasonText(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reject the claim.') }),
  })

  const detail = detailQuery.data

  return (
    <div className="grid gap-6 lg:grid-cols-[360px_1fr]">
      <div>
        {listQuery.isLoading && <LoadingState label="Loading queue…" />}
        {listQuery.isError && <ErrorState message="Could not load the Bill Section queue." retry={() => listQuery.refetch()} />}
        {!listQuery.isLoading && items.length === 0 && <EmptyState message="No claims awaiting Bill Section." />}
        <div className="space-y-2">
          {items.map((item) => (
            <button key={item.id} type="button" onClick={() => { setSelectedId(item.id); setShowHistory(false) }}
              className={`block w-full rounded-lg border p-3 text-left text-sm ${selectedId === item.id ? 'border-brand-forest bg-brand-forest/5' : 'border-slate-200 hover:bg-slate-50'}`}>
              <div className="flex items-center justify-between gap-2">
                <span className="font-medium">{item.claimNumber}</span>
                <Badge tone={item.physicalBillStatus === 'RECEIVED' ? 'success' : 'warning'}>{item.physicalBillStatus}</Badge>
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
                <Badge tone={detail.physicalBillStatus === 'RECEIVED' ? 'success' : 'warning'}>{detail.physicalBillStatus}</Badge>
              </div>
              <p className="mt-2 text-sm text-slate-600">Claimed: ₹{detail.totalClaimedAmount.toFixed(2)} · Allowed so far: {detail.totalAllowedAmount != null ? `₹${detail.totalAllowedAmount.toFixed(2)}` : 'Not yet decided'}</p>
              {detail.physicalBillRemarks && <p className="mt-1 text-xs text-slate-500">Receipt remarks: {detail.physicalBillRemarks}</p>}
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

            {canRecord && (
              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Physical Bill Receipt &amp; Custody Checklist</h3>
                <p className="mt-1 text-xs text-slate-500">Record whether the physical signed bill packet has actually been received before any scrutiny decision is made.</p>
                <div className="mt-3 flex flex-wrap gap-2">
                  <PrimaryButton disabled={receiptMutation.isPending} onClick={() => receiptMutation.mutate('RECEIVED')}>Mark Received</PrimaryButton>
                  <SecondaryButton disabled={receiptMutation.isPending} onClick={() => receiptMutation.mutate('NOT_RECEIVED')}>Mark Not Received</SecondaryButton>
                  <SecondaryButton disabled={confirmCheckMutation.isPending} onClick={() => confirmCheckMutation.mutate()}>Confirm Custody Check Complete</SecondaryButton>
                </div>
              </Card>
            )}

            <Card>
              <h3 className="text-sm font-semibold text-slate-700">Evidence &amp; Scrutiny — Line by Line</h3>
              <div className="mt-3 space-y-3">
                {detail.admissibilityLines.map((line) => (
                  <div key={line.id} className="rounded-md border border-slate-200 p-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="text-sm font-medium">{line.itemName}</span>
                      <Badge tone={line.status === 'MATCHED' ? 'success' : 'warning'}>{admissibilityLabel(line.status)}</Badge>
                    </div>
                    <dl className="mt-2 grid gap-2 text-xs sm:grid-cols-4">
                      <div><dt className="text-slate-500">Claimed</dt><dd>₹{line.claimedAmount.toFixed(2)}</dd></div>
                      <div><dt className="text-slate-500">System Reference</dt><dd>{line.allowedAmount != null ? `₹${line.allowedAmount.toFixed(2)}` : 'Unresolved'}</dd></div>
                      <div><dt className="text-slate-500">HR-Allowed</dt><dd>{line.hrAllowedAmount != null ? `₹${line.hrAllowedAmount.toFixed(2)}` : 'Not yet decided'}</dd></div>
                      <div><dt className="text-slate-500">Reason</dt><dd>{line.hrDecisionReason ?? '-'}</dd></div>
                    </dl>
                    {canDecide && (
                      overrideLineId === line.id ? (
                        <div className="mt-2 flex flex-wrap items-end gap-2">
                          <label className="text-xs font-medium text-slate-600">HR-Allowed Amount (may exceed reference, never exceed claimed)
                            <input type="number" min={0} max={line.claimedAmount} step={0.01} className={inputClass} value={overrideAmount} onChange={(e) => setOverrideAmount(e.target.value)} />
                          </label>
                          <label className="text-xs font-medium text-slate-600">Reason *
                            <input className={inputClass} value={overrideReason} onChange={(e) => setOverrideReason(e.target.value)} />
                          </label>
                          <PrimaryButton disabled={!overrideAmount.trim() || !overrideReason.trim() || overrideMutation.isPending} onClick={() => overrideMutation.mutate()}>Save</PrimaryButton>
                          <SecondaryButton onClick={() => setOverrideLineId(null)}>Cancel</SecondaryButton>
                        </div>
                      ) : (
                        <SecondaryButton className="mt-2" onClick={() => { setOverrideLineId(line.id); setOverrideAmount(line.hrAllowedAmount != null ? String(line.hrAllowedAmount) : line.allowedAmount != null ? String(line.allowedAmount) : ''); setOverrideReason(line.hrDecisionReason ?? '') }}>
                          {line.hrAllowedAmount != null ? 'Revise HR Decision' : 'Decide HR-Allowed Amount'}
                        </SecondaryButton>
                      )
                    )}
                  </div>
                ))}
              </div>
            </Card>

            <Card>
              <h3 className="text-sm font-semibold text-slate-700">Documents</h3>
              <ul className="mt-2 space-y-1 text-xs text-slate-600">
                {detail.documents.map((d) => (
                  <li key={d.id}>{d.originalFilename ?? `Document ${d.id}`} · {d.documentType} · {d.identificationStatus}</li>
                ))}
              </ul>
            </Card>

            {canDecide && (
              <Card>
                <h3 className="text-sm font-semibold text-slate-700">Decision</h3>
                <div className="mt-3 flex flex-wrap gap-2">
                  <PrimaryButton disabled={forwardMutation.isPending} onClick={() => forwardMutation.mutate()}>Forward to Finance</PrimaryButton>
                  <SecondaryButton onClick={() => setReasonAction('return')}>Return to Employee</SecondaryButton>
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
