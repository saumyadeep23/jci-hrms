import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { Modal } from '../../components/common/Modal'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { formatDate } from '../../lib/date'
import type { LeaveEncashmentResponse, LeaveFinancialRevisionResponse, SupplementaryDisbursementResponse } from '../../types/api'

interface PayrollRunView { id: number; cycleYear: number; cycleMonth: number; startDate: string; endDate: string; status: string }

const inr = (v: number) => `₹${Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
const NON_ACTIVE = new Set(['RETIRED', 'RESIGNED', 'DECEASED', 'TERMINATED', 'INACTIVE'])
const TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = {
  CALCULATED: 'warning', VERIFIED: 'warning', DISBURSEMENT_PENDING: 'warning', DISBURSED: 'success', REJECTED: 'danger', REVERSED: 'neutral',
  PENDING_AUTHORIZATION: 'warning', AUTHORIZED: 'warning', PAID: 'success', FAILED: 'danger', CANCELLED: 'neutral',
}
const SOURCE_LABEL: Record<string, string> = {
  IN_SERVICE_EL_ENCASHMENT: 'In-service EL encashment', TERMINAL_LEAVE_ENCASHMENT: 'Terminal leave settlement',
  IN_SERVICE_EL_ENCASHMENT_ARREAR: 'In-service EL encashment arrear', TERMINAL_LEAVE_SETTLEMENT: 'Terminal leave settlement', TERMINAL_LEAVE_ARREAR: 'Terminal leave arrear',
}

type Tab = 'arrears' | 'payroll' | 'supplementary'

function ReasonDialog({ title, label, confirmLabel, onSubmit, onClose, pending, error }: {
  title: string; label: string; confirmLabel: string; onSubmit: (reason: string) => void; onClose: () => void; pending: boolean; error: unknown
}) {
  const [reason, setReason] = useState('')
  return (
    <Modal title={title} onClose={onClose}>
      <div className="space-y-3">
        <label className="block text-xs font-medium text-slate-600">{label} <span className="text-rose-600">*</span></label>
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={3} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        {error != null && <ErrorState message={describeApiError(error, 'The action could not be completed.')} />}
        <div className="flex justify-end gap-2"><SecondaryButton onClick={onClose}>Cancel</SecondaryButton><PrimaryButton onClick={() => onSubmit(reason.trim())} disabled={!reason.trim() || pending}>{confirmLabel}</PrimaryButton></div>
      </div>
    </Modal>
  )
}

function ArrearsTab() {
  const queryClient = useQueryClient()
  const [status, setStatus] = useState('')
  const list = useQuery({
    queryKey: ['leave-arrears', status],
    queryFn: async () => (await apiClient.get<LeaveFinancialRevisionResponse[]>('/v1/admin/leave/financial-revisions', { params: { status: status || undefined } })).data,
  })
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['leave-arrears'] })
  const [form, setForm] = useState({ sourceType: 'IN_SERVICE_EL_ENCASHMENT', sourceId: '', arrearType: 'DA_REVISION', revisionRef: '', revisionEffectiveDate: '', remarks: '' })
  const calculate = useMutation({
    mutationFn: async () => (await apiClient.post<LeaveFinancialRevisionResponse>('/v1/admin/leave/financial-revisions', { ...form, sourceId: Number(form.sourceId), remarks: form.remarks || null })).data,
    onSuccess: () => { refresh(); setForm({ ...form, sourceId: '', revisionRef: '', revisionEffectiveDate: '', remarks: '' }) },
  })
  const act = useMutation({
    mutationFn: async (a: { id: number; op: 'verify' | 'approve'; payeeDetailsVerified?: boolean }) =>
      (await apiClient.patch<LeaveFinancialRevisionResponse>(`/v1/admin/leave/financial-revisions/${a.id}/${a.op}`, a.op === 'verify' ? { payeeDetailsVerified: !!a.payeeDetailsVerified } : undefined)).data,
    onSuccess: refresh,
  })
  const [rejecting, setRejecting] = useState<LeaveFinancialRevisionResponse | null>(null)
  const reject = useMutation({
    mutationFn: async (a: { id: number; reason: string }) => (await apiClient.patch(`/v1/admin/leave/financial-revisions/${a.id}/reject`, { reason: a.reason })).data,
    onSuccess: () => { refresh(); setRejecting(null) },
  })
  const [payeeChecked, setPayeeChecked] = useState<Record<number, boolean>>({})

  return (
    <>
      <Card className="mb-4">
        <h2 className="text-sm font-semibold text-slate-700">Calculate a retrospective pay arrear</h2>
        <p className="mb-3 text-xs text-slate-500">
          An arrear is a financial consequence of an already approved encashment. It uses the original frozen leave days and NEVER debits Earned/Half-Pay Leave again. Calculation, verification and approval
          need three different people.
        </p>
        <form className="grid gap-2 sm:grid-cols-3" onSubmit={(e) => { e.preventDefault(); calculate.mutate() }}>
          <select aria-label="Source" value={form.sourceType} onChange={(e) => setForm({ ...form, sourceType: e.target.value })} className="rounded border border-slate-300 px-2 py-1.5 text-sm">
            <option value="IN_SERVICE_EL_ENCASHMENT">In-service EL encashment (ELE-id)</option><option value="TERMINAL_LEAVE_ENCASHMENT">Terminal leave settlement (TSE-id)</option>
          </select>
          <input aria-label="Source id" required inputMode="numeric" value={form.sourceId} onChange={(e) => setForm({ ...form, sourceId: e.target.value })} placeholder="Source id" className="rounded border border-slate-300 px-2 py-1.5 text-sm" />
          <select aria-label="Arrear type" value={form.arrearType} onChange={(e) => setForm({ ...form, arrearType: e.target.value })} className="rounded border border-slate-300 px-2 py-1.5 text-sm">
            <option value="DA_REVISION">DA revision</option><option value="PAY_REVISION">Pay revision</option><option value="CORRECTION">Correction</option>
          </select>
          <input aria-label="Order / revision reference" required value={form.revisionRef} onChange={(e) => setForm({ ...form, revisionRef: e.target.value })} placeholder="Order / revision reference" className="rounded border border-slate-300 px-2 py-1.5 text-sm" />
          <input aria-label="Revision effective date" required type="date" value={form.revisionEffectiveDate} onChange={(e) => setForm({ ...form, revisionEffectiveDate: e.target.value })} className="rounded border border-slate-300 px-2 py-1.5 text-sm" />
          <input aria-label="Remarks" value={form.remarks} onChange={(e) => setForm({ ...form, remarks: e.target.value })} placeholder="Remarks (optional)" className="rounded border border-slate-300 px-2 py-1.5 text-sm" />
          <div className="sm:col-span-3 flex justify-end"><PrimaryButton type="submit" disabled={calculate.isPending}>Calculate arrear</PrimaryButton></div>
        </form>
        {calculate.isError && <ErrorState message={describeApiError(calculate.error, 'Could not calculate the arrear.')} />}
      </Card>

      <div className="mb-3 flex items-center gap-2 text-xs">
        <select aria-label="Status filter" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded border border-slate-300 px-2 py-1.5">
          <option value="">All statuses</option>{['CALCULATED', 'VERIFIED', 'DISBURSEMENT_PENDING', 'DISBURSED', 'REJECTED'].map((s) => <option key={s} value={s}>{s.replace(/_/g, ' ')}</option>)}
        </select>
      </div>
      {list.isLoading && <LoadingState />}
      {list.isError && <ErrorState message={describeApiError(list.error, 'Could not load arrears.')} />}
      {list.data && list.data.length === 0 && <EmptyState message="No arrears match." />}
      <div className="space-y-3">
        {(list.data ?? []).map((r) => {
          const nonActive = NON_ACTIVE.has(r.payeeEmploymentStatus) || r.sourceType === 'TERMINAL_LEAVE_ENCASHMENT'
          return (
            <Card key={r.id}>
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="text-sm">
                  <p className="font-medium text-slate-800">#{r.id} · {r.payeeName} <span className="font-normal text-slate-500">({r.payeeEmploymentStatus.replace(/_/g, ' ').toLowerCase()})</span></p>
                  <p className="text-xs text-slate-500">{SOURCE_LABEL[r.sourceType]} #{r.sourceId} · {r.arrearType.replace(/_/g, ' ')} · {r.revisionRef}</p>
                  <p className="mt-1 text-xs text-slate-600">Original {inr(r.originalEntitlement)} + prior arrears {inr(r.priorArrears)} → revised cumulative {inr(r.revisedCumulativeEntitlement)} = <b>arrear {inr(r.arrearAmount)}</b></p>
                  {(r.status === 'DISBURSEMENT_PENDING' || r.status === 'DISBURSED') && <p className="mt-1 text-xs text-slate-500">Paid via {nonActive ? 'Supplementary Disbursement (separated payee)' : 'Payroll (active employee)'}.</p>}
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <Badge tone={TONE[r.status] ?? 'neutral'}>{r.status.replace(/_/g, ' ')}</Badge>
                  {r.status === 'CALCULATED' && (
                    <>
                      {nonActive && <label className="flex items-center gap-1 text-xs text-slate-600"><input type="checkbox" checked={!!payeeChecked[r.id]} onChange={(e) => setPayeeChecked({ ...payeeChecked, [r.id]: e.target.checked })} />Payee details verified</label>}
                      <PrimaryButton onClick={() => act.mutate({ id: r.id, op: 'verify', payeeDetailsVerified: !!payeeChecked[r.id] })} disabled={act.isPending || (nonActive && !payeeChecked[r.id])}>Verify</PrimaryButton>
                    </>
                  )}
                  {r.status === 'VERIFIED' && <PrimaryButton onClick={() => act.mutate({ id: r.id, op: 'approve' })} disabled={act.isPending}>Approve</PrimaryButton>}
                  {(r.status === 'CALCULATED' || r.status === 'VERIFIED') && <SecondaryButton onClick={() => setRejecting(r)}>Reject</SecondaryButton>}
                </div>
              </div>
            </Card>
          )
        })}
      </div>
      {act.isError && <ErrorState message={describeApiError(act.error, 'The action could not be completed (maker, verifier and approver must be different people).')} />}
      {rejecting && <ReasonDialog title={`Reject arrear #${rejecting.id}`} label="Reason" confirmLabel="Reject" onClose={() => setRejecting(null)} onSubmit={(reason) => reject.mutate({ id: rejecting.id, reason })} pending={reject.isPending} error={reject.error} />}
    </>
  )
}


