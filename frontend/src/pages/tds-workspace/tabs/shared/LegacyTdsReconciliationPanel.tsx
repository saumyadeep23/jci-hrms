import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, History } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { EmployeePickerInput } from '../../../../components/common/EmployeePickerInput'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton } from '../../../../components/common/ui'
import type { EmployeeResponse } from '../../../../types/api'
import type { TdsMonthlyRow, TdsOverrideAuditResponse, TdsYtdResponse } from '../../types'

const MIN_REASON_LENGTH = 10

function defaultFinancialYear(): string {
  const today = new Date()
  const startYear = today.getMonth() + 1 >= 4 ? today.getFullYear() : today.getFullYear() - 1
  return `${startYear}-${startYear + 1}`
}

/**
 * Bill-Section TDS reconciliation - moved here from the Payroll Workspace's own TDS tab (now
 * Salary TDS Review in the TDS Workspace absorbed the governed prepare/approve workflow; this panel
 * stays as the free-form override/reconciliation tool for months the governed workflow hasn't
 * touched at all - the backend rejects an override once a governed SalaryTdsEntry exists for that
 * employee/batch/run). Employee-wise monthly/YTD tax view, computed-vs-overridden reconciliation, a
 * controlled override (mandatory reason, >= 10 chars after trim - matching the real
 * chk_override_reason_minlen DB constraint), a cancel action that reverts a month back to its
 * posted/calculated amount, and the full immutable CREATE/REPLACE/CANCEL audit trail (V245).
 */
