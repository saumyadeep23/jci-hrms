import { useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { MONTHLY_STATUS_LABEL } from '../../lib/lateCondonation'
import { LATE_PENALTY_ENDPOINT, LATE_PENALTY_KEY, MIN_REASON, PERM_REVERSE, STATUS_LABEL, STATUS_TONE, reversalRoute, signed } from '../../lib/latePenalty'
import type { LatePenaltyRow } from '../../types/api'
import { Modal } from '../common/Modal'
import { Badge, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'

type Action = { kind: 'request' | 'approve' | 'reject' | 'reverse'; row: LatePenaltyRow }

const COPY: Record<Action['kind'], { title: string; label: string; confirm: string; warning: string }> = {
  request: { title: 'Request condonation', label: 'Reason for condonation', confirm: 'Submit request', warning: 'Your reporting / forwarding authority will decide this request. The automatic deduction stays until it is approved.' },
  approve: { title: 'Approve condonation', label: 'Approval remarks', confirm: 'Approve and reverse penalty', warning: 'Approving posts ONE linked +0.5 reversal entry. The original deduction is never edited or deleted.' },
  reject: { title: 'Reject condonation', label: 'Reason for rejection', confirm: 'Reject request', warning: 'The automatic deduction remains in force. No ledger entry is posted.' },
  reverse: { title: 'Administrative reversal', label: 'Reason for administrative correction', confirm: 'Post administrative reversal', warning: 'This posts ONE immutable +0.5 reversal linked to the original deduction and is recorded against your name. It cannot be undone or repeated.' },
}

/** Confirmation dialog: a reason is mandatory, the confirm button is disabled while the request is in flight and a ref guard swallows a second click made before React re-renders. */
function ConfirmDialog({ action, onClose }: { action: Action; onClose: () => void }) {
  const queryClient = useQueryClient()
  const [reason, setReason] = useState('')
  const inFlight = useRef(false)
  const { row, kind } = action
  const copy = COPY[kind]
  const run = useMutation({
    mutationFn: async () => {
      const text = reason.trim()
      if (kind === 'request') return (await apiClient.post(`${LATE_PENALTY_ENDPOINT}/condonation-requests`, { employeeId: row.employeeId, attendanceDate: row.attendanceDate, reason: text })).data
      if (kind === 'reverse') return (await apiClient.post(`${LATE_PENALTY_ENDPOINT}/${row.penaltyLedgerEntryId}/administrative-correction`, { reason: text })).data
      return (await apiClient.patch(`${LATE_PENALTY_ENDPOINT}/condonation-requests/${row.requestId}/decision`, { approve: kind === 'approve', remarks: text })).data
    },
    onSuccess: async () => { await queryClient.invalidateQueries({ queryKey: [LATE_PENALTY_KEY] }); onClose() },
    onSettled: () => { inFlight.current = false },
  })
  const valid = reason.trim().length >= MIN_REASON
  const submit = () => {
    if (!valid || inFlight.current || run.isPending) return
    inFlight.current = true
    run.mutate()
  }
  return (
    <Modal title={copy.title} onClose={onClose}>
      <div className="space-y-3">
        <p className="text-sm text-slate-700">
          {row.employeeName} ({row.employeeCode}) - late attendance on {formatDate(row.attendanceDate)} - penalty {signed(-row.penaltyDays)} {row.leaveTypeCode} (ledger #{row.penaltyLedgerEntryId})
        </p>
        <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">{copy.warning}</p>
        <label htmlFor="late-penalty-reason" className="block text-xs font-medium text-slate-600">{copy.label} <span className="text-rose-600">*</span></label>
        <textarea id="late-penalty-reason" value={reason} onChange={(e) => setReason(e.target.value)} rows={3} maxLength={500} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        {!valid && reason.length > 0 && <p className="text-xs text-rose-600">A reason of at least {MIN_REASON} characters is required.</p>}
        {run.isError && <ErrorState message={describeApiError(run.error, 'The action could not be completed.')} />}
        <div className="flex justify-end gap-2">
          <SecondaryButton onClick={onClose} disabled={run.isPending}>Cancel</SecondaryButton>
          <PrimaryButton onClick={submit} disabled={!valid || run.isPending}>{run.isPending ? 'Working...' : copy.confirm}</PrimaryButton>
        </div>
      </div>
    </Modal>
  )
}

/**
 * The late-attendance penalty list shared by the Leave Administration tab, the ESS card and the designated approver's list. Each row shows the ORIGINAL
 * deduction and - beside it, never in place of it - the linked reversal with the balance before / after. Action buttons follow the backend-resolved flags
 * (which come from DB-backed RBAC in the employee's scope) AND the caller's own permission set; a pending row shows no action at all to its requester.
 */
export function LatePenaltyTable({ rows, showEmployee = true }: { rows: LatePenaltyRow[]; showEmployee?: boolean }) {
  const { hasPermission } = useAuth()
  const [action, setAction] = useState<Action | null>(null)
  return (
    <>
      <div className="overflow-x-auto">
        <table className="min-w-full text-left text-xs">
          <thead className="bg-slate-50 text-slate-500">
            <tr>
              {showEmployee && <th className="px-3 py-2 font-medium">Employee</th>}
              <th className="px-3 py-2 font-medium">Attendance date</th>
              <th className="px-3 py-2 font-medium">Original penalty</th>
              <th className="px-3 py-2 font-medium">Status</th>
              <th className="px-3 py-2 font-medium">Request</th>
              <th className="px-3 py-2 font-medium">Decision</th>
              <th className="px-3 py-2 font-medium">Reversal</th>
              <th className="px-3 py-2 font-medium">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 align-top">
            {rows.map((row) => {
              const route = reversalRoute(row)
              return (
                <tr key={row.penaltyLedgerEntryId} data-testid={`penalty-row-${row.penaltyLedgerEntryId}`}>
                  {showEmployee && <td className="px-3 py-2"><p className="font-medium text-slate-800">{row.employeeName}</p><p className="text-slate-400">{row.employeeCode}</p></td>}
                  <td className="px-3 py-2">{formatDate(row.attendanceDate)}</td>
                  <td className="px-3 py-2">
                    <p className="font-medium text-red-700">{signed(-row.penaltyDays)} {row.leaveTypeCode}</p>
                    <p className="text-slate-400">Ledger #{row.penaltyLedgerEntryId}</p>
                    {row.requiresPayrollCorrection && <p className="mt-1 text-amber-700">Fell to Leave Without Pay - salary matter, reversible only by payroll correction.</p>}
                  </td>
                  <td className="px-3 py-2"><Badge tone={STATUS_TONE[row.status]}>{STATUS_LABEL[row.status]}</Badge>
                    {row.monthlyStatus ? (
                      <p className="mt-1 text-slate-600" data-testid={`monthly-${row.penaltyLedgerEntryId}`}>Monthly cycle{row.monthlyPeriod ? ` (${row.monthlyPeriod})` : ""}: {MONTHLY_STATUS_LABEL[row.monthlyStatus] ?? row.monthlyStatus}{row.monthlyAuthority ? ` - authority ${row.monthlyAuthority}` : ""}{row.monthlyDecisionRemark ? ` - "${row.monthlyDecisionRemark}"` : ""}</p>
                    ) : row.status === 'NO_REQUEST' && !row.requiresPayrollCorrection ? <p className="mt-1 text-slate-400">Automatic penalty posted</p> : null}</td>
                  <td className="px-3 py-2">
                    {row.requestId != null ? (
                      <>
                        <p>{row.requestType === 'ADMIN_CORRECTION' ? 'Administrative correction' : 'Condonation'} by {row.requestedByName}</p>
                        <p className="text-slate-400">{formatDate(row.requestedAt, 'dd-MM-yyyy hh:mm a')}</p>
                        {row.reason && <p className="mt-1 text-slate-600">&quot;{row.reason}&quot;</p>}
                      </>
                    ) : <span className="text-slate-400">--</span>}
                  </td>
                  <td className="px-3 py-2">
                    {row.decidedByName ? (<><p>{row.status === 'REJECTED' ? 'Rejected' : 'Approved'} by {row.decidedByName}</p><p className="text-slate-400">{formatDate(row.decidedAt, 'dd-MM-yyyy hh:mm a')}</p>{row.decisionRemarks && <p className="mt-1 text-slate-600">&quot;{row.decisionRemarks}&quot;</p>}</>) : <span className="text-slate-400">--</span>}
                  </td>
                  <td className="px-3 py-2">
                    {row.reversalLedgerEntryId != null ? (
                      <>
                        <p className="font-medium text-emerald-700">{signed(row.reversalDays)} {row.leaveTypeCode}</p>
                        <p className="text-slate-400">Ledger #{row.reversalLedgerEntryId} reverses #{row.penaltyLedgerEntryId}</p>
                        {route && <p className="text-slate-500">{route}</p>}
                        {row.balanceBefore != null && row.balanceAfter != null && <p className="text-slate-500">Balance {row.balanceBefore} → {row.balanceAfter}</p>}
                      </>
                    ) : <span className="text-slate-400">--</span>}
                  </td>
                  <td className="px-3 py-2">
                    <div className="flex flex-wrap gap-1.5">
                      {row.canDecide && (
                        <>
                          <PrimaryButton onClick={() => setAction({ kind: 'approve', row })}>Approve</PrimaryButton>
                          <SecondaryButton onClick={() => setAction({ kind: 'reject', row })}>Reject</SecondaryButton>
                        </>
                      )}
                      {row.canReverse && hasPermission(PERM_REVERSE) && (
                        <SecondaryButton onClick={() => setAction({ kind: 'reverse', row })}>Administrative reversal</SecondaryButton>
                      )}
                    </div>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
      {action && <ConfirmDialog key={`${action.kind}-${action.row.penaltyLedgerEntryId}`} action={action} onClose={() => setAction(null)} />}
    </>
  )
}
