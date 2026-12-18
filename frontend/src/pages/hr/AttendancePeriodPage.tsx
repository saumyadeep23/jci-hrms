import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { useAuth } from '../../auth/AuthContext'
import { AttendanceApprovalAuditModal } from '../../components/attendance/AttendanceApprovalAuditModal'
import type { AttendancePeriodAssessment, AttendancePeriodCorrection, AttendancePeriodStatus, AttendancePeriodTotals } from '../../types/api'

const KEY = 'attendance-period'
type FinalisationProgress = {
  id: string; state: 'RUNNING' | 'COMPLETED' | 'FAILED'; stage: string
  completedDays: number; totalDays: number; startedAt: string; lastProgressAt: string
  result: AttendancePeriodStatus | null; error: string | null
}

/** Business wording for the stable exception codes the engine reports (the code itself stays visible for support). */
export const EXCEPTION_LABEL: Record<string, string> = {
  MISSED_PUNCH: 'Missed punch - IN without OUT (or the reverse). Needs a regularization decision.',
  REGULARIZATION_PENDING: 'A regularization request is waiting for its decision.',
  LEAVE_PENDING_APPROVAL: 'A leave application is waiting for sanction.',
  BAS_PENDING_CLASSIFICATION: 'A BAS employee-date has no device punch and needs HR classification.',
  LEAVE_OVERLAP: 'Two sanctioned leaves cover the same day.',
  LEAVE_TOUR_CONFLICT: 'A sanctioned leave and a sanctioned tour cover the same day.',
  PUNCH_ON_FULL_DAY_LEAVE: 'Attendance was punched on a full-day sanctioned leave.',
  LEAVE_PAY_TREATMENT_UNCONFIRMED: 'The pay treatment of the sanctioned leave is not confirmed by the leave policy.',
  DAY_NOT_EVALUATED: 'The day could not be evaluated.',
  DAY_NOT_CLOSED: 'The day is still open.',
  SEPARATION_DATE_UNKNOWN: 'The employee is recorded as separated but no release order fixes the last day of service.',
}

const STATUS_TONE: Record<string, 'success' | 'warning' | 'danger' | 'neutral'> = { ADJUSTMENT_REQUIRED: 'warning', PAYROLL_CORRECTION_REQUIRED: 'danger', RESOLVED_BY_REFINALISATION: 'success', NO_LONGER_REQUIRED: 'neutral' }

/**
 * Payroll attendance period (26th of the previous month .. 25th) finalisation workbench. Every button maps to a permission the backend enforces (prepare / finalise / reopen request /
 * reopen decision); the page only hides what the caller could not do - it is never the authority. No internal ids are shown - employees appear by code.
 */
