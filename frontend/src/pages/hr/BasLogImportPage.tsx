import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { UploadCloud } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Card, EmptyState, ErrorState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import { DatePicker } from '../../components/common/DatePicker'
import { useToast } from '../../components/common/ToastProvider'
import { useAuth } from '../../auth/AuthContext'

type Row = Record<string, unknown>

const REVIEW_STATUS_OPTIONS = ['VALID', 'CONFLICT', 'DUPLICATE', 'UNMATCHED', 'INCOMPLETE', 'SKIPPED_NON_WORKING', 'SKIPPED_PROTECTED', 'MANUAL_CORRECTION'] as const
const REVIEW_STATUS_LABELS: Record<string, string> = {
  VALID: 'New punch',
  CONFLICT: 'Replacement candidate',
  DUPLICATE: 'Duplicate',
  UNMATCHED: 'Unmatched paycode',
  INCOMPLETE: 'Incomplete (needs a decision)',
  SKIPPED_NON_WORKING: 'Weekly off / holiday',
  SKIPPED_PROTECTED: 'Protected record — skipped',
  MANUAL_CORRECTION: 'Has a manual correction',
}

function fmtTime(v: unknown): string {
  if (!v) return '--'
  return formatDate(String(v), 'dd-MM-yyyy, hh:mm a')
}

/** Adds a missing BAS punch or explicitly overrides a supplied BAS punch. Every change remains an append-only, reasoned correction. */
function CorrectionModal({ row, onClose, onSubmit, isPending }: { row: Row; onClose: () => void; onSubmit: (payload: { correctionType?: string; correctedValue?: string; correctedInTime?: string; correctedOutTime?: string; reason: string }) => void; isPending: boolean }) {
  const missingIn = !row.proposed_in_time
  const missingOut = !row.proposed_out_time
  const bothMissing = missingIn && missingOut
  const correctionOptions = [
    ...(missingIn ? [{ value: 'ADD_MISSING_IN', label: 'Add missing IN time' }] : [{ value: 'OVERRIDE_IN', label: 'Override BAS IN time' }]),
    ...(missingOut ? [{ value: 'ADD_MISSING_OUT', label: 'Add missing OUT time' }] : [{ value: 'OVERRIDE_OUT', label: 'Override BAS OUT time' }]),
  ]
  const [correctionType, setCorrectionType] = useState(correctionOptions[0].value)
  const [correctedValue, setCorrectedValue] = useState('')
  const [correctedInTime, setCorrectedInTime] = useState('')
  const [correctedOutTime, setCorrectedOutTime] = useState('')
  const [reason, setReason] = useState('')
  const attendanceDate = str(row.attendance_date)
  const displayAttendanceDate = attendanceDate.split('-').reverse().join('-')
  const withAttendanceDate = (time: string) => `${attendanceDate}T${time}`
  const canSubmit = (bothMissing
    ? correctedInTime.trim().length > 0 && correctedOutTime.trim().length > 0
    : correctedValue.trim().length > 0) && reason.trim().length > 0 && !isPending
  return (
    <Modal title={`Manual correction - ${str(row.employee_code)} ${formatDate(str(row.attendance_date))}`} onClose={onClose}>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSubmit) return
          onSubmit(bothMissing
            ? { correctedInTime: withAttendanceDate(correctedInTime), correctedOutTime: withAttendanceDate(correctedOutTime), reason: reason.trim() }
            : { correctionType, correctedValue: withAttendanceDate(correctedValue), reason: reason.trim() })
        }}
        className="space-y-3"
      >
        <p className="text-sm text-slate-600">Add a missing BAS punch or override a BAS-supplied punch. The source value is retained; a time and reason are always required.</p>
        <label className="block text-xs font-medium text-slate-600">Attendance date<input aria-label="Attendance date" readOnly value={displayAttendanceDate} className="mt-1 block w-full rounded-md border border-slate-200 bg-slate-50 px-2 py-1.5 text-sm text-slate-600" /></label>
        <p className="text-xs text-slate-500">The date is locked to this BAS row. Enter only the corrected time.</p>
        {bothMissing ? <>
          <p className="text-xs text-slate-500">Both BAS times are missing, so record IN and OUT together.</p>
          <label className="block text-xs font-medium text-slate-600">Corrected IN time<input type="time" value={correctedInTime} onChange={(e) => setCorrectedInTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
          <label className="block text-xs font-medium text-slate-600">Corrected OUT time<input type="time" value={correctedOutTime} onChange={(e) => setCorrectedOutTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
        </> : <>
          <label className="block text-xs font-medium text-slate-600">
            Correction type
            <select value={correctionType} onChange={(e) => setCorrectionType(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm">
              {correctionOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
          </label>
          <label className="block text-xs font-medium text-slate-600">Corrected {correctionType.endsWith('_IN') ? 'IN' : 'OUT'} time<input type="time" value={correctedValue} onChange={(e) => setCorrectedValue(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
        </>}
        <label className="block text-xs font-medium text-slate-600">
          Reason <span className="text-red-500">*</span>
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <div className="flex gap-2">
          <SecondaryButton type="button" onClick={onClose} className="flex-1 justify-center">Cancel</SecondaryButton>
          <PrimaryButton type="submit" disabled={!canSubmit} className="flex-1 justify-center">{isPending ? 'Saving...' : bothMissing ? 'Save both corrections' : 'Save correction'}</PrimaryButton>
        </div>
      </form>
    </Modal>
  )
}

/** Exclude-from-batch modal for one INCOMPLETE staged row: a mandatory reason, audited, never silent. */
function ExcludeModal({ row, onClose, onSubmit, isPending }: { row: Row; onClose: () => void; onSubmit: (reason: string) => void; isPending: boolean }) {
  const [reason, setReason] = useState('')
  const canSubmit = reason.trim().length > 0 && !isPending
  return (
    <Modal title={`Exclude from batch - ${str(row.employee_code)} ${str(row.attendance_date)}`} onClose={onClose}>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSubmit) return
          onSubmit(reason.trim())
        }}
        className="space-y-3"
      >
        <p className="text-sm text-slate-600">This row will not be applied at all - no punch, no pending classification. State why.</p>
        <label className="block text-xs font-medium text-slate-600">
          Reason <span className="text-red-500">*</span>
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <div className="flex gap-2">
          <SecondaryButton type="button" onClick={onClose} className="flex-1 justify-center">Cancel</SecondaryButton>
          <PrimaryButton type="submit" disabled={!canSubmit} className="flex-1 justify-center">{isPending ? 'Saving...' : 'Exclude row'}</PrimaryButton>
        </div>
      </form>
    </Modal>
  )
}

/** A common time is applied against every selected row's own date; it never moves attendance between dates. */
function BulkIncompleteModal({ count, mode, onClose, onSubmit, isPending }: { count: number; mode: 'PENDING' | 'CORRECTION'; onClose: () => void; onSubmit: (payload: { reason: string; correctedInTime?: string; correctedOutTime?: string }) => void; isPending: boolean }) {
  const [reason, setReason] = useState('')
  const [inTime, setInTime] = useState('')
  const [outTime, setOutTime] = useState('')
  const valid = reason.trim().length > 0 && (mode === 'PENDING' || inTime || outTime) && !isPending
  const action = mode === 'PENDING' ? 'Send to pending classification' : 'Apply bulk correction'
  return <Modal title={`${action} — ${count} selected row(s)`} onClose={onClose}>
    <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); if (valid) onSubmit({ reason: reason.trim(), correctedInTime: inTime || undefined, correctedOutTime: outTime || undefined }) }}>
      <p className="text-sm text-slate-600">{mode === 'PENDING' ? 'No attendance outcome will be inferred. Every selected employee-date will remain in the HR pending-classification queue.' : 'The selected time applies separately to each row’s own attendance date. Existing BAS values are never overwritten.'}</p>
      {mode === 'CORRECTION' && <div className="grid grid-cols-2 gap-3"><label className="block text-xs font-medium text-slate-600">Punch IN time<input type="time" value={inTime} onChange={(e) => setInTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label><label className="block text-xs font-medium text-slate-600">Punch OUT time<input type="time" value={outTime} onChange={(e) => setOutTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label></div>}
      <label className="block text-xs font-medium text-slate-600">Reason <span className="text-red-500">*</span><textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></label>
      <div className="flex gap-2"><SecondaryButton type="button" onClick={onClose} className="flex-1 justify-center">Cancel</SecondaryButton><PrimaryButton type="submit" disabled={!valid} className="flex-1 justify-center">{isPending ? 'Saving...' : action}</PrimaryButton></div>
    </form>
  </Modal>
}

/** Typed-confirmation rollback modal - same pattern the old prepare-reimport action used. */
function RollbackModal({ onClose, onSubmit, isPending }: { onClose: () => void; onSubmit: (reason: string) => void; isPending: boolean }) {
  const [reason, setReason] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const canSubmit = reason.trim().length > 0 && confirmation === 'ROLLBACK BAS APPLY' && !isPending
  return (
    <Modal title="Roll back this applied batch" onClose={onClose}>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSubmit) return
          onSubmit(reason.trim())
        }}
        className="space-y-3"
      >
        <p className="text-sm text-slate-600">Restores the prior active evidence and rejects the punches this batch applied, then recomputes affected days. Blocked for a finalised period.</p>
        <label className="block text-xs font-medium text-slate-600">
          Reason <span className="text-red-500">*</span>
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label className="block text-xs font-medium text-slate-600">
          Type <span className="font-mono">ROLLBACK BAS APPLY</span>
          <input value={confirmation} onChange={(e) => setConfirmation(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
        </label>
        <div className="flex gap-2">
          <SecondaryButton type="button" onClick={onClose} className="flex-1 justify-center">Cancel</SecondaryButton>
          <PrimaryButton type="submit" disabled={!canSubmit} className="flex-1 justify-center">{isPending ? 'Rolling back...' : 'Roll back'}</PrimaryButton>
        </div>
      </form>
    </Modal>
  )
}