export function LegacyTdsReconciliationPanel() {
  const { show } = useToast()
  const queryClient = useQueryClient()

  const [employee, setEmployee] = useState<EmployeeResponse | null>(null)
  const employeeId = employee?.id ?? null
  const [financialYear, setFinancialYear] = useState(defaultFinancialYear())
  const [overrideTarget, setOverrideTarget] = useState<TdsMonthlyRow | null>(null)
  const [overriddenAmount, setOverriddenAmount] = useState('')
  const [overrideReason, setOverrideReason] = useState('')
  const [cancelTarget, setCancelTarget] = useState<TdsMonthlyRow | null>(null)
  const [cancelReason, setCancelReason] = useState('')

  const breakdownQuery = useQuery({
    queryKey: ['tds-workspace-legacy-breakdown', employeeId, financialYear],
    queryFn: async () =>
      (await apiClient.get<TdsYtdResponse>(`/v1/payroll/tds/employees/${employeeId}`, { params: { financialYear } })).data,
    enabled: employeeId != null,
  })

  const auditHistoryQuery = useQuery({
    queryKey: ['tds-workspace-legacy-override-audit', employeeId, financialYear],
    queryFn: async () =>
      (await apiClient.get<TdsOverrideAuditResponse[]>(`/v1/payroll/tds/employees/${employeeId}/override-audit`, { params: { financialYear } })).data,
    enabled: employeeId != null,
  })

  function invalidateAfterChange() {
    queryClient.invalidateQueries({ queryKey: ['tds-workspace-legacy-breakdown', employeeId, financialYear] })
    queryClient.invalidateQueries({ queryKey: ['tds-workspace-legacy-override-audit', employeeId, financialYear] })
  }

  const overrideMutation = useMutation({
    mutationFn: async () => {
      const row = overrideTarget!
      return (
        await apiClient.post(`/v1/payroll/tds/employees/${employeeId}/override`, {
          financialYear,
          payrollMonth: row.payrollMonth,
          payrollYear: row.payrollYear,
          calculatedAmount: row.postedTdsAmount,
          overriddenAmount: Number(overriddenAmount),
          overrideReason,
          scope: 'MONTH_ONLY',
        })
      ).data
    },
    onSuccess: () => {
      show({ tone: 'success', message: 'TDS override recorded.' })
      setOverrideTarget(null)
      setOverriddenAmount('')
      setOverrideReason('')
      invalidateAfterChange()
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record the override - this month may already be under the governed Salary TDS Review workflow.') }),
  })

  const cancelMutation = useMutation({
    mutationFn: async () => {
      const row = cancelTarget!
      return (
        await apiClient.delete(`/v1/payroll/tds/employees/${employeeId}/override`, {
          data: { financialYear, payrollMonth: row.payrollMonth, payrollYear: row.payrollYear, reason: cancelReason },
        })
      ).data
    },
    onSuccess: () => {
      show({ tone: 'success', message: 'Override cancelled - reverted to the calculated amount.' })
      setCancelTarget(null)
      setCancelReason('')
      invalidateAfterChange()
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not cancel the override.') }),
  })

  const reasonValid = overrideReason.trim().length >= MIN_REASON_LENGTH
  const amountValid = overriddenAmount.trim() !== '' && Number.isFinite(Number(overriddenAmount))
  const cancelReasonValid = cancelReason.trim().length >= MIN_REASON_LENGTH

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex flex-wrap items-end gap-3">
          <div className="w-64">
            <label htmlFor="tds-employee-picker" className="mb-1 block text-xs font-medium text-slate-600">Employee</label>
            <EmployeePickerInput inputId="tds-employee-picker" selected={employee} onSelect={setEmployee} placeholder="Search by employee code or name..." />
          </div>
          <div>
            <label htmlFor="tds-financial-year" className="mb-1 block text-xs font-medium text-slate-600">Financial Year</label>
            <input
              id="tds-financial-year"
              type="text"
              value={financialYear}
              onChange={(e) => setFinancialYear(e.target.value)}
              placeholder="2026-2027"
              className="w-32 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>
      </Card>

      {employeeId == null && <EmptyState message="Search for an employee above to view their TDS breakdown." />}

      {employeeId != null && breakdownQuery.isLoading && <LoadingState />}
      {employeeId != null && breakdownQuery.isError && <ErrorState message={describeApiError(breakdownQuery.error, 'Could not load TDS breakdown.')} />}

      {breakdownQuery.data && (
        <Card>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-sm font-semibold text-slate-700">
              {breakdownQuery.data.employeeName} ({breakdownQuery.data.employeeCode}) - {breakdownQuery.data.financialYear}
            </h2>
            <Badge>YTD: ₹{breakdownQuery.data.ytdTotal.toFixed(2)}</Badge>
          </div>
          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Month</th>
                <th className="pb-1 text-right">Posted TDS</th>
                <th className="pb-1 text-right">Calculated (override)</th>
                <th className="pb-1 text-right">Overridden</th>
                <th className="pb-1 text-left">Reason</th>
                <th className="pb-1 text-left" />
              </tr>
            </thead>
            <tbody>
              {breakdownQuery.data.months.map((row) => (
                <tr key={`${row.payrollYear}-${row.payrollMonth}`} className="border-t border-slate-100">
                  <td className="py-1">{row.payrollMonth}/{row.payrollYear}</td>
                  <td className="py-1 text-right tabular-nums">{row.postedTdsAmount.toFixed(2)}</td>
                  <td className="py-1 text-right tabular-nums">
                    {row.hasOverride ? (
                      <span className={row.overrideCalculatedAmount !== row.overrideOverriddenAmount ? 'text-amber-600' : ''}>
                        {row.overrideCalculatedAmount?.toFixed(2)}
                      </span>
                    ) : '—'}
                  </td>
                  <td className="py-1 text-right tabular-nums font-medium">
                    {row.hasOverride ? row.overrideOverriddenAmount?.toFixed(2) : '—'}
                  </td>
                  <td className="py-1">{row.overrideReason ?? '—'}</td>
                  <td className="py-1 text-right">
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        onClick={() => { setOverrideTarget(row); setOverriddenAmount(''); setOverrideReason(''); setCancelTarget(null) }}
                        className="text-[11px] font-medium text-brand-forest underline"
                      >
                        Override
                      </button>
                      {row.hasOverride && (
                        <button
                          type="button"
                          onClick={() => { setCancelTarget(row); setCancelReason(''); setOverrideTarget(null) }}
                          className="text-[11px] font-medium text-rose-600 underline"
                        >
                          Cancel Override
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {overrideTarget && (
        <Card className="border-amber-300 bg-amber-50">
          <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-slate-700">
            <AlertTriangle size={16} /> Override {overrideTarget.payrollMonth}/{overrideTarget.payrollYear}
          </h2>
          <div className="mb-3 grid gap-3 sm:grid-cols-2">
            <div>
              <label htmlFor="tds-override-amount" className="mb-1 block text-xs font-medium text-slate-600">New Amount (₹)</label>
              <input
                id="tds-override-amount"
                type="number"
                value={overriddenAmount}
                onChange={(e) => setOverriddenAmount(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="tds-override-reason" className="mb-1 block text-xs font-medium text-slate-600">Reason (minimum {MIN_REASON_LENGTH} characters)</label>
              <input
                id="tds-override-reason"
                type="text"
                value={overrideReason}
                onChange={(e) => setOverrideReason(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              {!reasonValid && overrideReason.length > 0 && <p className="mt-1 text-[11px] text-rose-600">Reason is too short.</p>}
            </div>
          </div>
          <div className="flex gap-2">
            <PrimaryButton onClick={() => overrideMutation.mutate()} disabled={!amountValid || !reasonValid || overrideMutation.isPending}>
              Save Override
            </PrimaryButton>
            <button type="button" onClick={() => setOverrideTarget(null)} className="rounded-md border border-slate-300 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50">
              Cancel
            </button>
          </div>
        </Card>
      )}

      {cancelTarget && (
        <Card className="border-rose-300 bg-rose-50">
          <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-slate-700">
            <AlertTriangle size={16} /> Cancel Override {cancelTarget.payrollMonth}/{cancelTarget.payrollYear}
          </h2>
          <p className="mb-3 text-xs text-slate-600">
            This reverts the month back to its posted/calculated amount of ₹{cancelTarget.postedTdsAmount.toFixed(2)}.
          </p>
          <div className="mb-3">
            <label htmlFor="tds-cancel-reason" className="mb-1 block text-xs font-medium text-slate-600">Reason (minimum {MIN_REASON_LENGTH} characters)</label>
            <input
              id="tds-cancel-reason"
              type="text"
              value={cancelReason}
              onChange={(e) => setCancelReason(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            {!cancelReasonValid && cancelReason.length > 0 && <p className="mt-1 text-[11px] text-rose-600">Reason is too short.</p>}
          </div>
          <div className="flex gap-2">
            <PrimaryButton onClick={() => cancelMutation.mutate()} disabled={!cancelReasonValid || cancelMutation.isPending}>
              Confirm Cancellation
            </PrimaryButton>
            <button type="button" onClick={() => setCancelTarget(null)} className="rounded-md border border-slate-300 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50">
              Dismiss
            </button>
          </div>
        </Card>
      )}

      {employeeId != null && (
        <Card>
          <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold text-slate-700"><History size={16} /> Override Audit History</h2>
          {auditHistoryQuery.isLoading && <LoadingState />}
          {auditHistoryQuery.isError && <ErrorState message="Could not load override audit history." />}
          {auditHistoryQuery.data && auditHistoryQuery.data.length === 0 && <EmptyState message="No override actions recorded for this employee/financial year." />}
          {auditHistoryQuery.data && auditHistoryQuery.data.length > 0 && (
            <ul className="space-y-1 text-xs">
              {auditHistoryQuery.data.map((a) => (
                <li key={a.id}>
                  <Badge tone={a.actionType === 'CANCEL' ? 'danger' : a.actionType === 'REPLACE' ? 'warning' : 'success'}>{a.actionType}</Badge>{' '}
                  {a.payrollMonth}/{a.payrollYear}: {a.oldAmount != null ? a.oldAmount.toFixed(2) : '—'} → {a.newAmount != null ? a.newAmount.toFixed(2) : '—'} · {a.reason} · {a.actor} · {new Date(a.createdAt).toLocaleString()}
                </li>
              ))}
            </ul>
          )}
        </Card>
      )}
    </div>
  )
}
