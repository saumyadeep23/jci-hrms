import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { describeApiErrorList } from '../../../lib/apiError'
import { BasicPayManagementLayout } from '../../../components/pims/BasicPayManagementLayout'
import { DepartmentFilter } from '../../../components/reports/DepartmentFilter'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { FormErrorBanner } from '../../../components/common/FormErrorBanner'
import type {
  BasicPayBatchOperationStatus,
  BasicPayEligibleIncrementEntry,
  BasicPayIncrementBatchSubmitRequest,
  BasicPayIncrementBatchSummary,
} from '../../../types/api'
import { formatDate } from '../../../lib/date'

const MONTHS = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
]

const ELIGIBILITY_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  REGULAR_ELIGIBLE: 'success',
  HELD_ELIGIBLE: 'warning',
  ALREADY_EFFECTED: 'neutral',
  EXCEPTION: 'danger',
}

const OP_STATUS_TONE: Record<BasicPayBatchOperationStatus, 'success' | 'warning' | 'neutral' | 'danger'> = {
  WAITING: 'neutral',
  PROCESSING: 'warning',
  COMPLETED: 'success',
  FAILED: 'danger',
}

function OpStatusBadge({ label, status }: { label: string; status: BasicPayBatchOperationStatus }) {
  return (
    <div className="flex items-center justify-between rounded-md border border-slate-200 p-2 text-sm">
      <span className="text-slate-600">{label}</span>
      <Badge tone={OP_STATUS_TONE[status]}>{status}</Badge>
    </div>
  )
}

/** PIMS Basic Pay Management, screen 2: attendance-aware Annual Increment Batch Run, with
 *  automatic post-batch Service Book/Payroll tracking and gated order generation (screen 3). */
