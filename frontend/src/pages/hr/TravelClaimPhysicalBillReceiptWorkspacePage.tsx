import { TravelClaimHistoryEntries } from '../../components/travel/TravelClaimHistoryEntries'
import { useState } from 'react'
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
  TravelClaimPhysicalBillReceiptResponse,
  TravelClaimPhysicalBillStatus,
  TravelClaimPhysicalBillWorkspaceItem,
} from '../../types/api'

const BASE = '/v1/travel-claims/hr'

const PERMISSIONS = {
  VIEW: 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW',
  RECORD: 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD',
  REVOKE: 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE',
  CONFIRM: 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM',
  FORWARD: 'TRAVEL_CLAIM_FORWARD_TO_FINANCE',
} as const

function physicalBillTone(status: TravelClaimPhysicalBillStatus): 'neutral' | 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'RECEIVED': return 'success'
    case 'NOT_RECEIVED': return 'danger'
    default: return 'warning'
  }
}

function physicalBillLabel(status: TravelClaimPhysicalBillStatus): string {
  switch (status) {
    case 'RECEIVED': return 'Received'
    case 'NOT_RECEIVED': return 'Not received'
    default: return 'Pending physical receipt'
  }
}

function formatInr(amount: number | null): string {
  return amount != null ? `₹${amount.toFixed(2)}` : '-'
}

function workspaceKey(filters: Record<string, string>) {
  return ['travel-claim-physical-bill-workspace', filters]
}

// ---- Record receipt confirmation dialog ------------------------------------

