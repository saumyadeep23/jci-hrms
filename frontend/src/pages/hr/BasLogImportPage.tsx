import { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { UploadCloud } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Card, EmptyState, ErrorState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import { DatePicker } from '../../components/common/DatePicker'
import { useToast } from '../../components/common/ToastProvider'

type Row = Record<string, unknown>

type AcceptedUpload = { batchId: number; originalFilename: string; rowsRead: number }

const RESOLUTION_OPTIONS: { value: string; label: string; needsRemarks: boolean; needsManualTime: boolean }[] = [
  { value: 'MANUAL_PUNCH', label: 'Manual IN/OUT punch', needsRemarks: true, needsManualTime: true },
  { value: 'OFFICIAL_DUTY', label: 'Official duty (existing approved tour)', needsRemarks: false, needsManualTime: false },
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
  onSubmit: (payload: { resolutionType: string; manualInTime: string | null; manualOutTime: string | null; remarks: string | null }) => void
  isPending: boolean
}) {
  const [resolutionType, setResolutionType] = useState('MANUAL_PUNCH')
  const [manualInTime, setManualInTime] = useState('')
  const [manualOutTime, setManualOutTime] = useState('')
  const [remarks, setRemarks] = useState('')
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
        {!option.needsManualTime && option.value !== 'CONFIRMED_ABSENT' && (
          <p className="rounded-md bg-slate-50 p-2 text-xs text-slate-500">
            This resolves against an EXISTING approved record for this employee-date. If none exists yet, raise and approve it through its own workflow first, then resolve this row.
          </p>
        )}
        <div>
          <label className="block text-xs font-medium text-slate-600">
            Remarks {option.needsRemarks && <span className="text-red-500">*</span>}
            <textarea value={remarks} onChange={(e) => setRemarks(e.target.value)} rows={2} className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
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
}: {
  batch: Row
  expandedId: number | null
  setExpandedId: (id: number | null) => void
  onViewPending: (batch: Row) => void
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
      </tr>
      {expanded && (
        <tr>
          <td colSpan={9} className="bg-slate-50 p-3">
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
  const queryClient = useQueryClient()
  const fileRef = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [activeBatchId, setActiveBatchId] = useState<number | null>(null)
  const [expandedBatchId, setExpandedBatchId] = useState<number | null>(null)

  const [paycode, setPaycode] = useState('')
  const [punchTime, setPunchTime] = useState('')
  const [punchType, setPunchType] = useState<'IN' | 'OUT'>('IN')
  const [manualRemarks, setManualRemarks] = useState('')
  const [reimportFrom, setReimportFrom] = useState('')
  const [reimportTo, setReimportTo] = useState('')
  const [reimportConfirmation, setReimportConfirmation] = useState('')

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
      queryClient.invalidateQueries({ queryKey: ['bas-batches'] })
      show({ tone: 'success', message: `Import queued (${response.rowsRead} row(s) read). Tracking progress below.` })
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

  const prepareReimport = useMutation({
    mutationFn: async () => (await apiClient.post<{ punchesRemoved: number; employeeDatesAffected: number }>('/attendance/bas-log-import/prepare-reimport', {
      fromDate: reimportFrom, toDate: reimportTo, confirmation: reimportConfirmation,
    })).data,
    onSuccess: (result) => {
      setReimportConfirmation('')
      show({ tone: 'success', message: `${result.punchesRemoved} raw punch(es) superseded across ${result.employeeDatesAffected} employee-date(s). You may now upload the BAS workbook.` })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'The attendance period could not be prepared for BAS re-import.') }),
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

  return (
    <div>
      <PageHeader title="BAS Log Import" description="Import physical biometric-system logs while device integration is pending. Paycode is matched only to active HRMS employees." />

      <Card className="mb-4 border-amber-200 bg-amber-50/40">
        <h2 className="text-base font-semibold text-slate-800">Prepare attendance period for BAS re-import</h2>
        <p className="mt-1 text-xs text-slate-600">Supersedes all raw mobile, manual, and BAS punch evidence in the selected range while retaining it for audit. Finalised attendance is blocked. Approved leave, official duty, and regularisation remain protected.</p>
        <div className="mt-3 grid gap-3 sm:grid-cols-3">
          <label className="text-xs text-slate-600">From<input type="date" value={reimportFrom} onChange={(e) => setReimportFrom(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
          <label className="text-xs text-slate-600">To<input type="date" value={reimportTo} min={reimportFrom || undefined} onChange={(e) => setReimportTo(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
          <label className="text-xs text-slate-600">Type <span className="font-mono">PREPARE BAS REIMPORT</span><input value={reimportConfirmation} onChange={(e) => setReimportConfirmation(e.target.value)} className="mt-1 block w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
        </div>
        <PrimaryButton className="mt-3" onClick={() => prepareReimport.mutate()} disabled={prepareReimport.isPending || !reimportFrom || !reimportTo || reimportConfirmation !== 'PREPARE BAS REIMPORT'}>
          {prepareReimport.isPending ? 'Preparing...' : 'Prepare for BAS re-import'}
        </PrimaryButton>
      </Card>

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
        <PrimaryButton className="mt-4" onClick={() => manual.mutate()} disabled={manual.isPending || !paycode.trim() || !punchTime}>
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
          <PrimaryButton onClick={() => upload.mutate()} disabled={upload.isPending || !file}>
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