type AcceptedUpload = { batchId: number; originalFilename: string; rowsRead: number }

const RESOLUTION_OPTIONS: { value: string; label: string; needsRemarks: boolean; needsManualTime: boolean }[] = [
  { value: 'MANUAL_PUNCH', label: 'Manual IN/OUT punch', needsRemarks: true, needsManualTime: true },
  { value: 'OFFICIAL_DUTY', label: 'Official duty (HR regularisation)', needsRemarks: true, needsManualTime: false },
  { value: 'CL', label: 'Casual Leave (existing approved application)', needsRemarks: false, needsManualTime: false },
  { value: 'EL', label: 'Earned Leave (existing approved application)', needsRemarks: false, needsManualTime: false },
  { value: 'COMMUTED', label: 'Commuted Leave (existing approved application)', needsRemarks: false, needsManualTime: false },
  { value: 'RH', label: 'Restricted Holiday (existing approved application)', needsRemarks: false, needsManualTime: false },
  { value: 'CONFIRMED_ABSENT', label: 'Confirmed absence', needsRemarks: true, needsManualTime: false },
]

const RESOLUTION_LABELS: Record<string, string> = Object.fromEntries(RESOLUTION_OPTIONS.map((o) => [o.value, o.label]))

function str(v: unknown): string {
  return v === null || v === undefined ? '--' : String(v)
}

