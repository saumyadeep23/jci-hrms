import { TravelClaimHistoryEntries } from '../../components/travel/TravelClaimHistoryEntries'
import { useState } from 'react'
import { TravelClaimFinanceSanctionModal } from '../../components/travel/TravelClaimFinanceSanctionModal'
import { TravelClaimHrAssessmentModal } from '../../components/travel/TravelClaimHrAssessmentModal'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { Modal } from '../../components/common/Modal'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import type {
  TravelClaimActionHistoryEntry,
  TravelClaimFinanceBillStatus,
  TravelClaimFinanceDetailResponse,
  TravelClaimFinanceWorkspaceItem,
} from '../../types/api'

const BASE = '/v1/travel-claims/finance'


const PERMISSIONS = {
  VIEW: 'TRAVEL_CLAIM_FINANCE_VIEW',
  EXAMINE: 'TRAVEL_CLAIM_FINANCE_EXAMINE',
  RETURN_TO_HR: 'TRAVEL_CLAIM_FINANCE_RETURN_TO_HR',
  APPROVE: 'TRAVEL_CLAIM_FINANCE_APPROVE',
  HR_REFORWARD: 'TRAVEL_CLAIM_FORWARD_TO_FINANCE',
  DISBURSEMENT_PREPARE: 'DISBURSEMENT_PREPARE',
  DISBURSEMENT_AUTHORIZE: 'DISBURSEMENT_AUTHORIZE',
} as const

function financeBillTone(status: TravelClaimFinanceBillStatus): 'neutral' | 'success' | 'warning' | 'danger' | 'brand' {
  switch (status) {
    case 'APPROVED': return 'success'
    case 'RETURNED_TO_HR': return 'danger'
    case 'UNDER_EXAMINATION': return 'brand'
    default: return 'warning'
  }
}

function financeBillLabel(status: TravelClaimFinanceBillStatus): string {
  switch (status) {
    case 'APPROVED': return 'Finance sanctioned'
    case 'RETURNED_TO_HR': return 'Returned to HR'
    case 'UNDER_EXAMINATION': return 'Under examination'
    default: return 'Pending examination'
  }
}

function formatInr(amount: number | null): string {
  return amount != null ? `₹${amount.toFixed(2)}` : '-'
}

function workspaceKey(filters: Record<string, string>) {
  return ['travel-claim-finance-workspace', filters]
}

// ---- Examination note dialog ------------------------------------------------

