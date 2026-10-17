import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { LATE_PENALTY_ENDPOINT, LATE_PENALTY_KEY } from '../../lib/latePenalty'
import type { LatePenaltyRow } from '../../types/api'
import { Card, EmptyState, ErrorState, LoadingState } from '../common/ui'
import { LatePenaltyTable } from './LatePenaltyTable'

/**
 * Leave Management -> Leave Administration -> "Late Attendance / CL Penalties". Lists the automatic late-attendance penalties (the original 0.5-day
 * deduction is never altered) with their condonation / reversal state, filterable by period, status and type, plus a text filter over the returned
 * employees. Approve / Reject / Administrative reversal appear per row only where the backend says the caller holds the permission for that employee.
 */
export function LatePenaltiesTab() {
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [status, setStatus] = useState('')
  const [type, setType] = useState('')
  const [employee, setEmployee] = useState('')
  const q = useQuery({
    queryKey: [LATE_PENALTY_KEY, 'queue', from, to, status, type],
    queryFn: async () => (await apiClient.get<LatePenaltyRow[]>(`${LATE_PENALTY_ENDPOINT}/queue`, { params: { from: from || undefined, to: to || undefined, status: status || undefined, type: type || undefined } })).data,
  })
  const rows = useMemo(() => {
    const needle = employee.trim().toLowerCase()
    return (q.data ?? []).filter((r) => !needle || r.employeeCode.toLowerCase().includes(needle) || r.employeeName.toLowerCase().includes(needle))
  }, [q.data, employee])
  const field = 'rounded-md border border-slate-300 px-2 py-1.5 text-sm'
  return (
    <Card>
      <p className="mb-3 text-xs text-slate-500">
        An automatic late-attendance deduction (0.5 day) is never edited or deleted. A condonation request approved within the configured working-day window, or an
        administrative correction, posts one linked +0.5 reversal beside it. A rejection leaves the deduction in force.
      </p>
      <div className="mb-4 grid grid-cols-2 gap-3 text-xs md:grid-cols-5">
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lp-employee">Employee<input id="lp-employee" className={field} value={employee} onChange={(e) => setEmployee(e.target.value)} placeholder="Code or name" /></label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lp-from">From (attendance date)<input id="lp-from" type="date" className={field} value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lp-to">To (attendance date)<input id="lp-to" type="date" className={field} value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lp-status">Status
          <select id="lp-status" className={field} value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">All</option><option value="NO_REQUEST">Penalty standing</option><option value="PENDING">Condonation pending</option><option value="APPROVED">Reversed</option><option value="REJECTED">Condonation rejected</option>
          </select>
        </label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lp-type">Request type
          <select id="lp-type" className={field} value={type} onChange={(e) => setType(e.target.value)}>
            <option value="">All</option><option value="CONDONATION">Condonation</option><option value="ADMIN_CORRECTION">Administrative correction</option>
          </select>
        </label>
      </div>
      {q.isPending && <LoadingState />}
      {q.isError && <ErrorState message={describeApiError(q.error, 'The late-attendance penalty list could not be loaded.')} />}
      {q.data && rows.length === 0 && <EmptyState message="No late-attendance penalties match these filters." />}
      {rows.length > 0 && <LatePenaltyTable rows={rows} />}
    </Card>
  )
}