export function BasicPayIncrementBatchPage() {
  const queryClient = useQueryClient()
  const today = new Date()
  const [incrementMonth, setIncrementMonth] = useState(today.getMonth() + 1)
  const [incrementYear, setIncrementYear] = useState(today.getFullYear())
  const [departmentId, setDepartmentId] = useState('')
  const [selected, setSelected] = useState<Set<number>>(new Set())
  const [result, setResult] = useState<BasicPayIncrementBatchSummary | null>(null)
  const [orderReference, setOrderReference] = useState('')

  const eligibleQuery = useQuery({
    queryKey: ['basic-pay-eligible', incrementMonth, incrementYear, departmentId],
    queryFn: async () =>
      (
        await apiClient.get<BasicPayEligibleIncrementEntry[]>('/v1/basic-pay/increment-batches/eligible', {
          params: { incrementMonth, incrementYear, departmentId: departmentId || undefined },
        })
      ).data,
  })

  const selectableEntries = (eligibleQuery.data ?? []).filter((e) => e.selectable)

  const submitMutation = useMutation({
    mutationFn: async () => {
      const payload: BasicPayIncrementBatchSubmitRequest = {
        incrementMonth,
        incrementYear,
        employeeIds: Array.from(selected),
      }
      return (await apiClient.post<BasicPayIncrementBatchSummary>('/v1/basic-pay/increment-batches', payload)).data
    },
    onSuccess: (response) => {
      setResult(response)
      setSelected(new Set())
      queryClient.invalidateQueries({ queryKey: ['basic-pay-eligible'] })
      queryClient.invalidateQueries({ queryKey: ['basic-pay-batch-history'] })
    },
  })

  const generateOrderMutation = useMutation({
    mutationFn: async () => {
      if (!result) throw new Error('No batch to generate an order for')
      return (
        await apiClient.post<BasicPayIncrementBatchSummary>(`/v1/basic-pay/increment-batches/${result.batchId}/generate-order`, {
          orderReference,
        })
      ).data
    },
    onSuccess: (response) => {
      setResult(response)
      queryClient.invalidateQueries({ queryKey: ['basic-pay-batch-history'] })
    },
  })

  function toggle(id: number) {
    setSelected((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  function toggleAll() {
    setSelected((prev) => (prev.size === selectableEntries.length ? new Set() : new Set(selectableEntries.map((e) => e.employeeId))))
  }

  const canSubmit = selected.size > 0 && !submitMutation.isPending
  const canGenerateOrder =
    result != null &&
    result.serviceBookStatus === 'COMPLETED' &&
    result.payrollBasicStatus === 'COMPLETED' &&
    result.orderStatus !== 'COMPLETED' &&
    orderReference.trim() !== ''

  return (
    <BasicPayManagementLayout>
      <PageHeader
        title="Annual Increment Batch Run"
        description="Regular increment falls due on the increment month's 1st; an employee absent that day is held-eligible from the date attendance shows they reported back."
      />

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Increment Month</label>
            <select
              value={incrementMonth}
              onChange={(e) => {
                setIncrementMonth(Number(e.target.value))
                setSelected(new Set())
              }}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              {MONTHS.map((m, idx) => (
                <option key={m} value={idx + 1}>
                  {m}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Increment Year</label>
            <input
              type="number"
              value={incrementYear}
              onChange={(e) => {
                setIncrementYear(Number(e.target.value))
                setSelected(new Set())
              }}
              className="w-24 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <DepartmentFilter
            value={departmentId}
            onChange={(v) => {
              setDepartmentId(v)
              setSelected(new Set())
            }}
          />
        </div>
      </Card>

      {!result && (
        <Card>
          {eligibleQuery.isLoading && <LoadingState label="Loading eligible employees..." />}
          {eligibleQuery.isError && <ErrorState message="Could not load eligible employees. Check BASIC_PAY_BATCH_MANAGE permission." />}
          {eligibleQuery.data?.length === 0 && <EmptyState message="No REGULAR-cadre employees have an increment due this month." />}
          {eligibleQuery.data && eligibleQuery.data.length > 0 && (
            <>
              <div className="mb-3 flex items-center justify-between">
                <p className="text-xs text-slate-500">
                  {selectableEntries.length} selectable of {eligibleQuery.data.length} total (already-effected and exception rows are disabled)
                </p>
                <PrimaryButton onClick={() => submitMutation.mutate()} disabled={!canSubmit}>
                  {submitMutation.isPending ? 'Processing…' : `Run Batch (${selected.size})`}
                </PrimaryButton>
              </div>
              {submitMutation.isError && (
                <FormErrorBanner title="Could not run the increment batch" errors={describeApiErrorList(submitMutation.error, 'Could not run the increment batch.')} />
              )}
              <div className="overflow-x-auto">
                <table className="w-full min-w-[1000px] border-collapse text-sm">
                  <thead>
                    <tr className="border-b border-slate-300 text-left text-slate-500">
                      <th className="py-2 pr-3">
                        <input type="checkbox" checked={selected.size === selectableEntries.length && selectableEntries.length > 0} onChange={toggleAll} />
                      </th>
                      <th className="py-2 pr-3">Employee Code</th>
                      <th className="py-2 pr-3">Name</th>
                      <th className="py-2 pr-3">Grade</th>
                      <th className="py-2 pr-3">Attendance Reference</th>
                      <th className="py-2 pr-3">Due Date</th>
                      <th className="py-2 pr-3">Effective Date</th>
                      <th className="py-2 pr-3 text-right">Current Basic</th>
                      <th className="py-2 pr-3 text-right">Increment</th>
                      <th className="py-2 pr-3 text-right">New Basic</th>
                      <th className="py-2 pl-3">Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {eligibleQuery.data.map((e) => (
                      <tr key={e.employeeId} className="border-b border-slate-100">
                        <td className="py-2 pr-3">
                          <input type="checkbox" checked={selected.has(e.employeeId)} disabled={!e.selectable} onChange={() => toggle(e.employeeId)} />
                        </td>
                        <td className="py-2 pr-3 font-medium">{e.employeeCode}</td>
                        <td className="py-2 pr-3">{e.employeeName}</td>
                        <td className="py-2 pr-3 text-slate-500">{e.grade ?? '—'}</td>
                        <td className="py-2 pr-3 text-xs text-slate-500">{e.attendanceReference ?? '—'}</td>
                        <td className="py-2 pr-3">{formatDate(e.incrementDueDate)}</td>
                        <td className="py-2 pr-3">{e.effectiveDate ? formatDate(e.effectiveDate) : '—'}</td>
                        <td className="py-2 pr-3 text-right tabular-nums">{e.currentBasicPay.toLocaleString('en-IN')}</td>
                        <td className="py-2 pr-3 text-right tabular-nums">{e.incrementAmount != null ? e.incrementAmount.toLocaleString('en-IN') : '—'}</td>
                        <td className="py-2 pr-3 text-right tabular-nums font-medium">{e.newBasicPay != null ? e.newBasicPay.toLocaleString('en-IN') : '—'}</td>
                        <td className="py-2 pl-3">
                          <Badge tone={ELIGIBILITY_TONE[e.eligibility]}>{e.eligibility.replace(/_/g, ' ')}</Badge>
                          {e.remarks && <p className="mt-0.5 text-xs text-slate-400">{e.remarks}</p>}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </Card>
      )}

      {result && (
        <Card>
          <div className="mb-4 flex items-center justify-between">
            <div>
              <p className="text-sm font-semibold text-slate-800">Batch {result.batchNumber}</p>
              <p className="text-xs text-slate-500">
                {result.effectedCount ?? 0} effected, {result.heldCount ?? 0} held
              </p>
            </div>
            <Badge tone={OP_STATUS_TONE[result.status]}>{result.status}</Badge>
          </div>

          <div className="mb-4 grid grid-cols-1 gap-2 sm:grid-cols-2">
            <OpStatusBadge label="Service Book Update" status={result.serviceBookStatus} />
            <OpStatusBadge label="Payroll Basic Update" status={result.payrollBasicStatus} />
          </div>

          <div className="mb-4 rounded-md border border-slate-200 p-3">
            <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Generate Increment Orders</p>
            {result.orderStatus === 'COMPLETED' ? (
              <p className="text-sm text-emerald-700">Order {result.orderReference} generated.</p>
            ) : (
              <>
                <div className="flex flex-wrap items-end gap-3">
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Office Order Number / Reference</label>
                    <input
                      value={orderReference}
                      onChange={(e) => setOrderReference(e.target.value)}
                      placeholder="e.g. HR/INC/2026/014"
                      className="rounded-md border border-slate-300 px-3 py-2 text-sm"
                      disabled={result.serviceBookStatus !== 'COMPLETED' || result.payrollBasicStatus !== 'COMPLETED'}
                    />
                  </div>
                  <PrimaryButton onClick={() => generateOrderMutation.mutate()} disabled={!canGenerateOrder || generateOrderMutation.isPending}>
                    {generateOrderMutation.isPending ? 'Generating…' : 'Generate Increment Orders'}
                  </PrimaryButton>
                </div>
                {(result.serviceBookStatus !== 'COMPLETED' || result.payrollBasicStatus !== 'COMPLETED') && (
                  <p className="mt-2 text-xs text-amber-700">
                    Order generation unlocks once both the Service Book and Payroll Basic updates above have completed.
                  </p>
                )}
                {generateOrderMutation.isError && (
                  <FormErrorBanner title="Could not generate increment orders" errors={describeApiErrorList(generateOrderMutation.error, 'Could not generate increment orders.')} />
                )}
              </>
            )}
          </div>

          <SecondaryButton onClick={() => setResult(null)}>Run another batch</SecondaryButton>
        </Card>
      )}
    </BasicPayManagementLayout>
  )
}