function ExaminationModal({ item, onClose }: { item: TravelClaimFinanceWorkspaceItem; onClose: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [note, setNote] = useState('')

  const examine = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TravelClaimFinanceDetailResponse>(`${BASE}/${item.claimId}/examination`, { note: note.trim() || null })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Examination note added.' })
      queryClient.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
      onClose()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not add the examination note.') }),
  })

  return (
    <Modal title={`Add Examination Note - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-md">
      <label className="block text-xs font-medium text-slate-600">
        Internal Finance note
        <textarea value={note} onChange={(e) => setNote(e.target.value)} rows={4}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          placeholder="Never visible to the employee" />
      </label>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={examine.isPending} onClick={() => examine.mutate()}>
          {examine.isPending ? 'Saving…' : 'Save note'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Return to HR dialog -----------------------------------------------------

function ReturnToHrModal({ item, onClose }: { item: TravelClaimFinanceWorkspaceItem; onClose: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [reason, setReason] = useState('')

  const returnToHr = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TravelClaimFinanceDetailResponse>(`${BASE}/${item.claimId}/return-to-hr`, { reason })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim returned to HR.' })
      queryClient.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
      onClose()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not return this claim to HR.') }),
  })

  return (
    <Modal title={`Return to HR - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-md">
      <p className="text-sm text-slate-600">
        HR must resolve the issue and re-forward the claim before Finance can act on it again. A reason is mandatory and is kept in the audit trail.
      </p>
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Reason *
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={3}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!reason.trim() || returnToHr.isPending} onClick={() => returnToHr.mutate()}>
          {returnToHr.isPending ? 'Saving…' : 'Return to HR'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Detail drawer (claim + payment) -------------------------------------------
//
// authorize/pay/reverse are RETIRED from this page (Payments & Remittance Workspace, V272-V275) -
// the supplementary bill created on Finance approval is now authorized, paid, and (if needed)
// corrected entirely inside /remittance-workspace (source type CLAIM_SUPPLEMENTARY_BILL), under its
// own maker/checker/bank-submission/reconciliation controls. Only verify-payee remains here, as the
// upstream preparation step. See the approved plan at curious-cooking-ocean.md.

function DetailModal({ claimId, onClose, canAuthorize }: {
  claimId: number; onClose: () => void; canPrepare: boolean; canAuthorize: boolean
}) {

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['travel-claim-finance-detail', claimId],
    queryFn: async () => (await apiClient.get<TravelClaimFinanceDetailResponse>(`${BASE}/${claimId}`)).data,
  })

  const payment = data?.payment ?? null

  return (
    <Modal title={`Claim Detail - ${data?.claimRef ?? claimId}`} onClose={onClose}>
      {isLoading && <LoadingState label="Loading claim…" />}
      {isError && <ErrorState message="Could not load the claim detail." retry={() => refetch()} />}
      {data && (
        <div className="space-y-4 text-sm">
          <dl className="grid grid-cols-2 gap-2">
            <div><dt className="text-xs text-slate-500">Employee</dt><dd>{data.employeeName} ({data.employeeCode})</dd></div>
            <div><dt className="text-xs text-slate-500">Office</dt><dd>{data.officeName ?? '-'}</dd></div>
            <div><dt className="text-xs text-slate-500">Tour</dt><dd>{data.fromStation} → {data.toStation}</dd></div>
            <div><dt className="text-xs text-slate-500">Grand Total</dt><dd>{formatInr(data.grandTotal)}</dd></div>
            <div><dt className="text-xs text-slate-500">Advance Received</dt><dd>{formatInr(data.advanceReceived)}</dd></div>
            <div><dt className="text-xs text-slate-500">Suggested Net Claim</dt><dd>{formatInr(data.suggestedNetClaim)}</dd></div>
          </dl>

          <div>
            <h4 className="text-xs font-semibold uppercase text-slate-500">HR physical bill receipt</h4>
            <p>{data.physicalBillStatus} {data.physicalBillCheckCompletedAt ? '· check complete' : ''}</p>
          </div>

          <div>
            <h4 className="text-xs font-semibold uppercase text-slate-500">Finance examination</h4>
            <Badge tone={financeBillTone(data.financeBillStatus)}>{financeBillLabel(data.financeBillStatus)}</Badge>
            {data.financeExaminationNote && <p className="mt-1 text-xs text-slate-500">Note: {data.financeExaminationNote}</p>}
            {data.financeReturnReason && <p className="mt-1 text-xs text-slate-500">Return reason: {data.financeReturnReason}</p>}
            {data.financeApprovedNetClaim != null && (
              <p className="mt-1 text-xs text-slate-500">
                Sanctioned net claim {formatInr(data.financeApprovedNetClaim)}
                {data.financeDeductionAmount != null && ` − deduction ${formatInr(data.financeDeductionAmount)} (${data.financeDeductionReason})`}
                {' '}= net payable {formatInr(data.financeNetPayableAmount)}
              </p>
            )}
          </div>

          <div>
            <h4 className="text-xs font-semibold uppercase text-slate-500">Payment</h4>
            {!payment && <p className="text-xs text-slate-500">No payment record is required when the net sanctioned amount is zero; otherwise it is created on sanction.</p>}
            {payment && (
              <div className="space-y-2">
                <Badge tone={payment.status === 'PAID' ? 'success' : payment.status === 'FAILED' ? 'danger' : 'warning'}>
                  {payment.status.replace(/_/g, ' ')}
                </Badge>
                <p className="text-xs text-slate-500">
                  Payee verified: {payment.payeeVerified ? 'Yes' : 'No'} · Maker: {payment.makerEmployeeCode}
                  {payment.authorizerEmployeeCode && ` · Authorized by: ${payment.authorizerEmployeeCode}`}
                </p>
                {payment.paymentReference && (
                  <p className="text-xs text-slate-500">Reference: {payment.paymentReference} on {payment.paymentDate ? formatDate(payment.paymentDate) : '-'}</p>
                )}
                <div className="flex flex-wrap items-center gap-2">
                  <a href="/remittance-workspace?tab=preparation" className="text-xs font-medium text-brand-forest underline">Verify payee in Payments &amp; Remittance → Payment Preparation</a>
                  {canAuthorize && payment.status !== 'PAID' && payment.status !== 'REVERSED' && payment.status !== 'CANCELLED' && (
                    <a href="/remittance-workspace?tab=ready" className="text-xs font-medium text-brand-forest underline">
                      Authorize / pay / correct in Payments &amp; Remittance Workspace
                    </a>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      )}
    </Modal>
  )
}

// ---- History modal ----------------------------------------------------------

function HistoryModal({ claimId, onClose }: { claimId: number; onClose: () => void }) {
  const { data, isLoading, isError } = useQuery({
    queryKey: ['travel-claim-finance-history', claimId],
    queryFn: async () => (await apiClient.get<TravelClaimActionHistoryEntry[]>(`${BASE}/${claimId}/history`)).data,
  })
  return (
    <Modal title={`Claim History - #${claimId}`} onClose={onClose} maxWidthClassName="max-w-3xl">
      {isLoading && <LoadingState label="Loading history…" />}
      {isError && <ErrorState message="Could not load claim history." />}
      {data && <TravelClaimHistoryEntries entries={data} />}
    </Modal>
  )
}

// ---- Main workspace page -----------------------------------------------------

export function TravelClaimFinanceWorkspacePage() {
  const { me } = useAuth()
  const permissions = me?.permissions ?? []
  const canExamine = permissions.includes(PERMISSIONS.EXAMINE)
  const canReturnToHr = permissions.includes(PERMISSIONS.RETURN_TO_HR)
  const canApprove = permissions.includes(PERMISSIONS.APPROVE)
  const canHrReforward = permissions.includes(PERMISSIONS.HR_REFORWARD)
  const canHrEdit = canHrReforward || permissions.includes('TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD') || permissions.includes('TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM')
  const canPreparePayment = permissions.includes(PERMISSIONS.DISBURSEMENT_PREPARE)
  const canAuthorizePayment = permissions.includes(PERMISSIONS.DISBURSEMENT_AUTHORIZE)

  const { show } = useToast()
  const queryClient = useQueryClient()

  const [claimRef, setClaimRef] = useState('')
  const [employeeCode, setEmployeeCode] = useState('')
  const [employeeName, setEmployeeName] = useState('')
  const [officeName, setOfficeName] = useState('')
  const [financeBillStatus, setFinanceBillStatus] = useState<'' | TravelClaimFinanceBillStatus>('')

  const [examineTarget, setExamineTarget] = useState<TravelClaimFinanceWorkspaceItem | null>(null)
  const [returnTarget, setReturnTarget] = useState<TravelClaimFinanceWorkspaceItem | null>(null)
  const [approveTarget, setApproveTarget] = useState<TravelClaimFinanceWorkspaceItem | null>(null)
  const [detailClaimId, setDetailClaimId] = useState<number | null>(null)
  const [historyClaimId, setHistoryClaimId] = useState<number | null>(null)
  const [assessmentClaimId, setAssessmentClaimId] = useState<number | null>(null)

  const filters = {
    claimRef: claimRef.trim(),
    employeeCode: employeeCode.trim(),
    employeeName: employeeName.trim(),
    officeName: officeName.trim(),
    financeBillStatus,
  }

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: workspaceKey(filters),
    queryFn: async () =>
      (await apiClient.get<TravelClaimFinanceWorkspaceItem[]>(BASE, {
        params: {
          claimRef: filters.claimRef || undefined,
          employeeCode: filters.employeeCode || undefined,
          employeeName: filters.employeeName || undefined,
          officeName: filters.officeName || undefined,
          financeBillStatus: filters.financeBillStatus || undefined,
        },
      })).data,
  })
  const rows = data ?? []

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
  }



  async function viewBill(claimId: number) {
    try {
      const response = await apiClient.get(`${BASE}/${claimId}/bill`, { responseType: 'blob' })
      const url = window.URL.createObjectURL(new Blob([response.data], { type: 'application/pdf' }))
      window.open(url, '_blank')
    } catch (err) {
      show({ tone: 'error', message: describeApiError(err, 'Could not open the Claim Bill PDF.') })
    }
  }

  return (
    <div>
      <PageHeader
        title="TA/DA Finance Examination & Sanction"
        description="Review claim lines and supporting documents, record Finance sanctions, or return bills to HR with comments."
      />

      <Card className="mb-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <label className="text-xs font-medium text-slate-600">Claim Bill No.
            <input className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={claimRef} onChange={(e) => setClaimRef(e.target.value)} />
          </label>
          <label className="text-xs font-medium text-slate-600">Employee Code
            <input className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={employeeCode} onChange={(e) => setEmployeeCode(e.target.value)} />
          </label>
          <label className="text-xs font-medium text-slate-600">Employee Name
            <input className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={employeeName} onChange={(e) => setEmployeeName(e.target.value)} />
          </label>
          <label className="text-xs font-medium text-slate-600">Office
            <input className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={officeName} onChange={(e) => setOfficeName(e.target.value)} />
          </label>
          <label className="text-xs font-medium text-slate-600">Finance Status
            <select className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={financeBillStatus} onChange={(e) => setFinanceBillStatus(e.target.value as '' | TravelClaimFinanceBillStatus)}>
              <option value="">All</option>
              <option value="PENDING_EXAMINATION">Pending examination</option>
              <option value="UNDER_EXAMINATION">Under examination</option>
              <option value="RETURNED_TO_HR">Returned to HR</option>
              <option value="APPROVED">Finance sanctioned</option>
            </select>
          </label>
        </div>
      </Card>

      {isLoading && <LoadingState label="Loading claims…" />}
      {isError && <ErrorState message="Could not load the Finance Bill Examination workspace." retry={() => refetch()} />}
      {!isLoading && !isError && rows.length === 0 && <EmptyState message="No HR-forwarded TA/DA claims match these filters." />}

      <div className="space-y-3">
        {rows.map((item) => {
          const isActionable = item.status === 'HR_APPROVED'
          const isReturned = item.financeBillStatus === 'RETURNED_TO_HR'
          const isApproved = item.financeBillStatus === 'APPROVED'
          return (
            <Card key={item.claimId} className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <h3 className="font-medium text-slate-800">{item.claimRef ?? `Claim #${item.claimId}`} · {item.employeeName} ({item.employeeCode})</h3>
                <p className="mt-1 text-sm text-slate-500">
                  {item.designation ?? 'Designation not recorded'} · {item.officeName ?? 'Office not recorded'}
                </p>
                <p className="mt-1 text-sm text-slate-500">
                  Claim total: {formatInr(item.grandTotal)} · Suggested net claim: {formatInr(item.suggestedNetClaim)}
                  {item.hrForwardedAt && ` · HR forwarded: ${formatDate(item.hrForwardedAt)}`}
                </p>
                <div className="mt-2 flex flex-wrap gap-2">
                  <Badge tone={item.status === 'FINANCIALLY_APPROVED' ? 'success' : 'brand'}>{item.status.replace(/_/g, ' ')}</Badge>
                  <Badge tone={financeBillTone(item.financeBillStatus)}>{financeBillLabel(item.financeBillStatus)}</Badge>
                </div>
              </div>
              <div className="flex flex-wrap gap-2">
                <SecondaryButton onClick={() => viewBill(item.claimId)}>View Claim Bill PDF</SecondaryButton>
                <SecondaryButton onClick={() => setDetailClaimId(item.claimId)}>View detail</SecondaryButton>
                <SecondaryButton onClick={() => setHistoryClaimId(item.claimId)}>View history</SecondaryButton>
                <SecondaryButton onClick={() => setAssessmentClaimId(item.claimId)}>View HR verification</SecondaryButton>
                {canExamine && isActionable && !isApproved && !isReturned && (
                  <SecondaryButton onClick={() => setExamineTarget(item)}>Add examination note</SecondaryButton>
                )}
                {canReturnToHr && isActionable && !isApproved && !isReturned && (
                  <SecondaryButton onClick={() => setReturnTarget(item)}>Return to HR</SecondaryButton>
                )}
                {isApproved && <SecondaryButton onClick={() => setApproveTarget(item)}>View sanction details</SecondaryButton>}
                {canApprove && isActionable && !isApproved && !isReturned && (
                  <PrimaryButton onClick={() => setApproveTarget(item)}>Sanction</PrimaryButton>
                )}
                {canHrReforward && isActionable && isReturned && (
                  <PrimaryButton onClick={() => setAssessmentClaimId(item.claimId)}>
                    HR: Resolve &amp; re-forward
                  </PrimaryButton>
                )}
              </div>
            </Card>
          )
        })}
      </div>

      {examineTarget && <ExaminationModal item={examineTarget} onClose={() => setExamineTarget(null)} />}
      {returnTarget && <ReturnToHrModal item={returnTarget} onClose={() => setReturnTarget(null)} />}
      {approveTarget && <TravelClaimFinanceSanctionModal item={approveTarget} canReturn={canReturnToHr} onClose={() => setApproveTarget(null)} />}
      {detailClaimId !== null && (
        <DetailModal claimId={detailClaimId} onClose={() => setDetailClaimId(null)}
          canPrepare={canPreparePayment} canAuthorize={canAuthorizePayment} />
      )}
      {assessmentClaimId !== null && <TravelClaimHrAssessmentModal claimId={assessmentClaimId}
        editable={canHrEdit && rows.some(r => r.claimId === assessmentClaimId && r.financeBillStatus === 'RETURNED_TO_HR')}
        canForward={canHrReforward && rows.some(r => r.claimId === assessmentClaimId && r.financeBillStatus === 'RETURNED_TO_HR')}
        forwardEndpoint={`${BASE}/${assessmentClaimId}/hr-reforward`} onSaved={invalidate} onClose={() => setAssessmentClaimId(null)} />}
      {historyClaimId !== null && <HistoryModal claimId={historyClaimId} onClose={() => setHistoryClaimId(null)} />}
    </div>
  )
}
