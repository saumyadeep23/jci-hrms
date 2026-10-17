import { useState } from 'react'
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
const PAYMENT_BASE = '/v1/claims-bill/supplementary-bills'

const PERMISSIONS = {
  VIEW: 'TRAVEL_CLAIM_FINANCE_VIEW',
  EXAMINE: 'TRAVEL_CLAIM_FINANCE_EXAMINE',
  RETURN_TO_HR: 'TRAVEL_CLAIM_FINANCE_RETURN_TO_HR',
  APPROVE: 'TRAVEL_CLAIM_FINANCE_APPROVE',
  HR_REFORWARD: 'TRAVEL_CLAIM_FORWARD_TO_FINANCE',
  DISBURSEMENT_PREPARE: 'DISBURSEMENT_PREPARE',
  DISBURSEMENT_AUTHORIZE: 'DISBURSEMENT_AUTHORIZE',
  DISBURSEMENT_REVERSE: 'DISBURSEMENT_REVERSE',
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
    case 'APPROVED': return 'Finance approved'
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

// ---- Approve dialog -----------------------------------------------------------

function ApproveModal({ item, onClose }: { item: TravelClaimFinanceWorkspaceItem; onClose: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [approvedNetClaim, setApprovedNetClaim] = useState(
    item.suggestedNetClaim != null ? item.suggestedNetClaim.toFixed(2) : '',
  )
  const [deductionAmount, setDeductionAmount] = useState('')
  const [deductionReason, setDeductionReason] = useState('')
  const [remarks, setRemarks] = useState('')

  const approvedValue = Number(approvedNetClaim)
  const deductionValue = deductionAmount.trim() === '' ? 0 : Number(deductionAmount)
  const netPayable = Number.isFinite(approvedValue) && Number.isFinite(deductionValue) ? approvedValue - deductionValue : null
  const deductionNeedsReason = deductionValue > 0 && !deductionReason.trim()
  const canSubmit = approvedNetClaim.trim() !== '' && Number.isFinite(approvedValue) && approvedValue >= 0
    && deductionValue >= 0 && deductionValue <= approvedValue && !deductionNeedsReason

  const approve = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TravelClaimFinanceDetailResponse>(`${BASE}/${item.claimId}/approve`, {
        approvedNetClaim: approvedValue,
        deductionAmount: deductionValue > 0 ? deductionValue : null,
        deductionReason: deductionValue > 0 ? deductionReason.trim() : null,
        remarks: remarks.trim() || null,
      })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim Finance-approved and handed off for payment.' })
      queryClient.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
      onClose()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not approve this claim.') }),
  })

  return (
    <Modal title={`Finance Approval - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-md">
      <dl className="grid grid-cols-2 gap-2 text-sm">
        <div><dt className="text-xs text-slate-500">Claim Total</dt><dd>{formatInr(item.grandTotal)}</dd></div>
        <div><dt className="text-xs text-slate-500">Advance Received</dt><dd>{formatInr(item.advanceReceived)}</dd></div>
        <div><dt className="text-xs text-slate-500">Suggested Net Claim</dt><dd>{formatInr(item.suggestedNetClaim)}</dd></div>
      </dl>

      <label className="mt-3 block text-xs font-medium text-slate-600">
        Approved net claim *
        <input type="number" step="0.01" value={approvedNetClaim} onChange={(e) => setApprovedNetClaim(e.target.value)}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Deductions / recoveries
        <input type="number" step="0.01" value={deductionAmount} onChange={(e) => setDeductionAmount(e.target.value)}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      {deductionValue > 0 && (
        <label className="mt-3 block text-xs font-medium text-slate-600">
          Deduction reason *
          <textarea value={deductionReason} onChange={(e) => setDeductionReason(e.target.value)} rows={2}
            className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
      )}
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Remarks (optional)
        <textarea value={remarks} onChange={(e) => setRemarks(e.target.value)} rows={2}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>

      <div className="mt-3 rounded-md bg-slate-50 p-3 text-sm">
        Net amount to be paid: <span className="font-medium">{netPayable != null ? formatInr(netPayable) : '-'}</span>
        <div className="text-xs text-slate-500">Approved Net Claim − Deductions/Recoveries = Net Amount Paid</div>
      </div>

      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!canSubmit || approve.isPending} onClick={() => approve.mutate()}>
          {approve.isPending ? 'Saving…' : 'Approve'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Payment: record / reverse dialogs ---------------------------------------

function RecordPaymentModal({ supplementaryBillId, onClose, onSuccess }: { supplementaryBillId: number; onClose: () => void; onSuccess: () => void }) {
  const { show } = useToast()
  const [paymentReference, setPaymentReference] = useState('')
  const [paymentDate, setPaymentDate] = useState('')

  const pay = useMutation({
    mutationFn: async () =>
      (await apiClient.patch(`${PAYMENT_BASE}/${supplementaryBillId}/pay`, { paymentReference, paymentDate })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Payment recorded.' }); onSuccess(); onClose() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the payment.') }),
  })

  return (
    <Modal title="Record Payment" onClose={onClose} maxWidthClassName="max-w-md">
      <label className="block text-xs font-medium text-slate-600">
        Payment / reference number *
        <input value={paymentReference} onChange={(e) => setPaymentReference(e.target.value)}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Payment date *
        <input type="date" value={paymentDate} onChange={(e) => setPaymentDate(e.target.value)}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!paymentReference.trim() || !paymentDate || pay.isPending} onClick={() => pay.mutate()}>
          {pay.isPending ? 'Saving…' : 'Record payment'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

function ReversePaymentModal({ supplementaryBillId, onClose, onSuccess }: { supplementaryBillId: number; onClose: () => void; onSuccess: () => void }) {
  const { show } = useToast()
  const [reason, setReason] = useState('')

  const reverse = useMutation({
    mutationFn: async () =>
      (await apiClient.patch(`${PAYMENT_BASE}/${supplementaryBillId}/reverse`, { reason })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Payment reversed/corrected.' }); onSuccess(); onClose() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reverse this payment.') }),
  })

  return (
    <Modal title="Correct / Reverse Payment" onClose={onClose} maxWidthClassName="max-w-md">
      <p className="text-sm text-slate-600">Original values are preserved; this creates an immutable correction audit event.</p>
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Correction reason *
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={3}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!reason.trim() || reverse.isPending} onClick={() => reverse.mutate()}>
          {reverse.isPending ? 'Saving…' : 'Reverse / correct'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Detail drawer (claim + payment) -------------------------------------------

function DetailModal({ claimId, onClose, canPrepare, canAuthorize, canReverse }: {
  claimId: number; onClose: () => void; canPrepare: boolean; canAuthorize: boolean; canReverse: boolean
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [recordPaymentOpen, setRecordPaymentOpen] = useState(false)
  const [reversePaymentOpen, setReversePaymentOpen] = useState(false)

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['travel-claim-finance-detail', claimId],
    queryFn: async () => (await apiClient.get<TravelClaimFinanceDetailResponse>(`${BASE}/${claimId}`)).data,
  })

  function invalidateAll() {
    refetch()
    queryClient.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
  }

  const verifyPayee = useMutation({
    mutationFn: async (billId: number) => (await apiClient.patch(`${PAYMENT_BASE}/${billId}/verify-payee`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Payee verified.' }); invalidateAll() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not verify the payee.') }),
  })

  const authorize = useMutation({
    mutationFn: async (billId: number) => (await apiClient.patch(`${PAYMENT_BASE}/${billId}/authorize`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Payment approved/released.' }); invalidateAll() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not approve/release this payment.') }),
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
                Approved net claim {formatInr(data.financeApprovedNetClaim)}
                {data.financeDeductionAmount != null && ` − deduction ${formatInr(data.financeDeductionAmount)} (${data.financeDeductionReason})`}
                {' '}= net payable {formatInr(data.financeNetPayableAmount)}
              </p>
            )}
          </div>

          <div>
            <h4 className="text-xs font-semibold uppercase text-slate-500">Payment</h4>
            {!payment && <p className="text-xs text-slate-500">No payment record yet - created automatically on Finance approval.</p>}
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
                <div className="flex flex-wrap gap-2">
                  {canPrepare && !payment.payeeVerified && payment.status === 'PENDING_AUTHORIZATION' && (
                    <SecondaryButton disabled={verifyPayee.isPending} onClick={() => verifyPayee.mutate(payment.supplementaryBillId)}>
                      Verify payee
                    </SecondaryButton>
                  )}
                  {canAuthorize && payment.payeeVerified && payment.status === 'PENDING_AUTHORIZATION' && (
                    <PrimaryButton disabled={authorize.isPending} onClick={() => authorize.mutate(payment.supplementaryBillId)}>
                      Approve / release payment
                    </PrimaryButton>
                  )}
                  {canAuthorize && payment.status === 'AUTHORIZED' && (
                    <PrimaryButton onClick={() => setRecordPaymentOpen(true)}>Record payment</PrimaryButton>
                  )}
                  {canReverse && payment.status !== 'REVERSED' && payment.status !== 'CANCELLED' && (
                    <SecondaryButton onClick={() => setReversePaymentOpen(true)}>Correct / reverse</SecondaryButton>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      )}
      {recordPaymentOpen && payment && (
        <RecordPaymentModal supplementaryBillId={payment.supplementaryBillId} onClose={() => setRecordPaymentOpen(false)} onSuccess={invalidateAll} />
      )}
      {reversePaymentOpen && payment && (
        <ReversePaymentModal supplementaryBillId={payment.supplementaryBillId} onClose={() => setReversePaymentOpen(false)} onSuccess={invalidateAll} />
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
    <Modal title={`Claim History - #${claimId}`} onClose={onClose}>
      {isLoading && <LoadingState label="Loading history…" />}
      {isError && <ErrorState message="Could not load claim history." />}
      {data && data.length === 0 && <EmptyState message="No actions recorded yet." />}
      {data && data.length > 0 && (
        <ul className="space-y-2 text-sm text-slate-600">
          {data.map((entry) => (
            <li key={entry.id} className="border-t border-slate-100 pt-2 first:border-t-0 first:pt-0">
              <span className="font-medium">{entry.actionType.replace(/_/g, ' ')}</span>
              {entry.fromStatus && entry.toStatus && entry.fromStatus !== entry.toStatus && <span> · {entry.fromStatus} → {entry.toStatus}</span>}
              {' · '}by {entry.actorEmployeeCode} · {formatDate(entry.actedAt)}
              {entry.actionReason && <div className="text-xs text-slate-400">{entry.actionReason}</div>}
            </li>
          ))}
        </ul>
      )}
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
  const canPreparePayment = permissions.includes(PERMISSIONS.DISBURSEMENT_PREPARE)
  const canAuthorizePayment = permissions.includes(PERMISSIONS.DISBURSEMENT_AUTHORIZE)
  const canReversePayment = permissions.includes(PERMISSIONS.DISBURSEMENT_REVERSE)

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

  const hrReforward = useMutation({
    mutationFn: async (claimId: number) => (await apiClient.post(`${BASE}/${claimId}/hr-reforward`, {})).data,
    onSuccess: () => { show({ tone: 'success', message: 'Claim re-forwarded to Finance.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not re-forward this claim.') }),
  })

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
        title="TA/DA Finance Bill Examination & Approval"
        description="Examine, return, or approve TA/DA claims HR has already cleared and forwarded. Never recalculates entitlement or edits submitted employee data."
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
              <option value="APPROVED">Finance approved</option>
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
                {canExamine && isActionable && !isApproved && !isReturned && (
                  <SecondaryButton onClick={() => setExamineTarget(item)}>Add examination note</SecondaryButton>
                )}
                {canReturnToHr && isActionable && !isApproved && !isReturned && (
                  <SecondaryButton onClick={() => setReturnTarget(item)}>Return to HR</SecondaryButton>
                )}
                {canApprove && isActionable && !isApproved && !isReturned && (
                  <PrimaryButton onClick={() => setApproveTarget(item)}>Approve</PrimaryButton>
                )}
                {canHrReforward && isActionable && isReturned && (
                  <PrimaryButton disabled={hrReforward.isPending} onClick={() => hrReforward.mutate(item.claimId)}>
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
      {approveTarget && <ApproveModal item={approveTarget} onClose={() => setApproveTarget(null)} />}
      {detailClaimId !== null && (
        <DetailModal claimId={detailClaimId} onClose={() => setDetailClaimId(null)}
          canPrepare={canPreparePayment} canAuthorize={canAuthorizePayment} canReverse={canReversePayment} />
      )}
      {historyClaimId !== null && <HistoryModal claimId={historyClaimId} onClose={() => setHistoryClaimId(null)} />}
    </div>
  )
}