export function AttendancePeriodPage() {
  const queryClient = useQueryClient()
  const { hasPermission } = useAuth()
  const [searchParams] = useSearchParams()
  const today = new Date()
  // A caller (e.g. the Payroll Readiness checklist) may deep-link a specific cycle via ?year=&month=;
  // otherwise this defaults to the most recent payroll month whose 25th has passed.
  const [year, setYear] = useState(Number(searchParams.get('year')) || (today.getMonth() === 0 ? today.getFullYear() - 1 : today.getFullYear()))
  const [month, setMonth] = useState(Number(searchParams.get('month')) || (today.getMonth() === 0 ? 12 : today.getMonth()))
  const [assessment, setAssessment] = useState<AttendancePeriodAssessment | null>(null)
  const [resultMessage, setResultMessage] = useState<string | null>(null)
  const [checkJobId, setCheckJobId] = useState<string | null>(null)
  const [finaliseJobId, setFinaliseJobId] = useState<string | null>(null)
  const [clock, setClock] = useState(Date.now())
  const [reason, setReason] = useState('')
  const [remarks, setRemarks] = useState('')
  const [auditSelection, setAuditSelection] = useState<{ employeeCode: string; date: string; type: 'LEAVE' | 'REGULARIZATION' } | null>(null)
  const base = `/attendance/periods/${year}/${month}`

  const status = useQuery({ queryKey: [KEY, 'status', year, month], queryFn: async () => (await apiClient.get<AttendancePeriodStatus>(base)).data })
  const finalised = status.data?.finalised === true
  const totals = useQuery({ queryKey: [KEY, 'totals', year, month], enabled: finalised, queryFn: async () => (await apiClient.get<AttendancePeriodTotals[]>(`${base}/totals`)).data })
  const corrections = useQuery({ queryKey: [KEY, 'corrections', year, month], enabled: finalised, queryFn: async () => (await apiClient.get<AttendancePeriodCorrection[]>(`${base}/corrections`)).data })
  const refresh = () => queryClient.invalidateQueries({ queryKey: [KEY] })

  const applyAssessment = (a: AttendancePeriodAssessment) => {
      setAssessment(a)
      setResultMessage(a.ready
        ? `Check complete: all ${a.days} attendance days are resolved. This period is ready to finalise.`
        : `Check complete: ${a.exceptions.length} unresolved attendance item(s) must be resolved before finalisation.`)
      refresh()
  }
  const prepare = useMutation({ mutationFn: async () => (await apiClient.post<{ jobId: string }>(`${base}/prepare-jobs`)).data, onSuccess: (job) => setCheckJobId(job.jobId) })
  const progress = useQuery({
    queryKey: [KEY, 'prepare-job', checkJobId], enabled: checkJobId !== null,
    queryFn: async () => (await apiClient.get<{ state: string; completedDays: number; totalDays: number; completedPercent: number; pendingPercent: number; stage: string; assessment: AttendancePeriodAssessment | null; error: string | null }>(`/attendance/periods/prepare-jobs/${checkJobId}`)).data,
    refetchInterval: (q) => q.state.data?.state === 'RUNNING' ? 750 : false,
  })
  useEffect(() => {
    if (progress.data?.state === 'COMPLETED' && progress.data.assessment && checkJobId) {
      applyAssessment(progress.data.assessment)
      setCheckJobId(null)
    }
    if (progress.data?.state === 'FAILED' && checkJobId) {
      setResultMessage(progress.data.error ?? 'The attendance check could not be completed.')
      setCheckJobId(null)
    }
  }, [progress.data, checkJobId])
  const currentFinalisation = useQuery({
    queryKey: [KEY, 'current-finalisation', year, month], enabled: hasPermission('ATTENDANCE_PERIOD_FINALISE'),
    queryFn: async () => (await apiClient.get<FinalisationProgress | null>(`${base}/finalise-jobs/current`)).data || null,
    refetchInterval: 5000,
  })
  useEffect(() => {
    if (currentFinalisation.data?.state === 'RUNNING') setFinaliseJobId(currentFinalisation.data.id)
  }, [currentFinalisation.data])
  const finalise = useMutation({
    mutationFn: async () => (await apiClient.post<FinalisationProgress>(`${base}/finalise-jobs`)).data,
    onMutate: () => setResultMessage(null),
    onSuccess: (job) => {
      queryClient.setQueryData([KEY, 'finalise-job', year, month, job.id], job)
      setFinaliseJobId(job.id)
    },
    onError: () => { void currentFinalisation.refetch(); void status.refetch() },
  })
  const finalisation = useQuery({
    queryKey: [KEY, 'finalise-job', year, month, finaliseJobId], enabled: finaliseJobId !== null,
    queryFn: async () => (await apiClient.get<FinalisationProgress>(`${base}/finalise-jobs/${finaliseJobId}`)).data,
    refetchInterval: (q) => q.state.data?.state === 'COMPLETED' || q.state.data?.state === 'FAILED' ? false : 1000,
  })
  useEffect(() => {
    const job = finalisation.data
    if (!finaliseJobId || !job || job.state === 'RUNNING') return
    setFinaliseJobId(null)
    setAssessment(null)
    queryClient.setQueryData([KEY, 'current-finalisation', year, month], null)
    if (job.state === 'COMPLETED' && job.result?.finalised) {
      queryClient.setQueryData([KEY, 'status', year, month], job.result)
      setResultMessage(`Attendance period finalised successfully (version ${job.result.version}). Payroll can now use this attendance snapshot.`)
    } else {
      setResultMessage(job.error ?? 'Finalisation was not confirmed. Check the period status before trying again.')
    }
    refresh()
  }, [finalisation.data, finaliseJobId])
  const finalisationRunning = finalise.isPending || finaliseJobId !== null
  const operationBusy = finalisationRunning || prepare.isPending || checkJobId !== null
  useEffect(() => {
    if (!finalisationRunning) return
    const timer = window.setInterval(() => setClock(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [finalisationRunning])
  const finalisationJob = finalisation.data ?? currentFinalisation.data
  const elapsedSeconds = finalisationJob ? Math.max(0, Math.floor((clock - Date.parse(finalisationJob.startedAt)) / 1000)) : 0
  const progressAge = finalisationJob ? Math.max(0, Math.floor((clock - Date.parse(finalisationJob.lastProgressAt)) / 1000)) : 0
  const reEvaluateException = useMutation({
    mutationFn: async (exception: AttendancePeriodAssessment['exceptions'][number]) =>
      (await apiClient.post<AttendancePeriodAssessment>(`${base}/exceptions/re-evaluate`, {
        employeeCode: exception.employeeCode,
        attendanceDate: exception.date,
      })).data,
    onSuccess: (next) => {
      applyAssessment(next)
      setResultMessage(next.ready
        ? 'The selected day was re-evaluated and the period is now ready to finalise.'
        : `The selected day was re-evaluated. ${next.exceptions.length} item(s) still need their governed resolution.`)
    },
  })
  const requestReopen = useMutation({ mutationFn: async () => (await apiClient.post(`${base}/reopen-requests`, { reason })).data, onSuccess: () => { setReason(''); refresh() } })
  const decide = useMutation({
    mutationFn: async (approve: boolean) => (await apiClient.post(`/attendance/periods/reopen-requests/${status.data?.pendingReopenRequestId}/decision`, { approve, remarks: remarks || null })).data,
    onSuccess: () => { setRemarks(''); refresh() },
  })

  const canPrepare = hasPermission('ATTENDANCE_PERIOD_PREPARE')
  const canFinalise = hasPermission('ATTENDANCE_PERIOD_FINALISE')
  const canRequest = hasPermission('ATTENDANCE_PERIOD_REOPEN_REQUEST')
  const canDecide = hasPermission('ATTENDANCE_PERIOD_REOPEN_APPROVE')
  const isReadyToFinalise = assessment?.ready === true
  const error = prepare.error ?? progress.error ?? finalise.error ?? reEvaluateException.error ?? requestReopen.error ?? decide.error

  const exceptionAction = (exception: AttendancePeriodAssessment['exceptions'][number]) => {
    const query = new URLSearchParams({ employee: exception.employeeCode, date: exception.date }).toString()
    if (exception.code === 'DAY_NOT_EVALUATED' || exception.code === 'DAY_NOT_CLOSED') {
      return canPrepare
        ? <SecondaryButton onClick={() => reEvaluateException.mutate(exception)} disabled={reEvaluateException.isPending}>Re-evaluate day</SecondaryButton>
        : <span className="text-slate-500">Attendance preparation permission is required.</span>
    }
    if (exception.code === 'BAS_PENDING_CLASSIFICATION') return <a className="font-medium text-brand-forest underline" href={`/attendance/bas-log-import?${query}`}>Open BAS classification</a>
    if (exception.code === 'MISSED_PUNCH' || exception.code === 'REGULARIZATION_PENDING') return <button type="button" className="font-medium text-brand-forest underline" onClick={() => setAuditSelection({ employeeCode: exception.employeeCode, date: exception.date, type: 'REGULARIZATION' })}>Open regularization</button>
    if (exception.code === 'LEAVE_PENDING_APPROVAL') return <button type="button" className="font-medium text-brand-forest underline" onClick={() => setAuditSelection({ employeeCode: exception.employeeCode, date: exception.date, type: 'LEAVE' })}>Open leave approvals</button>
    return <span className="text-slate-500">Review the source record and run the check again.</span>
  }

  return (
    <div>
      <PageHeader title="Payroll Attendance Period" description="Finalise the 26th-to-25th attendance period. Payroll reads only the finalised snapshot; a later change becomes a correction requirement." />
      {auditSelection && <AttendanceApprovalAuditModal year={year} month={month} {...auditSelection} onClose={() => setAuditSelection(null)} />}

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <label className="text-xs text-slate-600">Payroll year
            <input type="number" disabled={operationBusy} className="mt-1 block w-24 rounded-md border border-slate-300 px-2 py-1 text-sm" value={year} onChange={(e) => { setYear(Number(e.target.value)); setAssessment(null); setResultMessage(null) }} aria-label="Payroll year" />
          </label>
          <label className="text-xs text-slate-600">Payroll month
            <select disabled={operationBusy} className="mt-1 block rounded-md border border-slate-300 px-2 py-1 text-sm" value={month} onChange={(e) => { setMonth(Number(e.target.value)); setAssessment(null); setResultMessage(null) }} aria-label="Payroll month">
              {Array.from({ length: 12 }, (_, i) => i + 1).map((m) => <option key={m} value={m}>{m}</option>)}
            </select>
          </label>
          {status.data && <p className="text-sm text-slate-700" data-testid="period-range">Attendance period: <b>{formatDate(status.data.period.start)}</b> to <b>{formatDate(status.data.period.end)}</b> ({Math.round((new Date(status.data.period.end).getTime() - new Date(status.data.period.start).getTime()) / 86_400_000) + 1} days)</p>}
        </div>
      </Card>

      {status.isPending && <LoadingState />}
      {status.isError && <ErrorState message={describeApiError(status.error, 'The period status could not be loaded.')} />}
      {error && <div className="mb-3"><ErrorState message={describeApiError(error, 'The action could not be completed.')} /></div>}
      {resultMessage && !finalisationRunning && <div className={`mb-3 rounded-lg border px-4 py-3 text-sm ${isReadyToFinalise || finalised ? 'border-emerald-200 bg-emerald-50 text-emerald-800' : 'border-amber-200 bg-amber-50 text-amber-800'}`} role="status">{resultMessage}</div>}

      {status.data && (
        <Card className="mb-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2 text-sm" data-testid="period-status">
              {finalised ? <Badge tone="success">Finalised v{status.data.version}</Badge> : finalisationRunning ? <Badge tone="neutral">Finalisation in progress</Badge> : <Badge tone="warning">Not finalised</Badge>}
              {status.data.payrollConsumed && <Badge tone="danger">Consumed by Payroll</Badge>}
              {status.data.openCorrections > 0 && <Badge tone="warning">{status.data.openCorrections} open correction(s)</Badge>}
              {status.data.supersededVersions > 0 && <span className="text-xs text-slate-500">{status.data.supersededVersions} earlier version(s) retained</span>}
            </div>
            <div className="flex gap-2">
              {canPrepare && !finalised && <SecondaryButton onClick={() => prepare.mutate()} disabled={operationBusy}>{checkJobId ? 'Checking…' : 'Re-evaluate and check'}</SecondaryButton>}
              {canFinalise && !finalised && <PrimaryButton onClick={() => finalise.mutate()} disabled={operationBusy || !isReadyToFinalise || currentFinalisation.isPending} title={isReadyToFinalise ? 'Finalise the checked attendance period' : 'Run a clean Re-evaluate and check before finalising'}>{finalisationRunning ? 'Finalising…' : 'Finalise period'}</PrimaryButton>}
            </div>
          </div>
          {!finalised && <p className="mt-2 text-xs text-slate-500">First run "Re-evaluate and check". Finalisation becomes available only when that check reports no unresolved days. Days after an employee&apos;s last day of service are not counted as absence.</p>}
          {finalisationRunning && (
            <div className="mt-3 rounded-md border border-blue-200 bg-blue-50 px-4 py-3 text-sm text-blue-900" role="status" aria-live="polite">
              <p className="flex items-center gap-2 font-semibold"><Loader2 className="animate-spin" size={18} />Finalisation in progress</p>
              <p className="mt-2">{finalisationJob?.stage ?? 'Starting finalisation'}</p>
              {finalisationJob && finalisationJob.totalDays > 0 && <>
                <p className="mt-1">Attendance recheck: {finalisationJob.completedDays.toLocaleString()} / {finalisationJob.totalDays.toLocaleString()} employee-days ({Math.floor(finalisationJob.completedDays * 100 / finalisationJob.totalDays)}%).</p>
                <div role="progressbar" aria-label="Attendance recheck" aria-valuemin={0} aria-valuemax={finalisationJob.totalDays} aria-valuenow={finalisationJob.completedDays} className="mt-2 h-2 overflow-hidden rounded bg-blue-100"><div className="h-full bg-blue-600 transition-all" style={{ width: `${finalisationJob.completedDays * 100 / finalisationJob.totalDays}%` }} /></div>
              </>}
              <p className="mt-2 text-xs">Elapsed: {Math.floor(elapsedSeconds / 60)}m {elapsedSeconds % 60}s. Last progress: {progressAge}s ago.</p>
              <p className="mt-1 text-xs">The final check repeats attendance evaluation before saving. A 100% recheck is followed by snapshot saving and commit; completion will be confirmed here automatically.</p>
              {finalisation.isError ? <p className="mt-2 font-medium text-amber-800">Unable to retrieve progress. The operation may still be running. Retrying status checks automatically; do not submit again.</p>
                : progressAge >= 60 && <p className="mt-2 font-medium text-amber-800">No new progress has been reported for over a minute. The operation may be processing a slow step or waiting for a database lock; completion is not yet confirmed.</p>}
            </div>
          )}
          {checkJobId && status.data && (
            <div className="mt-3 flex items-start gap-3 rounded-md border border-blue-200 bg-blue-50 px-3 py-3 text-sm text-blue-900" role="status" aria-live="polite">
              <Loader2 className="mt-0.5 shrink-0 animate-spin" size={18} />
              <div>
                <p className="font-medium">Checking attendance for {formatDate(status.data.period.start)} to {formatDate(status.data.period.end)}…</p>
                <p className="mt-1 text-xs text-blue-800">{progress.data ? `${progress.data.stage}: ${progress.data.completedDays} of ${progress.data.totalDays} employee-days checked (${progress.data.completedPercent}% complete, ${progress.data.pendingPercent}% pending).` : 'Starting the measured attendance check…'} Results will appear here automatically—please do not refresh the page.</p>
                <div className="mt-2 h-2 overflow-hidden rounded bg-blue-100"><div className="h-full bg-blue-600 transition-all" style={{ width: `${progress.data?.completedPercent ?? 0}%` }} /></div>
              </div>
            </div>
          )}
        </Card>
      )}

      {assessment && !finalisationRunning && (
        <Card className="mb-4">
          <h2 className="mb-2 text-sm font-semibold text-slate-800">{assessment.ready ? 'Ready to finalise' : `${assessment.exceptions.length} unresolved item(s)`} <span className="font-normal text-slate-400">· {assessment.employees} employees · {assessment.days} days</span></h2>
          {assessment.exceptions.length === 0 ? <p className="text-sm text-emerald-700">Every day is resolved.</p> : (<>
            <p className="mb-3 text-xs text-slate-600">Resolve each item through its governed workflow. This desk never creates a punch, leave, absence, or regularization decision directly; it can safely re-evaluate a day after the underlying record or calendar is corrected.</p>
            <table className="min-w-full text-left text-xs" data-testid="exceptions">
              <thead className="text-slate-400"><tr><th className="py-1 font-medium">Employee</th><th className="font-medium">Date</th><th className="font-medium">What is unresolved</th><th className="font-medium">Resolution</th></tr></thead>
              <tbody className="divide-y divide-slate-100">{assessment.exceptions.map((x, i) => (
                <tr key={i}><td className="py-1.5">{x.employeeCode}</td><td>{formatDate(x.date)}</td><td>{EXCEPTION_LABEL[x.code] ?? x.code} <span className="text-slate-400">({x.code})</span></td><td className="py-1.5">{exceptionAction(x)}</td></tr>
              ))}</tbody>
            </table>
          </>)}
        </Card>
      )}

      {finalised && (
        <>
          <Card className="mb-4">
            <h2 className="mb-2 text-sm font-semibold text-slate-800">Snapshot totals</h2>
            {totals.isPending ? <LoadingState /> : totals.isError ? <ErrorState message={describeApiError(totals.error, 'The totals could not be loaded.')} /> : totals.data.length === 0 ? <EmptyState message="No employees in this snapshot." /> : (
              <table className="min-w-full text-left text-xs" data-testid="totals">
                <thead className="text-slate-400"><tr><th className="py-1 font-medium">Employee</th><th className="font-medium">Payable</th><th className="font-medium">Authorised paid absence</th><th className="font-medium">Half pay</th><th className="font-medium">Unpaid (LWP)</th></tr></thead>
                <tbody className="divide-y divide-slate-100">{totals.data.map((t) => (
                  <tr key={t.employeeCode}><td className="py-1.5">{t.employeeCode}</td><td className="tabular-nums">{t.payableDays}</td><td className="tabular-nums">{t.paidAbsenceDays}</td><td className="tabular-nums">{t.halfPayDays}</td><td className="tabular-nums">{t.unpaidDays}</td></tr>
                ))}</tbody>
              </table>
            )}
          </Card>

          <Card className="mb-4">
            <h2 className="mb-2 text-sm font-semibold text-slate-800">Corrections after finalisation</h2>
            {corrections.isPending ? <LoadingState /> : corrections.isError ? <ErrorState message={describeApiError(corrections.error, 'The corrections could not be loaded.')} /> : corrections.data.length === 0 ? <p className="text-xs text-slate-500">None. A late punch, regularization, cancelled or converted leave would appear here as one requirement per day.</p> : (
              <table className="min-w-full text-left text-xs" data-testid="corrections">
                <thead className="text-slate-400"><tr><th className="py-1 font-medium">Employee</th><th className="font-medium">Date</th><th className="font-medium">Cause</th><th className="font-medium">Frozen (payable / unpaid / half)</th><th className="font-medium">Now</th><th className="font-medium">Status</th></tr></thead>
                <tbody className="divide-y divide-slate-100">{corrections.data.map((c, i) => (
                  <tr key={i}><td className="py-1.5">{c.employeeCode}</td><td>{formatDate(c.attendanceDate)}</td><td>{c.reasons}</td>
                    <td className="tabular-nums">{c.snapshotPayable} / {c.snapshotUnpaid} / {c.snapshotHalfPay}</td>
                    <td className="tabular-nums">{c.currentPayable == null ? 'unresolved' : `${c.currentPayable} / ${c.currentUnpaid} / ${c.currentHalfPay}`}</td>
                    <td><Badge tone={STATUS_TONE[c.status] ?? 'neutral'}>{c.status.replace(/_/g, ' ').toLowerCase()}</Badge></td></tr>
                ))}</tbody>
              </table>
            )}
          </Card>

          {!status.data?.payrollConsumed && (
            <Card>
              <h2 className="mb-2 text-sm font-semibold text-slate-800">Reopen</h2>
              {status.data?.reopenPending ? (
                canDecide ? (
                  <div className="space-y-2">
                    <p className="text-xs text-slate-600">A reopen request is waiting. The person who requested it cannot decide it.</p>
                    <input className="w-full rounded-md border border-slate-300 px-2 py-1 text-sm" placeholder="Remarks (optional)" value={remarks} onChange={(e) => setRemarks(e.target.value)} aria-label="Decision remarks" />
                    <div className="flex gap-2"><PrimaryButton onClick={() => decide.mutate(true)} disabled={decide.isPending}>Approve reopen</PrimaryButton><SecondaryButton onClick={() => decide.mutate(false)} disabled={decide.isPending}>Reject</SecondaryButton></div>
                  </div>
                ) : <p className="text-xs text-slate-600">A reopen request is waiting for a checker&apos;s decision.</p>
              ) : canRequest ? (
                <div className="space-y-2">
                  <p className="text-xs text-slate-600">Reopening supersedes this snapshot (it is kept) and unfreezes the period until it is finalised again. Only possible before Payroll has consumed it.</p>
                  <textarea className="w-full rounded-md border border-slate-300 px-2 py-1 text-sm" rows={2} placeholder="Reason (at least 10 characters)" value={reason} onChange={(e) => setReason(e.target.value)} aria-label="Reopen reason" />
                  <SecondaryButton onClick={() => requestReopen.mutate()} disabled={requestReopen.isPending || reason.trim().length < 10}>Request reopen</SecondaryButton>
                </div>
              ) : <p className="text-xs text-slate-500">You do not have permission to request a reopen.</p>}
            </Card>
          )}
          {status.data?.payrollConsumed && <p className="text-xs text-slate-500">Payroll has consumed this snapshot: it cannot be reopened. Later changes appear above as payroll correction requirements.</p>}
        </>
      )}
    </div>
  )
}