/**
 * The pay period shown for a payroll cycle is exactly what the backend Payroll run reports (its startDate/endDate - JCI's 26th of the previous month to the
 * 25th of the current month). It is never derived from the calendar month here; when no run row is available only the cycle number is shown.
 */
export function payrollPeriodLabel(run: Pick<PayrollRunView, 'startDate' | 'endDate'> | undefined, year: number | null | undefined, month: number | null | undefined): string {
  if (year == null || month == null) return 'not yet queued for a payroll run'
  return run ? `payroll cycle ${String(month).padStart(2, '0')}/${year} (pay & attendance period ${formatDate(run.startDate)} to ${formatDate(run.endDate)})` : `payroll cycle ${String(month).padStart(2, '0')}/${year}`
}

/** Leave payments of ACTIVE employees that travel through salary Payroll (original in-service EL encashment and its DA / pay-revision arrears). Read-only. */
function PayrollTab() {
  const encashments = useQuery({
    queryKey: ['leave-payroll-encashments'],
    queryFn: async () => (await apiClient.get<LeaveEncashmentResponse[]>('/v1/admin/leave/encashment')).data,
  })
  const arrears = useQuery({
    queryKey: ['leave-arrears', ''],
    queryFn: async () => (await apiClient.get<LeaveFinancialRevisionResponse[]>('/v1/admin/leave/financial-revisions')).data,
  })
  const runs = useQuery({
    queryKey: ['payroll-runs-for-leave'],
    retry: false,
    queryFn: async () => (await apiClient.get<{ content: PayrollRunView[] } | PayrollRunView[]>('/payroll/runs', { params: { size: 100 } })).data,
  })
  const runList = Array.isArray(runs.data) ? runs.data : runs.data?.content ?? []
  const runFor = (y?: number | null, m?: number | null) => runList.find((r) => r.cycleYear === y && r.cycleMonth === m)
  const paid = (encashments.data ?? []).filter((e) => e.financeApprovalStatus === 'APPROVED' && e.payrollEligible)
  const activeArrears = (arrears.data ?? []).filter((r) => r.sourceType === 'IN_SERVICE_EL_ENCASHMENT' && !NON_ACTIVE.has(r.payeeEmploymentStatus) && (r.status === 'DISBURSEMENT_PENDING' || r.status === 'DISBURSED'))

  return (
    <>
      <Card className="mb-4 text-xs text-slate-600">
        Active employees are paid through <b>salary Payroll</b>: Payroll consumes the approved financial event and never recalculates leave. Separated / retired payees are not listed here - see Supplementary Disbursement.
      </Card>
      {(encashments.isLoading || arrears.isLoading) && <LoadingState />}
      {(encashments.isError || arrears.isError) && <ErrorState message={describeApiError(encashments.error ?? arrears.error, 'Could not load Payroll leave payments.')} />}
      <h2 className="mb-2 text-sm font-semibold text-slate-700">Original in-service EL encashment</h2>
      {encashments.data && paid.length === 0 && <EmptyState message="No sanctioned encashments are routed through Payroll." />}
      <div className="mb-6 space-y-2">
        {paid.map((e) => (
          <Card key={e.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
            <div>
              <p className="font-medium text-slate-800">ELE-{e.id} · {e.employeeCode} · {e.elDaysClaimed} days · {inr(e.grossAmount ?? 0)}</p>
              <p className="text-xs text-slate-500">{payrollPeriodLabel(runFor(e.payrollCycleYear, e.payrollCycleMonth), e.payrollCycleYear, e.payrollCycleMonth)}</p>
            </div>
            <Badge tone={e.payrollProcessed ? 'success' : 'warning'}>{e.payrollProcessed ? 'PAID IN PAYROLL' : e.payrollCycleYear ? 'QUEUED IN PAYROLL' : 'AWAITING PAYROLL'}</Badge>
          </Card>
        ))}
      </div>
      <h2 className="mb-2 text-sm font-semibold text-slate-700">Arrears (DA revision / pay revision) of active employees</h2>
      {arrears.data && activeArrears.length === 0 && <EmptyState message="No approved arrears are routed through Payroll." />}
      <div className="space-y-2">
        {activeArrears.map((r) => (
          <Card key={r.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
            <div>
              <p className="font-medium text-slate-800">Arrear #{r.id} · {r.payeeName} · {r.arrearType.replace(/_/g, ' ')} · {inr(r.arrearAmount)}</p>
              <p className="text-xs text-slate-500">On ELE-{r.sourceId} · {r.revisionRef} · financial only - no leave debit · assigned to a payroll run when Payroll is next computed</p>
            </div>
            <Badge tone={r.status === 'DISBURSED' ? 'success' : 'warning'}>{r.status === 'DISBURSED' ? 'PAID IN PAYROLL' : 'PENDING PAYROLL'}</Badge>
          </Card>
        ))}
      </div>
    </>
  )
}

function SupplementaryTab() {
  const queryClient = useQueryClient()
  const { hasPermission } = useAuth()
  const canPrepare = hasPermission('DISBURSEMENT_PREPARE'), canAuthorize = hasPermission('DISBURSEMENT_AUTHORIZE'), canReverse = hasPermission('DISBURSEMENT_REVERSE')
  const [status, setStatus] = useState('')
  const list = useQuery({
    queryKey: ['supplementary-disbursements', status],
    queryFn: async () => (await apiClient.get<SupplementaryDisbursementResponse[]>('/v1/admin/supplementary-disbursements', { params: { status: status || undefined } })).data,
  })
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['supplementary-disbursements'] })
  const simple = useMutation({
    mutationFn: async (a: { id: number; op: 'verify-payee' | 'authorize' }) => (await apiClient.patch<SupplementaryDisbursementResponse>(`/v1/admin/supplementary-disbursements/${a.id}/${a.op}`)).data,
    onSuccess: refresh,
  })
  const [paying, setPaying] = useState<SupplementaryDisbursementResponse | null>(null)
  const [payRef, setPayRef] = useState(''), [payDate, setPayDate] = useState('')
  const pay = useMutation({
    mutationFn: async () => (await apiClient.patch(`/v1/admin/supplementary-disbursements/${paying!.id}/pay`, { paymentReference: payRef.trim(), paymentDate: payDate })).data,
    onSuccess: () => { refresh(); setPaying(null); setPayRef(''); setPayDate('') },
  })
  const [reasonFor, setReasonFor] = useState<{ d: SupplementaryDisbursementResponse; op: 'fail' | 'reverse' } | null>(null)
  const reasoned = useMutation({
    mutationFn: async (a: { id: number; op: 'fail' | 'reverse'; reason: string }) => (await apiClient.patch(`/v1/admin/supplementary-disbursements/${a.id}/${a.op}`, { reason: a.reason })).data,
    onSuccess: () => { refresh(); setReasonFor(null) },
  })

  return (
    <>
      <Card className="mb-4 text-xs text-slate-600">
        Supplementary Disbursement pays approved leave liabilities of <b>separated / retired payees</b> and every terminal leave settlement. It does not reactivate the employee, reopen the leave account,
        create any EL/HPL debit or run through monthly salary payroll. The preparer and the authorizer must be different people; payee bank details must be verified before authorization.
      </Card>
      <div className="mb-3 flex items-center gap-2 text-xs">
        <select aria-label="Status filter" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded border border-slate-300 px-2 py-1.5">
          <option value="">All statuses</option>{['PENDING_AUTHORIZATION', 'AUTHORIZED', 'PAID', 'FAILED', 'REVERSED'].map((s) => <option key={s} value={s}>{s.replace(/_/g, ' ')}</option>)}
        </select>
      </div>
      {list.isLoading && <LoadingState />}
      {list.isError && <ErrorState message={describeApiError(list.error, 'Could not load supplementary disbursements.')} />}
      {list.data && list.data.length === 0 && <EmptyState message="No supplementary disbursements." />}
      <div className="space-y-3">
        {(list.data ?? []).map((d) => (
          <Card key={d.id}>
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="text-sm">
                <p className="font-medium text-slate-800">#{d.id} · {d.payeeName} <span className="font-normal text-slate-500">({d.employmentStatusSnapshot.replace(/_/g, ' ').toLowerCase()})</span></p>
                <p className="text-xs text-slate-500">{SOURCE_LABEL[d.sourceType] ?? d.sourceType} · {d.sourceReference ?? `#${d.sourceId}`}</p>
                <p className="mt-1 text-sm font-semibold">{inr(d.amount)}</p>
                <p className="text-xs text-slate-500">
                  Payee details {d.payeeVerified ? 'verified' : 'NOT verified'}
                  {d.paymentReference ? ` · paid ref ${d.paymentReference}` : ''}{d.attempts > 0 ? ` · ${d.attempts} attempt(s)` : ''}
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone={TONE[d.status] ?? 'neutral'}>{d.status.replace(/_/g, ' ')}</Badge>
                {d.status === 'PENDING_AUTHORIZATION' && !d.payeeVerified && canPrepare && <SecondaryButton onClick={() => simple.mutate({ id: d.id, op: 'verify-payee' })} disabled={simple.isPending}>Verify payee</SecondaryButton>}
                {(d.status === 'PENDING_AUTHORIZATION' || d.status === 'FAILED') && canAuthorize && <PrimaryButton onClick={() => simple.mutate({ id: d.id, op: 'authorize' })} disabled={simple.isPending || !d.payeeVerified}>{d.status === 'FAILED' ? 'Re-authorize' : 'Authorize'}</PrimaryButton>}
                {d.status === 'AUTHORIZED' && canAuthorize && (<><PrimaryButton onClick={() => setPaying(d)}>Record payment</PrimaryButton><SecondaryButton onClick={() => setReasonFor({ d, op: 'fail' })}>Mark failed</SecondaryButton></>)}
                {(d.status === 'PENDING_AUTHORIZATION' || d.status === 'AUTHORIZED' || d.status === 'FAILED') && canReverse && <SecondaryButton onClick={() => setReasonFor({ d, op: 'reverse' })}>Reverse</SecondaryButton>}
              </div>
            </div>
          </Card>
        ))}
      </div>
      {simple.isError && <ErrorState message={describeApiError(simple.error, 'The action could not be completed (the preparer cannot authorize their own disbursement).')} />}
      {paying && (
        <Modal title={`Record payment - disbursement #${paying.id}`} onClose={() => setPaying(null)}>
          <div className="space-y-3">
            <p className="text-sm text-slate-600">{paying.payeeName} · {inr(paying.amount)}</p>
            <input aria-label="Payment reference" value={payRef} onChange={(e) => setPayRef(e.target.value)} placeholder="Payment reference (UTR / cheque no.)" className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            <input aria-label="Payment date" type="date" value={payDate} onChange={(e) => setPayDate(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            {pay.isError && <ErrorState message={describeApiError(pay.error, 'Could not record the payment.')} />}
            <div className="flex justify-end gap-2"><SecondaryButton onClick={() => setPaying(null)}>Cancel</SecondaryButton><PrimaryButton onClick={() => pay.mutate()} disabled={!payRef.trim() || !payDate || pay.isPending}>Record payment</PrimaryButton></div>
          </div>
        </Modal>
      )}
      {reasonFor && (
        <ReasonDialog title={`${reasonFor.op === 'fail' ? 'Mark failed' : 'Reverse'} - disbursement #${reasonFor.d.id}`} label={reasonFor.op === 'fail' ? 'Failure reason' : 'Correction reference / reason'}
          confirmLabel={reasonFor.op === 'fail' ? 'Mark failed' : 'Reverse'} onClose={() => setReasonFor(null)}
          onSubmit={(reason) => reasoned.mutate({ id: reasonFor.d.id, op: reasonFor.op, reason })} pending={reasoned.isPending} error={reasoned.error} />
      )}
    </>
  )
}

/** Leave financial processing: retrospective pay arrears on approved encashments, and the Supplementary Disbursement route for separated payees / terminal leave. */
export function LeaveFinancialProcessingPage() {
  const { hasRole, hasPermission } = useAuth()
  const showArrears = hasRole('FINANCE_ADMIN')
  const showSupp = hasPermission('DISBURSEMENT_PREPARE', 'DISBURSEMENT_AUTHORIZE', 'DISBURSEMENT_REVERSE')
  const [tab, setTab] = useState<Tab>(showArrears ? 'arrears' : 'supplementary')
  return (
    <div>
      <PageHeader title="Leave Financial Processing" description="Retrospective pay arrears on approved encashments, and supplementary disbursement for separated payees and terminal leave settlements" />
      <div className="mb-4 flex gap-2">
        {showArrears && <button type="button" onClick={() => setTab('arrears')} className={`rounded-full px-3 py-1.5 text-xs font-medium ${tab === 'arrears' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Arrears</button>}
        {showArrears && <button type="button" onClick={() => setTab('payroll')} className={`rounded-full px-3 py-1.5 text-xs font-medium ${tab === 'payroll' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Payroll Leave Payments</button>}
        {showSupp && <button type="button" onClick={() => setTab('supplementary')} className={`rounded-full px-3 py-1.5 text-xs font-medium ${tab === 'supplementary' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Supplementary Disbursement</button>}
      </div>
      {tab === 'arrears' && showArrears && <ArrearsTab />}
      {tab === 'payroll' && showArrears && <PayrollTab />}
      {tab === 'supplementary' && showSupp && <SupplementaryTab />}
    </div>
  )
}