/** Resolution modal for one PENDING_CLASSIFICATION bas_import_rows entry. */
function ResolveModal({
  row,
  onClose,
  onSubmit,
  isPending,
}: {
  row: Row
  onClose: () => void
  onSubmit: (payload: { resolutionType: string; manualInTime: string | null; manualOutTime: string | null; remarks: string | null; approvalReference?: string }) => void
  isPending: boolean
}) {
  const [resolutionType, setResolutionType] = useState('MANUAL_PUNCH')
  const [manualInTime, setManualInTime] = useState('')
  const [manualOutTime, setManualOutTime] = useState('')
  const [remarks, setRemarks] = useState('')
  const [approvalReference, setApprovalReference] = useState('')
  const option = RESOLUTION_OPTIONS.find((o) => o.value === resolutionType)!
  const remarksOk = !option.needsRemarks || remarks.trim().length > 0
  const manualOk = !option.needsManualTime || manualInTime.trim().length > 0 || manualOutTime.trim().length > 0
  const canSubmit = remarksOk && manualOk && !isPending

  return (
    <Modal title={`Resolve BAS date - ${str(row.employee_code)} ${str(row.attendance_date)}`} onClose={onClose}>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSubmit) return
          onSubmit({
            resolutionType,
            manualInTime: option.needsManualTime && manualInTime ? manualInTime : null,
            manualOutTime: option.needsManualTime && manualOutTime ? manualOutTime : null,
            remarks: remarks.trim() || null,
            ...(resolutionType === 'OFFICIAL_DUTY' && approvalReference.trim() ? { approvalReference: approvalReference.trim() } : {}),
          })
        }}
        className="space-y-3"
      >
        <p className="text-sm text-slate-600">
          Source: {str(row.original_filename)} (row {str(row.source_row_number)}) - {str(row.detail)}
        </p>
        <label className="block text-xs font-medium text-slate-600">
          Resolution
          <select value={resolutionType} onChange={(e) => setResolutionType(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
            {RESOLUTION_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </select>
        </label>
        {option.needsManualTime && (
          <div className="grid grid-cols-2 gap-3">
            <label className="text-xs text-slate-600">
              Manual IN time
              <input type="datetime-local" value={manualInTime} onChange={(e) => setManualInTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
            </label>
            <label className="text-xs text-slate-600">
              Manual OUT time
              <input type="datetime-local" value={manualOutTime} onChange={(e) => setManualOutTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
            </label>
          </div>
        )}
        {!option.needsManualTime && option.value !== 'CONFIRMED_ABSENT' && option.value !== 'OFFICIAL_DUTY' && (
          <p className="rounded-md bg-slate-50 p-2 text-xs text-slate-500">
            This resolves against an EXISTING approved record for this employee-date. If none exists yet, raise and approve it through its own workflow first, then resolve this row.
          </p>
        )}
        {resolutionType === 'OFFICIAL_DUTY' && <div className="space-y-2">
          <p className="rounded-md bg-slate-50 p-2 text-xs text-slate-500">Record full-day official duty verified by HR. Enter HR verification remarks. An approval/order reference may be added if available. This updates attendance without requiring a tour application.</p>
          <label className="block text-xs font-medium text-slate-600">Approval/order reference (optional)
            <input value={approvalReference} maxLength={200} onChange={e => setApprovalReference(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </label>
        </div>}
        <div>
          <label className="block text-xs font-medium text-slate-600">
            Remarks {option.needsRemarks && <span className="text-red-500">*</span>}
            <textarea value={remarks} maxLength={resolutionType === 'OFFICIAL_DUTY' ? 250 : 500} onChange={(e) => setRemarks(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </label>
          {option.needsRemarks && remarks.trim().length === 0 && <p className="mt-1 text-xs text-red-600">Remarks are required for this resolution.</p>}
        </div>
        <div className="flex gap-2">
          <SecondaryButton type="button" onClick={onClose} className="flex-1 justify-center">
            Cancel
          </SecondaryButton>
          <PrimaryButton type="submit" disabled={!canSubmit} className="flex-1 justify-center">
            {isPending ? 'Resolving...' : 'Resolve BAS date'}
          </PrimaryButton>
        </div>
      </form>
    </Modal>
  )
}

function BatchRow({
  batch,
  expandedId,
  setExpandedId,
  onViewPending,
  onReview,
}: {
  batch: Row
  expandedId: number | null
  setExpandedId: (id: number | null) => void
  onViewPending: (batch: Row) => void
  onReview: (id: number) => void
}) {
  const id = Number(batch.id)
  const expanded = expandedId === id
  const errorRows = useQuery({
    queryKey: ['bas-batch-errors', id],
    queryFn: async () => (await apiClient.get<Row[]>('/attendance/bas-log-import/rows', { params: { batchId: id, status: 'SKIPPED' } })).data,
    enabled: expanded,
  })
  return (
    <>
      <tr className="border-t border-slate-100">
        <td className="py-2">{str(batch.original_filename)}</td>
        <td>{formatDate(String(batch.imported_at ?? ''), 'dd-MM-yyyy')}</td>
        <td>{str(batch.importer)}</td>
        <td>{str(batch.status)}{batch.status === 'RUNNING' && ` (${str(batch.phase)})`}</td>
        <td>{str(batch.total_rows)}</td>
        <td>{str(batch.punches_imported)}</td>
        <td>{str(batch.pending_dates)}</td>
        <td>{str(batch.skipped_rows)}</td>
        <td>
          <div className="flex flex-col gap-1">
            <button type="button" className="text-left text-xs font-medium text-brand-forest hover:underline" onClick={() => setExpandedId(expanded ? null : id)}>
              {expanded ? 'Hide' : 'View'} skipped rows
            </button>
            {Number(batch.pending_dates ?? 0) > 0 && (
              <button type="button" className="text-left text-xs font-medium text-brand-forest hover:underline" onClick={() => onViewPending(batch)}>
                View pending dates
              </button>
            )}
          </div>
        </td>
        <td>{str(batch.workflow_status)}</td>
        <td>
          <button type="button" className="text-xs font-medium text-brand-forest hover:underline" onClick={() => onReview(id)}>
            Open
          </button>
        </td>
      </tr>
      {expanded && (
        <tr>
          <td colSpan={11} className="bg-slate-50 p-3">
            {errorRows.isLoading && <p className="text-xs text-slate-500">Loading...</p>}
            {errorRows.data && errorRows.data.length === 0 && <p className="text-xs text-slate-500">No skipped rows in this batch.</p>}
            {errorRows.data && errorRows.data.length > 0 && (
              <ul className="max-h-48 space-y-1 overflow-auto text-xs text-slate-600">
                {errorRows.data.map((r) => (
                  <li key={String(r.id)}>
                    Row {str(r.source_row_number)} ({str(r.paycode)}, {str(r.attendance_date)}): {str(r.detail)}
                  </li>
                ))}
              </ul>
            )}
          </td>
        </tr>
      )}
    </>
  )
}

/** Controlled intake for physical biometric-system logs while device integration is pending, its background-job progress, and pending-date resolution. */
export function BasLogImportPage() {
  const { show } = useToast()
  const { me } = useAuth()
  const permissions = me?.permissions ?? []
  const canPrepare = permissions.includes('BAS_IMPORT_PREPARE')
  const canApprove = permissions.includes('BAS_IMPORT_APPROVE')
  const queryClient = useQueryClient()
  const fileRef = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [activeBatchId, setActiveBatchId] = useState<number | null>(null)
  const [expandedBatchId, setExpandedBatchId] = useState<number | null>(null)

  const [paycode, setPaycode] = useState('')
  const [punchTime, setPunchTime] = useState('')
  const [punchType, setPunchType] = useState<'IN' | 'OUT'>('IN')
  const [manualRemarks, setManualRemarks] = useState('')

  // ---- Import Review & Reconciliation ----
  const [reviewBatchId, setReviewBatchId] = useState<number | null>(null)
  const [reviewStatus, setReviewStatus] = useState('')
  const [reviewDateFrom, setReviewDateFrom] = useState('')
  const [reviewDateTo, setReviewDateTo] = useState('')
  const [reviewLocation, setReviewLocation] = useState('')
  const [reviewDevice, setReviewDevice] = useState('')
  const [reviewSearch, setReviewSearch] = useState('')
  const [acknowledged, setAcknowledged] = useState(false)
  const [correctingRow, setCorrectingRow] = useState<Row | null>(null)
  const [excludingRow, setExcludingRow] = useState<Row | null>(null)
  const [selectedIncompleteRows, setSelectedIncompleteRows] = useState<number[]>([])
  const [bulkMode, setBulkMode] = useState<'PENDING' | 'CORRECTION' | null>(null)
  const [rollbackBatchId, setRollbackBatchId] = useState<number | null>(null)

  const reviewBatch = useQuery({
    queryKey: ['bas-review-batches'],
    queryFn: async () => (await apiClient.get<Row[]>('/attendance/bas-log-import/batches')).data,
  })
  // APPLIED stays selectable (it's how a rollback is reached); only truly terminal states drop out of the picker.
  const reviewableBatches = (reviewBatch.data ?? []).filter((b) => !['ROLLED_BACK', 'REJECTED', 'CANCELLED', 'FAILED'].includes(String(b.workflow_status)))
  const selectedBatch = (reviewBatch.data ?? []).find((b) => Number(b.id) === reviewBatchId) ?? null
  const canEditStagedRows = canPrepare && ['DRAFT', 'VALIDATED', 'UNDER_REVIEW'].includes(String(selectedBatch?.workflow_status))

  const reviewRows = useQuery({
    queryKey: ['bas-review-rows', reviewBatchId, reviewStatus, reviewDateFrom, reviewDateTo, reviewLocation, reviewDevice, reviewSearch],
    queryFn: async () =>
      (
        await apiClient.get<Row[]>(`/attendance/bas-log-import/batches/${reviewBatchId}/review`, {
          params: {
            status: reviewStatus || undefined,
            dateFrom: reviewDateFrom || undefined,
            dateTo: reviewDateTo || undefined,
            location: reviewLocation || undefined,
            deviceId: reviewDevice || undefined,
            search: reviewSearch || undefined,
          },
        })
      ).data,
    enabled: reviewBatchId !== null,
  })
  const reviewSummaryQuery = useQuery({
    queryKey: ['bas-review-summary', reviewBatchId],
    queryFn: async () => (await apiClient.get<Row>(`/attendance/bas-log-import/batches/${reviewBatchId}/review-summary`)).data,
    enabled: reviewBatchId !== null,
  })

  const invalidateReview = () => Promise.all([
    queryClient.invalidateQueries({ queryKey: ['bas-review-rows'] }),
    queryClient.invalidateQueries({ queryKey: ['bas-review-summary'] }),
    queryClient.invalidateQueries({ queryKey: ['bas-review-batches'] }),
  ])

  const revalidate = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/attendance/bas-log-import/batches/${id}/revalidate`),
    onSuccess: invalidateReview,
  })

  // Re-check staged rows against live evidence as soon as a batch is opened for review.
  useEffect(() => {
    if (reviewBatchId !== null && selectedBatch && ['DRAFT', 'VALIDATED', 'UNDER_REVIEW'].includes(String(selectedBatch.workflow_status))) {
      revalidate.mutate(reviewBatchId)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reviewBatchId])

  const addCorrection = useMutation({
    mutationFn: async (payload: { correctionType?: string; correctedValue?: string; correctedInTime?: string; correctedOutTime?: string; reason: string }) =>
      payload.correctedInTime && payload.correctedOutTime
        ? apiClient.post(`/attendance/bas-log-import/staged-rows/${correctingRow?.id}/both-missing-corrections`, payload)
        : apiClient.post(`/attendance/bas-log-import/staged-rows/${correctingRow?.id}/correction`, payload),
    onSuccess: () => {
      setCorrectingRow(null)
      invalidateReview()
      show({ tone: 'success', message: 'Manual correction added.' })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'The correction could not be saved.') }),
  })

  const setDisposition = useMutation({
    mutationFn: async (payload: { rowId: number; disposition: string; reason: string | null }) =>
      apiClient.post(`/attendance/bas-log-import/staged-rows/${payload.rowId}/disposition`, { disposition: payload.disposition, reason: payload.reason }),
    onSuccess: async (_response, payload) => {
      setExcludingRow(null)
      setAcknowledged(false)
      await invalidateReview()
      show({ tone: 'success', message: payload.disposition === 'UNDECIDED' ? 'Decision undone. Choose a new decision before submission.' : 'Row updated.' })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This row could not be updated.') }),
  })

  const bulkIncomplete = useMutation({
    mutationFn: async (payload: { mode: 'PENDING' | 'CORRECTION'; reason: string; correctedInTime?: string; correctedOutTime?: string }) => {
      if (payload.mode === 'PENDING') return apiClient.post('/attendance/bas-log-import/staged-rows/bulk-disposition', { rowIds: selectedIncompleteRows, disposition: 'PENDING_CLASSIFICATION', reason: payload.reason })
      return apiClient.post('/attendance/bas-log-import/staged-rows/bulk-correction', { rowIds: selectedIncompleteRows, correctedInTime: payload.correctedInTime ?? null, correctedOutTime: payload.correctedOutTime ?? null, reason: payload.reason })
    },
    onSuccess: async (response) => {
      const data = response.data as Row
      setBulkMode(null); setSelectedIncompleteRows([]); invalidateReview()
      show({ tone: Number(data.skipped ?? 0) > 0 ? 'info' : 'success', message: `${str(data.updated)} row(s) updated; ${str(data.skipped)} skipped. Review skipped rows before submission.` })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'The bulk action could not be completed.') }),
  })

  const submitBatch = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<Row>(`/attendance/bas-log-import/batches/${id}/submit`, { acknowledged })).data,
    onSuccess: () => {
      setAcknowledged(false)
      invalidateReview()
      show({ tone: 'success', message: 'Batch submitted for approval.' })
    },
    onError: (error) => {
      // A submit failure can be a database/deployment problem as well as a row-level
      // conflict.  Do not switch the reviewer to an empty replacement-candidate list
      // unless the server has actually returned individual candidate rows.
      show({ tone: 'error', message: describeApiError(error, 'This batch could not be submitted.') })
    },
  })

  const approveBatch = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/attendance/bas-log-import/batches/${id}/approve`),
    onSuccess: () => { invalidateReview(); show({ tone: 'success', message: 'Batch approved.' }) },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This batch could not be approved.') }),
  })

  const rejectBatch = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/attendance/bas-log-import/batches/${id}/reject`, { reason: window.prompt('Reason for rejecting this batch?') ?? '' }),
    onSuccess: () => { invalidateReview(); show({ tone: 'success', message: 'Batch rejected.' }) },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This batch could not be rejected.') }),
  })

  const cancelBatch = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/attendance/bas-log-import/batches/${id}/cancel`, {}),
    onSuccess: () => { invalidateReview(); show({ tone: 'success', message: 'Batch cancelled.' }) },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This batch could not be cancelled.') }),
  })

  const applyBatch = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/attendance/bas-log-import/batches/${id}/apply`),
    onSuccess: () => { invalidateReview(); show({ tone: 'success', message: 'Batch applied. Affected days are being recomputed.' }) },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This batch could not be applied.') }),
  })

  const rollbackBatch = useMutation({
    mutationFn: async (payload: { id: number; reason: string }) =>
      apiClient.post(`/attendance/bas-log-import/batches/${payload.id}/rollback`, { reason: payload.reason, confirmation: 'ROLLBACK BAS APPLY' }),
    onSuccess: () => {
      setRollbackBatchId(null)
      invalidateReview()
      show({ tone: 'success', message: 'Batch rolled back.' })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This batch could not be rolled back.') }),
  })

  const [search, setSearch] = useState('')
  const [dateFrom, setDateFrom] = useState('')
  const [dateTo, setDateTo] = useState('')
  const [pendingBatch, setPendingBatch] = useState<Row | null>(null)
  const [pendingStatus, setPendingStatus] = useState<'PENDING_CLASSIFICATION' | 'RESOLVED'>('PENDING_CLASSIFICATION')
  const [resolutionTypeFilter, setResolutionTypeFilter] = useState('')
  const [resolving, setResolving] = useState<Row | null>(null)

  const batches = useQuery({ queryKey: ['bas-batches'], queryFn: async () => (await apiClient.get<Row[]>('/attendance/bas-log-import/batches')).data, refetchInterval: activeBatchId ? 2000 : false })
  const progress = useQuery({
    queryKey: ['bas-progress', activeBatchId],
    queryFn: async () => (await apiClient.get<Row>(`/attendance/bas-log-import/batches/${activeBatchId}/progress`)).data,
    enabled: activeBatchId !== null,
    refetchInterval: (query) => (query.state.data && ['COMPLETED', 'FAILED'].includes(String(query.state.data.status)) ? false : 1500),
  })

  const pending = useQuery({
    queryKey: ['bas-rows', pendingStatus, pendingBatch?.id, search, dateFrom, dateTo, resolutionTypeFilter],
    queryFn: async () =>
      (
        await apiClient.get<Row[]>('/attendance/bas-log-import/rows', {
          params: {
            status: pendingStatus,
            batchId: pendingBatch?.id,
            search: search || undefined,
            dateFrom: dateFrom || undefined,
            dateTo: dateTo || undefined,
            resolutionType: pendingStatus === 'RESOLVED' && resolutionTypeFilter ? resolutionTypeFilter : undefined,
          },
        })
      ).data,
  })

  const upload = useMutation({
    mutationFn: async () => {
      if (!file) throw new Error('Select a BAS .xls or .xlsx file first.')
      const form = new FormData()
      form.append('file', file)
      return (await apiClient.post<AcceptedUpload>('/attendance/bas-log-import/upload', form)).data
    },
    onSuccess: (response) => {
      setActiveBatchId(response.batchId)
      setReviewBatchId(response.batchId)
      queryClient.invalidateQueries({ queryKey: ['bas-batches'] })
      queryClient.invalidateQueries({ queryKey: ['bas-review-batches'] })
      show({ tone: 'success', message: `Import queued (${response.rowsRead} row(s) read). Open it below once staging completes to review before applying.` })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'The BAS file could not be queued for import.') }),
  })

  const manual = useMutation({
    mutationFn: async () =>
      apiClient.post('/attendance/bas-log-import/manual-punch', {
        paycode,
        punchTime,
        punchType,
        remarks: manualRemarks || null,
      }),
    onSuccess: () => {
      setPaycode('')
      setPunchTime('')
      setManualRemarks('')
      show({ tone: 'success', message: 'Manual punch recorded.' })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'The manual punch could not be recorded.') }),
  })

  const resolve = useMutation({
    mutationFn: async (payload: { resolutionType: string; manualInTime: string | null; manualOutTime: string | null; remarks: string | null }) => {
      if (!resolving) throw new Error('No row selected')
      return apiClient.post(`/attendance/bas-log-import/pending/${resolving.id}/resolve`, payload)
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['bas-rows'] })
      setResolving(null)
      show({ tone: 'success', message: 'BAS date resolved.' })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'This BAS date could not be resolved.') }),
  })

  const progressData = progress.data
  const percent = progressData ? Number(progressData.percentComplete ?? 0) : 0
  const selectableIncompleteRows = (reviewRows.data ?? []).filter((row) => row.validation_status === 'INCOMPLETE' && !row.disposition && !row.has_approved_leave).map((row) => Number(row.id))
  const allDisplayedIncompleteSelected = selectableIncompleteRows.length > 0 && selectableIncompleteRows.every((id) => selectedIncompleteRows.includes(id))

  return (
    <div>
      <PageHeader title="BAS Log Import" description="Import physical biometric-system logs while device integration is pending. Paycode is matched only to active HRMS employees." />

      <Card className="mb-4">
        <h2 className="text-base font-semibold text-slate-800">1. Record a missing physical-device punch</h2>
        <p className="mt-1 text-xs text-slate-500">Use this only before importing the employee-day. Existing attendance evidence is protected from replacement.</p>
        <div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <label className="text-xs text-slate-600">
            Paycode
            <input value={paycode} onChange={(e) => setPaycode(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
          </label>
          <label className="text-xs text-slate-600">
            Punch date and time
            <input type="datetime-local" value={punchTime} onChange={(e) => setPunchTime(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
          </label>
          <label className="text-xs text-slate-600">
            Punch type
            <select value={punchType} onChange={(e) => setPunchType(e.target.value as 'IN' | 'OUT')} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm">
              <option value="IN">IN</option>
              <option value="OUT">OUT</option>
            </select>
          </label>
          <label className="text-xs text-slate-600">
            Remarks
            <input value={manualRemarks} onChange={(e) => setManualRemarks(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
          </label>
        </div>
        <PrimaryButton className="mt-4" onClick={() => manual.mutate()} disabled={!canPrepare || manual.isPending || !paycode.trim() || !punchTime}>
          {manual.isPending ? 'Recording...' : 'Record manual punch'}
        </PrimaryButton>
      </Card>

      <Card>
        <h2 className="text-base font-semibold text-slate-800">2. Import BAS spreadsheet</h2>
        <p className="mt-1 text-xs text-slate-500">
          Accepted layouts require <b>Paycode</b>, <b>Date</b>, and either <b>In Time / Out Time</b> or <b>Punch Time / Punch Type</b>. Unknown or inactive paycodes are never imported. Each
          employee-day is imported once only. Large files are processed in the background - track progress below.
        </p>
        <input
          ref={fileRef}
          type="file"
          aria-label="BAS workbook file"
          accept=".xls,.xlsx,application/vnd.ms-excel,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
          className="mt-4 block text-sm"
          onChange={(e) => setFile(e.target.files?.[0] ?? null)}
        />
        {file && <p className="mt-2 text-xs text-slate-600">Selected: {file.name}</p>}
        <div className="mt-4 flex gap-2">
          <PrimaryButton onClick={() => upload.mutate()} disabled={!canPrepare || upload.isPending || !file}>
            <UploadCloud size={16} />
            {upload.isPending ? 'Queuing...' : 'Import logs'}
          </PrimaryButton>
          <SecondaryButton
            onClick={() => {
              setFile(null)
              if (fileRef.current) fileRef.current.value = ''
            }}
          >
            Clear
          </SecondaryButton>
        </div>

        {progressData && (
          <div className="mt-5 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm" role="status">
            <p className="font-medium text-slate-800">
              Batch #{activeBatchId} - {str(progressData.status)}
              {progressData.status === 'RUNNING' && ` (${str(progressData.phase)})`}
            </p>
            <div className="mt-2 h-2 w-full overflow-hidden rounded-full bg-slate-200">
              <div className="h-2 rounded-full bg-brand-forest transition-all" style={{ width: `${percent}%` }} />
            </div>
            <p className="mt-1 text-xs text-slate-500">
              {str(progressData.processed_rows)} / {str(progressData.total_rows)} row(s) processed ({percent}%)
            </p>
            <div className="mt-3 grid gap-2 text-xs sm:grid-cols-3">
              <p>{str(progressData.punches_imported)} punch(es) imported</p>
              <p>{str(progressData.pending_dates)} employee-date(s) pending classification</p>
              <p>{str(progressData.skipped_rows)} row(s) skipped</p>
            </div>
            {progressData.status === 'FAILED' && <p className="mt-2 text-xs text-red-600">{str(progressData.error_message)}</p>}
            {progressData.status === 'COMPLETED' && <p className="mt-3 text-xs text-slate-500">Attendance days are recomputed automatically. Weekly offs and gazetted holidays remain calendar-controlled by HRMS.</p>}
          </div>
        )}
      </Card>

      <Card className="mt-4">
        <h2 className="text-base font-semibold text-slate-800">Official duty and leave</h2>
        <p className="mt-1 text-sm text-slate-600">
          Record approved official duty and CL, EL, Commuted Leave or RH through their existing HRMS workflows before resolving a BAS pending date against them. Those approved records are factored
          by daily attendance and are protected from BAS overwrite.
        </p>
      </Card>

      <div id="bas-review-reconciliation">
      <Card className="mt-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-base font-semibold text-slate-800">Import Review &amp; Reconciliation</h2>
          <select
            aria-label="Batch to review"
            value={reviewBatchId ?? ''}
            onChange={(e) => { setReviewBatchId(e.target.value ? Number(e.target.value) : null); setAcknowledged(false) }}
            className="rounded-md border border-slate-300 px-2 py-1.5 text-sm"
          >
            <option value="">Select a batch to review...</option>
            {reviewableBatches.map((b) => (
              <option key={String(b.id)} value={String(b.id)}>
                {str(b.original_filename)} - {str(b.workflow_status)}
              </option>
            ))}
          </select>
        </div>
        <p className="mt-1 text-xs text-slate-500">
          Nothing here is live: a batch never touches active attendance until it is approved and applied. A re-import is just an ordinary upload - rows that would replace existing evidence show
          as "Replacement candidate".
        </p>

        {reviewBatchId === null && <EmptyState message="Select a batch above (or click Open from Batch history below) to review it." />}

        {reviewBatchId !== null && selectedBatch && (
          <>
            <div className="mt-4 flex flex-wrap items-end gap-3">
              <input value={reviewSearch} onChange={(e) => setReviewSearch(e.target.value)} placeholder="Employee code / name" className="w-48 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
              <div><label className="mb-1 block text-xs font-medium text-slate-500">From</label><DatePicker value={reviewDateFrom} onChange={setReviewDateFrom} className="w-36" /></div>
              <div><label className="mb-1 block text-xs font-medium text-slate-500">To</label><DatePicker value={reviewDateTo} onChange={setReviewDateTo} min={reviewDateFrom || undefined} className="w-36" /></div>
              <input value={reviewLocation} onChange={(e) => setReviewLocation(e.target.value)} placeholder="Location" className="w-36 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
              <input value={reviewDevice} onChange={(e) => setReviewDevice(e.target.value)} placeholder="Device" className="w-28 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
              <select value={reviewStatus} onChange={(e) => setReviewStatus(e.target.value)} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm">
                <option value="">All statuses</option>
                {REVIEW_STATUS_OPTIONS.map((s) => <option key={s} value={s}>{REVIEW_STATUS_LABELS[s]}</option>)}
              </select>
              {canPrepare && (
                <SecondaryButton onClick={() => revalidate.mutate(reviewBatchId)} disabled={revalidate.isPending}>
                  {revalidate.isPending ? 'Refreshing...' : 'Refresh'}
                </SecondaryButton>
              )}
            </div>

            {reviewRows.isLoading && <p className="mt-3 text-xs text-slate-500">Loading...</p>}
            {reviewRows.isError && <ErrorState message="Could not load the staged rows for this batch." />}
            {reviewRows.data && reviewRows.data.length === 0 && <EmptyState message="No staged rows match these filters." />}
            {canEditStagedRows && selectableIncompleteRows.length > 0 && (
              <div className="mt-3 flex flex-wrap items-center gap-2 rounded-md border border-amber-200 bg-amber-50 p-3 text-xs">
                <label className="flex items-center gap-2 font-medium text-slate-700"><input type="checkbox" checked={allDisplayedIncompleteSelected} onChange={(e) => setSelectedIncompleteRows(e.target.checked ? selectableIncompleteRows : [])} /> Select all {selectableIncompleteRows.length} displayed undecided incomplete row(s)</label>
                {selectedIncompleteRows.length > 0 && <><span className="text-slate-600">{selectedIncompleteRows.length} selected</span><SecondaryButton onClick={() => setBulkMode('PENDING')}>Pending classification</SecondaryButton><SecondaryButton onClick={() => setBulkMode('CORRECTION')}>Add common IN / OUT correction</SecondaryButton></>}
              </div>
            )}
            {reviewRows.data && reviewRows.data.length > 0 && (
              <table className="mt-3 min-w-full text-left text-xs">
                <thead className="text-slate-400">
                  <tr>
                    <th>Select</th><th>Employee</th><th>Date</th><th>Location</th><th>Device</th>
                    <th>Current IN</th><th>Current OUT</th><th>Proposed IN</th><th>Proposed OUT</th><th>Leave</th><th>Status</th><th>Decision</th><th>Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {reviewRows.data.map((r) => (
                    <tr key={String(r.id)} className={r.validation_status === 'CONFLICT' ? 'bg-red-50' : (r.has_approved_leave || r.validation_status === 'SKIPPED_PROTECTED') ? 'bg-amber-50' : ''}>
                      <td>{canEditStagedRows && r.validation_status === 'INCOMPLETE' && !r.disposition && !r.has_approved_leave && <input aria-label={`Select BAS row ${r.id}`} type="checkbox" checked={selectedIncompleteRows.includes(Number(r.id))} onChange={(e) => setSelectedIncompleteRows((ids) => e.target.checked ? [...ids, Number(r.id)] : ids.filter((id) => id !== Number(r.id)))} />}</td>
                      <td className="py-2">{str(r.employee_code)}<div className="text-slate-400">{str(r.full_name)}</div></td>
                      <td>{formatDate(str(r.attendance_date))}</td>
                      <td>{str(r.location)}</td>
                      <td>{str(r.device_id)}</td>
                      <td>{fmtTime(r.current_in_time)}</td>
                      <td>{fmtTime(r.current_out_time)}</td>
                      <td>{fmtTime(r.proposed_in_time)}</td>
                      <td>{fmtTime(r.proposed_out_time)}</td>
                      <td>
                        {r.has_approved_leave ? <span className="font-medium text-amber-700">{str(r.leave_type_code)} — {str(r.leave_type_name)} ({str(r.leave_session)})</span> : '--'}
                      </td>
                      <td>
                        <span className={r.validation_status === 'CONFLICT' ? 'font-semibold text-red-700' : ''}>{REVIEW_STATUS_LABELS[String(r.validation_status)] ?? str(r.validation_status)}</span>
                        {r.diff_reason ? <div className="text-slate-400">{str(r.diff_reason)}</div> : null}
                      </td>
                      <td>{r.disposition ? str(r.disposition) : r.validation_status === 'INCOMPLETE' ? <span className="text-amber-600">Undecided</span> : '--'}</td>
                      <td>
                        {canEditStagedRows && r.validation_status === 'INCOMPLETE' && ['PENDING_CLASSIFICATION', 'EXCLUDED'].includes(String(r.disposition)) && (
                          <button
                            type="button"
                            className="text-left font-medium text-brand-forest hover:underline"
                            disabled={setDisposition.isPending || submitBatch.isPending}
                            onClick={() => setDisposition.mutate({ rowId: Number(r.id), disposition: 'UNDECIDED', reason: null })}
                          >
                            Undo decision
                          </button>
                        )}
                        {r.has_approved_leave ? <span className="text-amber-700">Protected by approved leave - automatically skipped</span> : r.validation_status === 'SKIPPED_PROTECTED' ? <span className="text-amber-700">Protected record - automatically skipped</span> : canEditStagedRows && !r.disposition && !['UNMATCHED', 'SKIPPED_NON_WORKING'].includes(String(r.validation_status)) && (
                          <div className="flex flex-col gap-1">
                            <button type="button" className="text-left font-medium text-brand-forest hover:underline" onClick={() => setCorrectingRow(r)}>
                              {r.validation_status === 'INCOMPLETE' ? 'Add correction' : 'Override BAS punch'}
                            </button>
                            {r.validation_status === 'INCOMPLETE' && <>
                              <button
                                type="button"
                                className="text-left font-medium text-brand-forest hover:underline"
                                onClick={() => setDisposition.mutate({ rowId: Number(r.id), disposition: 'PENDING_CLASSIFICATION', reason: null })}
                              >
                                Pending classification
                              </button>
                              <button type="button" className="text-left font-medium text-red-600 hover:underline" onClick={() => setExcludingRow(r)}>Exclude</button>
                            </>}
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {reviewSummaryQuery.data && (
              <div className="mt-5 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm">
                <p className="font-medium text-slate-800">Submission summary</p>
                <div className="mt-2 grid gap-2 text-xs sm:grid-cols-3">
                  <p>{str(reviewSummaryQuery.data.new_punches)} new punch(es)</p>
                  <p>{str(reviewSummaryQuery.data.replacement_candidates)} replacement candidate(s)</p>
                  <p>{str(reviewSummaryQuery.data.duplicates_ignored)} duplicate(s) ignored</p>
                  <p>{str(reviewSummaryQuery.data.unmatched_rows)} unmatched row(s)</p>
                  <p>{str(reviewSummaryQuery.data.manual_corrections)} manual correction(s)</p>
                  <p>{str(reviewSummaryQuery.data.affected_employees)} employee(s) / {str(reviewSummaryQuery.data.affected_days)} day(s) affected</p>
                </div>
                <p className="mt-3 text-xs text-slate-600">
                  Incomplete rows: {str(reviewSummaryQuery.data.incomplete_total)} total - {str(reviewSummaryQuery.data.incomplete_manual_correction)} corrected,{' '}
                  {str(reviewSummaryQuery.data.incomplete_pending_classification)} sent to pending classification, {str(reviewSummaryQuery.data.incomplete_excluded)} excluded,{' '}
                  <span className={Number(reviewSummaryQuery.data.incomplete_undecided ?? 0) > 0 ? 'font-semibold text-amber-700' : ''}>
                    {str(reviewSummaryQuery.data.incomplete_undecided)} still undecided
                  </span>
                  .
                </p>

                {canPrepare && ['DRAFT', 'VALIDATED', 'UNDER_REVIEW'].includes(String(selectedBatch.workflow_status)) && (
                  <div className="mt-4 border-t border-slate-200 pt-3">
                    <label className="flex items-center gap-2 text-xs text-slate-700">
                      <input type="checkbox" checked={acknowledged} onChange={(e) => setAcknowledged(e.target.checked)} />
                      I have reviewed the summary above and confirm its dispositions.
                    </label>
                    <PrimaryButton
                      className="mt-2"
                      disabled={!acknowledged || Number(reviewSummaryQuery.data.incomplete_undecided ?? 0) > 0 || submitBatch.isPending || revalidate.isPending || setDisposition.isPending}
                      onClick={() => submitBatch.mutate(reviewBatchId)}
                    >
                      {submitBatch.isPending ? 'Submitting...' : revalidate.isPending ? 'Refreshing review...' : 'Submit for approval'}
                    </PrimaryButton>
                  </div>
                )}
              </div>
            )}

            <div className="mt-4 flex flex-wrap gap-2">
              {canPrepare && ['DRAFT', 'VALIDATED', 'UNDER_REVIEW', 'SUBMITTED'].includes(String(selectedBatch.workflow_status)) && (
                <SecondaryButton onClick={() => cancelBatch.mutate(reviewBatchId)} disabled={cancelBatch.isPending}>Cancel batch</SecondaryButton>
              )}
              {canApprove && selectedBatch.workflow_status === 'SUBMITTED' && (
                <>
                  <PrimaryButton onClick={() => approveBatch.mutate(reviewBatchId)} disabled={approveBatch.isPending}>Approve</PrimaryButton>
                  <SecondaryButton onClick={() => rejectBatch.mutate(reviewBatchId)} disabled={rejectBatch.isPending}>Reject</SecondaryButton>
                </>
              )}
              {canApprove && selectedBatch.workflow_status === 'APPROVED' && (
                <PrimaryButton onClick={() => applyBatch.mutate(Number(selectedBatch.id))} disabled={applyBatch.isPending}>
                  {applyBatch.isPending ? 'Applying...' : 'Apply'}
                </PrimaryButton>
              )}
              {canApprove && selectedBatch.workflow_status === 'APPLIED' && (
                <SecondaryButton onClick={() => setRollbackBatchId(reviewBatchId)}>Roll back</SecondaryButton>
              )}
            </div>
          </>
        )}
      </Card>
      </div>

      {correctingRow && (
        <CorrectionModal row={correctingRow} onClose={() => setCorrectingRow(null)} isPending={addCorrection.isPending}
          onSubmit={(payload) => addCorrection.mutate(payload)} />
      )}
      {excludingRow && (
        <ExcludeModal row={excludingRow} onClose={() => setExcludingRow(null)} isPending={setDisposition.isPending}
          onSubmit={(reason) => setDisposition.mutate({ rowId: Number(excludingRow.id), disposition: 'EXCLUDED', reason })} />
      )}
      {bulkMode && (
        <BulkIncompleteModal count={selectedIncompleteRows.length} mode={bulkMode} onClose={() => setBulkMode(null)} isPending={bulkIncomplete.isPending}
          onSubmit={(payload) => bulkIncomplete.mutate({ mode: bulkMode, ...payload })} />
      )}
      {rollbackBatchId !== null && (
        <RollbackModal onClose={() => setRollbackBatchId(null)} isPending={rollbackBatch.isPending}
          onSubmit={(reason) => rollbackBatch.mutate({ id: rollbackBatchId, reason })} />
      )}

      <Card className="mt-4">
        <h2 className="text-base font-semibold text-slate-800">Batch history</h2>
        {batches.isLoading && <p className="mt-2 text-xs text-slate-500">Loading...</p>}
        {batches.isError && <ErrorState message="Could not load import batch history." />}
        {batches.data && batches.data.length === 0 && <EmptyState message="No BAS imports yet." />}
        {batches.data && batches.data.length > 0 && (
          <table className="mt-3 min-w-full text-left text-xs">
            <thead className="text-slate-400">
              <tr>
                <th>File</th>
                <th>Imported</th>
                <th>Importer</th>
                <th>Status</th>
                <th>Rows</th>
                <th>Imported</th>
                <th>Pending</th>
                <th>Skipped</th>
                <th>Errors</th>
                <th>Workflow</th>
                <th>Review</th>
              </tr>
            </thead>
            <tbody>
              {batches.data.map((b) => (
                <BatchRow
                  key={String(b.id)}
                  batch={b}
                  expandedId={expandedBatchId}
                  setExpandedId={setExpandedBatchId}
                  onViewPending={(batch) => {
                    setPendingStatus('PENDING_CLASSIFICATION')
                    setPendingBatch(batch)
                    requestAnimationFrame(() => document.getElementById('bas-pending-dates')?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
                  }}
                  onReview={(id) => {
                    setReviewBatchId(id)
                    requestAnimationFrame(() => document.getElementById('bas-review-reconciliation')?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
                  }}
                />
              ))}
            </tbody>
          </table>
        )}
      </Card>

      <div id="bas-pending-dates">
      <Card className="mt-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-base font-semibold text-slate-800">Pending BAS dates{pendingBatch ? ` — ${str(pendingBatch.original_filename)}` : ''}</h2>
          {pendingBatch && (
            <button type="button" className="text-xs font-medium text-brand-forest hover:underline" onClick={() => setPendingBatch(null)}>
              Show all batches
            </button>
          )}
        </div>
        <div className="mt-3 flex flex-wrap items-end gap-3">
          <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Paycode / employee code / name" className="w-56 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-500">From</label>
            <DatePicker value={dateFrom} onChange={setDateFrom} className="w-36" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-500">To</label>
            <DatePicker value={dateTo} onChange={setDateTo} min={dateFrom || undefined} className="w-36" />
          </div>
          <div className="flex gap-1">
            {(['PENDING_CLASSIFICATION', 'RESOLVED'] as const).map((s) => (
              <button
                key={s}
                type="button"
                onClick={() => setPendingStatus(s)}
                className={`rounded-md px-3 py-1.5 text-sm font-medium ${pendingStatus === s ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'}`}
              >
                {s === 'PENDING_CLASSIFICATION' ? 'Pending' : 'Resolved'}
              </button>
            ))}
          </div>
          {pendingStatus === 'RESOLVED' && (
            <select value={resolutionTypeFilter} onChange={(e) => setResolutionTypeFilter(e.target.value)} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm">
              <option value="">All resolution types</option>
              {RESOLUTION_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>
                  {o.label}
                </option>
              ))}
            </select>
          )}
        </div>

        {pending.isLoading && <p className="mt-3 text-xs text-slate-500">Loading...</p>}
        {pending.isError && <ErrorState message="Could not load the BAS date queue." />}
        {pending.data && pending.data.length === 0 && <EmptyState message={pendingStatus === 'PENDING_CLASSIFICATION' ? 'No BAS dates awaiting classification.' : 'No resolved BAS dates match these filters.'} />}
        {pending.data && pending.data.length > 0 && (
          <table className="mt-3 min-w-full text-left text-xs">
            <thead className="text-slate-400">
              <tr>
                <th>Employee</th>
                <th>Name</th>
                <th>Date</th>
                <th>File / Row</th>
                <th>Reason</th>
                {pendingStatus === 'RESOLVED' && <th>Resolution</th>}
                {pendingStatus === 'RESOLVED' && <th>Resolved by</th>}
                {pendingStatus === 'PENDING_CLASSIFICATION' && <th>Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {pending.data.map((r) => (
                <tr key={String(r.id)}>
                  <td className="py-2">{str(r.employee_code)}</td>
                  <td>{str(r.full_name)}</td>
                  <td>{str(r.attendance_date)}</td>
                  <td>
                    {str(r.original_filename)} / {str(r.source_row_number)}
                  </td>
                  <td>{str(r.detail)}</td>
                  {pendingStatus === 'RESOLVED' && (
                    <td>
                      {RESOLUTION_LABELS[String(r.resolution_type)] ?? str(r.resolution_type)}
                      {r.resolution_reference_id !== null && r.resolution_reference_id !== undefined && ` (ref #${str(r.resolution_reference_id)})`}
                      {r.resolution_remarks ? ` - ${str(r.resolution_remarks)}` : ''}
                    </td>
                  )}
                  {pendingStatus === 'RESOLVED' && (
                    <td>
                      {str(r.resolved_by)} {str(r.resolved_at)}
                    </td>
                  )}
                  {pendingStatus === 'PENDING_CLASSIFICATION' && (
                    <td>
                      <button type="button" className="font-medium text-brand-forest hover:underline" onClick={() => setResolving(r)}>
                        Resolve
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
      </div>

      {resolving && <ResolveModal row={resolving} onClose={() => setResolving(null)} onSubmit={(payload) => resolve.mutate(payload)} isPending={resolve.isPending} />}
    </div>
  )
}