function RecordReceiptModal({ item, onClose }: { item: TravelClaimPhysicalBillWorkspaceItem; onClose: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [decision, setDecision] = useState<'RECEIVED' | 'NOT_RECEIVED'>('RECEIVED')
  const [confirmed, setConfirmed] = useState(false)
  const [remarks, setRemarks] = useState('')

  const record = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TravelClaimPhysicalBillReceiptResponse>(`${BASE}/claims/${item.claimId}/physical-bill-receipt`, {
        decision,
        remarks: remarks.trim() || null,
      })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Physical-bill receipt recorded.' })
      queryClient.invalidateQueries({ queryKey: ['travel-claim-physical-bill-workspace'] })
      onClose()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the physical-bill receipt.') }),
  })

  const canSubmit = decision === 'NOT_RECEIVED' || confirmed

  return (
    <Modal title={`Record Physical Bill Receipt - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-md">
      <dl className="grid grid-cols-2 gap-2 text-sm">
        <div><dt className="text-xs text-slate-500">Claim Bill No.</dt><dd>{item.claimRef ?? '-'}</dd></div>
        <div><dt className="text-xs text-slate-500">Employee</dt><dd>{item.employeeName} ({item.employeeCode})</dd></div>
        <div><dt className="text-xs text-slate-500">Designation</dt><dd>{item.designation ?? '-'}</dd></div>
        <div><dt className="text-xs text-slate-500">Claim Total</dt><dd>{formatInr(item.grandTotal)}</dd></div>
        <div><dt className="text-xs text-slate-500">Submitted</dt><dd>{item.submittedAt ? formatDate(item.submittedAt) : '-'}</dd></div>
      </dl>

      <div className="mt-4 flex gap-4 text-sm">
        <label className="flex items-center gap-2">
          <input type="radio" name="decision" checked={decision === 'RECEIVED'} onChange={() => setDecision('RECEIVED')} />
          Received
        </label>
        <label className="flex items-center gap-2">
          <input type="radio" name="decision" checked={decision === 'NOT_RECEIVED'} onChange={() => setDecision('NOT_RECEIVED')} />
          Not received / pending
        </label>
      </div>

      {decision === 'RECEIVED' && (
        <label className="mt-3 flex items-start gap-2 text-sm text-slate-700">
          <input type="checkbox" className="mt-0.5" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
          Signed physical TA/DA Claim Bill and supporting original invoices/tickets have been received.
        </label>
      )}

      <label className="mt-3 block text-xs font-medium text-slate-600">
        Remarks (optional)
        <textarea value={remarks} onChange={(e) => setRemarks(e.target.value)} rows={2}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>

      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!canSubmit || record.isPending} onClick={() => record.mutate()}>
          {record.isPending ? 'Saving…' : 'Confirm'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Revoke / correct dialog ------------------------------------------------

function RevokeModal({ item, onClose }: { item: TravelClaimPhysicalBillWorkspaceItem; onClose: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [reason, setReason] = useState('')

  const revoke = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TravelClaimPhysicalBillReceiptResponse>(`${BASE}/claims/${item.claimId}/physical-bill-receipt/revoke`, { reason })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Physical-bill receipt decision revoked.' })
      queryClient.invalidateQueries({ queryKey: ['travel-claim-physical-bill-workspace'] })
      onClose()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not revoke this decision.') }),
  })

  return (
    <Modal title={`Correct / Revoke Receipt - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-md">
      <p className="text-sm text-slate-600">
        This resets the physical-bill receipt decision to Pending so it can be re-recorded. A correction reason is mandatory and is kept in the audit trail.
      </p>
      <label className="mt-3 block text-xs font-medium text-slate-600">
        Correction reason *
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={3}
          className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
      </label>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
        <PrimaryButton disabled={!reason.trim() || revoke.isPending} onClick={() => revoke.mutate()}>
          {revoke.isPending ? 'Saving…' : 'Revoke decision'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- History modal ----------------------------------------------------------

function HistoryModal({ claimId, onClose }: { claimId: number; onClose: () => void }) {
  const { data, isLoading, isError } = useQuery({
    queryKey: ['travel-claim-physical-bill-history', claimId],
    queryFn: async () => (await apiClient.get<TravelClaimActionHistoryEntry[]>(`${BASE}/claims/${claimId}/history`)).data,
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

export function TravelClaimPhysicalBillReceiptWorkspacePage() {
  const { me } = useAuth()
  const permissions = me?.permissions ?? []
  const canRecord = permissions.includes(PERMISSIONS.RECORD)
  const canRevoke = permissions.includes(PERMISSIONS.REVOKE)
  const canConfirm = permissions.includes(PERMISSIONS.CONFIRM)
  const canForward = permissions.includes(PERMISSIONS.FORWARD)

  const { show } = useToast()
  const queryClient = useQueryClient()

  const [claimRef, setClaimRef] = useState('')
  const [employeeCode, setEmployeeCode] = useState('')
  const [employeeName, setEmployeeName] = useState('')
  const [officeName, setOfficeName] = useState('')
  const [physicalBillStatus, setPhysicalBillStatus] = useState<'' | TravelClaimPhysicalBillStatus>('')

  const [recordTarget, setRecordTarget] = useState<TravelClaimPhysicalBillWorkspaceItem | null>(null)
  const [revokeTarget, setRevokeTarget] = useState<TravelClaimPhysicalBillWorkspaceItem | null>(null)
  const [historyClaimId, setHistoryClaimId] = useState<number | null>(null)
  const [assessmentTarget, setAssessmentTarget] = useState<TravelClaimPhysicalBillWorkspaceItem | null>(null)

  const filters = {
    claimRef: claimRef.trim(),
    employeeCode: employeeCode.trim(),
    employeeName: employeeName.trim(),
    officeName: officeName.trim(),
    physicalBillStatus,
  }

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: workspaceKey(filters),
    queryFn: async () =>
      (await apiClient.get<TravelClaimPhysicalBillWorkspaceItem[]>(`${BASE}/physical-bill-receipts`, {
        params: {
          claimRef: filters.claimRef || undefined,
          employeeCode: filters.employeeCode || undefined,
          employeeName: filters.employeeName || undefined,
          officeName: filters.officeName || undefined,
          physicalBillStatus: filters.physicalBillStatus || undefined,
        },
      })).data,
  })
  const rows = data ?? []

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ['travel-claim-physical-bill-workspace'] })
  }

  const confirmMutation = useMutation({
    mutationFn: async (claimId: number) =>
      (await apiClient.post<TravelClaimPhysicalBillReceiptResponse>(`${BASE}/claims/${claimId}/physical-bill-receipt/confirm`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Physical-document check confirmed complete.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not confirm the check complete.') }),
  })


  async function viewBill(claimId: number) {
    try {
      const response = await apiClient.get(`${BASE}/claims/${claimId}/physical-bill-receipt/bill`, { responseType: 'blob' })
      const url = window.URL.createObjectURL(new Blob([response.data], { type: 'application/pdf' }))
      window.open(url, '_blank')
    } catch (err) {
      show({ tone: 'error', message: describeApiError(err, 'Could not open the Claim Bill PDF.') })
    }
  }

  return (
    <div>
      <PageHeader
        title="HR Bill Receipt and Verification"
        description="Record physical bill receipt, verify journey and hotel amounts, calculate eligible DA, and submit HR recommendations to Finance for sanction."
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
          <label className="text-xs font-medium text-slate-600">Receipt Status
            <select className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={physicalBillStatus} onChange={(e) => setPhysicalBillStatus(e.target.value as '' | TravelClaimPhysicalBillStatus)}>
              <option value="">All</option>
              <option value="PENDING">Pending physical receipt</option>
              <option value="RECEIVED">Received</option>
              <option value="NOT_RECEIVED">Not received</option>
            </select>
          </label>
        </div>
      </Card>

      {isLoading && <LoadingState label="Loading claims…" />}
      {isError && <ErrorState message="Could not load the HR Bill Receipt workspace." retry={() => refetch()} />}
      {!isLoading && !isError && rows.length === 0 && <EmptyState message="No submitted TA/DA claims match these filters." />}

      <div className="space-y-3">
        {rows.map((item) => {
          const isSubmitted = item.status === 'SUBMITTED'
          const isReceived = item.physicalBillStatus === 'RECEIVED'
          const isCheckComplete = item.physicalBillCheckCompletedAt !== null
          return (
            <Card key={item.claimId} className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <h3 className="font-medium text-slate-800">{item.claimRef ?? `Claim #${item.claimId}`} · {item.employeeName} ({item.employeeCode})</h3>
                <p className="mt-1 text-sm text-slate-500">
                  {item.designation ?? 'Designation not recorded'} · {item.officeName ?? 'Office not recorded'}
                </p>
                <p className="mt-1 text-sm text-slate-500">
                  Claim total: {formatInr(item.grandTotal)} · Submitted: {item.submittedAt ? formatDate(item.submittedAt) : '-'}
                </p>
                <div className="mt-2 flex flex-wrap gap-2">
                  <Badge tone={item.status === 'HR_APPROVED' ? 'success' : 'brand'}>{item.status.replace(/_/g, ' ')}</Badge>
                  <Badge tone={physicalBillTone(item.physicalBillStatus)}>{physicalBillLabel(item.physicalBillStatus)}</Badge>
                </div>
              </div>
              <div className="flex flex-wrap gap-2">
                <SecondaryButton onClick={() => viewBill(item.claimId)}>View Claim Bill PDF</SecondaryButton>
                <SecondaryButton onClick={() => setHistoryClaimId(item.claimId)}>View history</SecondaryButton>
                {(isReceived || !isSubmitted) && <SecondaryButton onClick={() => setAssessmentTarget(item)}>{isSubmitted || item.financeBillStatus === 'RETURNED_TO_HR' ? 'Verify amounts' : 'View HR verification'}</SecondaryButton>}
                {canRecord && isSubmitted && item.physicalBillStatus === 'PENDING' && (
                  <PrimaryButton onClick={() => setRecordTarget(item)}>Record receipt</PrimaryButton>
                )}
                {canRevoke && isSubmitted && item.physicalBillStatus !== 'PENDING' && (
                  <SecondaryButton onClick={() => setRevokeTarget(item)}>Correct / Revoke</SecondaryButton>
                )}
                {canConfirm && isSubmitted && isReceived && !isCheckComplete && (
                  <PrimaryButton disabled={confirmMutation.isPending} onClick={() => confirmMutation.mutate(item.claimId)}>
                    Confirm check complete
                  </PrimaryButton>
                )}
                {canForward && isSubmitted && isReceived && isCheckComplete && (
                  <PrimaryButton onClick={() => setAssessmentTarget(item)}>
                    Forward to Finance
                  </PrimaryButton>
                )}
              </div>
            </Card>
          )
        })}
      </div>

      {recordTarget && <RecordReceiptModal item={recordTarget} onClose={() => setRecordTarget(null)} />}
      {revokeTarget && <RevokeModal item={revokeTarget} onClose={() => setRevokeTarget(null)} />}
      {assessmentTarget && <TravelClaimHrAssessmentModal claimId={assessmentTarget.claimId} claimRef={assessmentTarget.claimRef}
        editable={(assessmentTarget.status === 'SUBMITTED' || (assessmentTarget.status === 'HR_APPROVED' && assessmentTarget.financeBillStatus === 'RETURNED_TO_HR')) && (canRecord || canConfirm || canForward)}
        canForward={canForward && ((assessmentTarget.status === 'SUBMITTED' && assessmentTarget.physicalBillCheckCompletedAt !== null) || assessmentTarget.financeBillStatus === 'RETURNED_TO_HR')}
        forwardEndpoint={assessmentTarget.financeBillStatus === 'RETURNED_TO_HR' ? `/v1/travel-claims/finance/${assessmentTarget.claimId}/hr-reforward` : undefined}
        onClose={() => setAssessmentTarget(null)} onSaved={invalidate} />}
      {historyClaimId !== null && <HistoryModal claimId={historyClaimId} onClose={() => setHistoryClaimId(null)} />}
    </div>
  )
}
