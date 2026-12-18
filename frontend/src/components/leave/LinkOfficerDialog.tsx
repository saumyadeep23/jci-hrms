import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { ReviewDialog } from '../common/ReviewDialog'
import { Badge, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import type { LinkOfficerAssignment, LinkOfficerCandidate, WorkbenchLinkOfficerView } from '../../types/api'

export interface LinkOfficerTarget {
  id: number
  applicantName: string
  applicantCode: string
  startDate: string
  endDate: string
  totalDays: number
}

const AVAILABILITY_TONE: Record<LinkOfficerCandidate['availability'], 'success' | 'warning' | 'danger'> = {
  AVAILABLE: 'success',
  CAUTION: 'warning',
  UNAVAILABLE: 'danger',
}
const FLAG_TEXT: Record<string, string> = {
  SANCTIONED_LEAVE_OVERLAP: 'On sanctioned leave during this period',
  PENDING_LEAVE_OVERLAP: 'Has a pending leave request in this period',
  OVERLAPPING_LINK_OFFICER_ASSIGNMENT: 'Already Link Officer for another leave in this period',
}

/**
 * Link Officer selection (Reporting/Forwarding Officer only - the backend rejects anyone else). A Link Officer is a temporary WORK-CONTINUITY officer for leave
 * of more than 3 days. It is NOT part of the sanction route and confers no authority; the system lists eligible colleagues with their availability but NEVER
 * selects one. Acknowledgement by the Link Officer is recorded but does not gate sanction.
 */
export function LinkOfficerDialog({ application, current, onClose }: { application: LinkOfficerTarget; current?: WorkbenchLinkOfficerView; onClose: () => void }) {
  const queryClient = useQueryClient()
  const [search, setSearch] = useState('')
  const [pick, setPick] = useState<LinkOfficerCandidate | null>(null)
  const [remarks, setRemarks] = useState('')
  const [acceptWarnings, setAcceptWarnings] = useState(false)

  const candidates = useQuery({
    queryKey: ['link-officer-candidates', application.id],
    queryFn: async () => (await apiClient.get<LinkOfficerCandidate[]>(`/v1/leave-workbench/leaves/${application.id}/link-officer/candidates`)).data,
  })
  const select = useMutation({
    mutationFn: async () =>
      (await apiClient.post<LinkOfficerAssignment>(`/v1/leave-workbench/leaves/${application.id}/link-officer`, {
        linkOfficerEmployeeId: pick!.employeeId, remarks: remarks.trim() || null, acceptWarnings,
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['leave-workbench-inbox'] })
      queryClient.invalidateQueries({ queryKey: ['leave-workbench-counts'] })
      queryClient.invalidateQueries({ queryKey: ['link-officer-history', application.id] })
      onClose()
    },
  })

  const q = search.trim().toLowerCase()
  const rows = (candidates.data ?? []).filter((c) => !q || c.name?.toLowerCase().includes(q) || c.employeeCode.toLowerCase().includes(q) || (c.designation ?? '').toLowerCase().includes(q))
  const needsAck = (pick?.warnings.length ?? 0) > 0

  return (
    <ReviewDialog title={`Link Officer - App #${application.id}`} onClose={onClose} locked={select.isPending}>
      <div className="space-y-4 text-sm">
        <p className="text-slate-600">
          {application.applicantCode} · {application.applicantName} · {formatDate(application.startDate)} to {formatDate(application.endDate)} ({application.totalDays} days)
        </p>
        <p className="rounded bg-slate-50 p-2 text-xs text-slate-600">
          The Link Officer handles the absent employee&apos;s assigned work during the leave period. They are <b>not</b> part of the sanction route, do not act for the
          sanctioning authority and receive no permissions. You choose; nothing is pre-selected. The assignment covers exactly this leave period and is replaced or
          cancelled automatically if the leave is rejected, cancelled, curtailed or extended.
        </p>
        {current && current.state !== 'NOT_REQUIRED' && current.state !== 'MISSING' && (
          <p className={`rounded p-2 text-xs ${current.state === 'ACTIVE' ? 'bg-emerald-50 text-emerald-800' : 'bg-amber-50 text-amber-800'}`}>
            Current: <b>{current.name}</b> — {current.state === 'ACTIVE' ? (current.acknowledged ? 'acknowledged' : 'intimated, not yet acknowledged') : 'needs revalidation for the changed leave period'}. Selecting another officer replaces this assignment (history is kept).
          </p>
        )}
        <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Filter by name, code or designation..." className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
        {candidates.isLoading && <LoadingState />}
        {candidates.isError && <ErrorState message={describeApiError(candidates.error, 'Could not load Link Officer candidates. Only the officer currently holding this application can select one.')} />}
        {!candidates.isLoading && !candidates.isError && rows.length === 0 && <EmptyState message="No eligible colleagues found in the applicant's Department / place of posting." />}
        {rows.length > 0 && (
          <div className="max-h-72 overflow-auto rounded border border-slate-200">
            <table className="min-w-full text-left text-xs">
              <thead className="sticky top-0 bg-slate-50 text-slate-500">
                <tr><th className="p-2">Officer</th><th className="p-2">Designation / post</th><th className="p-2">Availability</th><th className="p-2">Conflicts &amp; overlaps</th><th className="p-2" /></tr>
              </thead>
              <tbody>
                {rows.map((c) => (
                  <tr key={c.employeeId} className={`border-t border-slate-100 ${pick?.employeeId === c.employeeId ? 'bg-brand-forest/5' : ''}`}>
                    <td className="p-2 font-medium">{c.name}<br /><span className="font-normal text-slate-500">{c.employeeCode}</span></td>
                    <td className="p-2">{c.designation ?? '—'}<br /><span className="text-slate-500">{c.post ?? ''} {c.officeName ? `· ${c.officeName}` : c.departmentName ? `· ${c.departmentName}` : ''}</span></td>
                    <td className="p-2"><Badge tone={AVAILABILITY_TONE[c.availability]}>{c.availability}</Badge></td>
                    <td className="p-2">
                      {[...c.blockers, ...c.warnings].map((f) => <p key={f} className={c.blockers.includes(f) ? 'text-rose-700' : 'text-amber-700'}>{FLAG_TEXT[f] ?? f}</p>)}
                      {c.leaveConflicts.map((l) => <p key={l.applicationId} className="text-slate-500">Leave #{l.applicationId} {l.leaveType} {formatDate(l.from)}–{formatDate(l.to)} ({l.status.replace(/_/g, ' ').toLowerCase()})</p>)}
                      {c.overlappingLinkOfficerAssignments.map((o) => <p key={o.assignmentId} className="text-slate-500">Link Officer for leave #{o.leaveApplicationId} {formatDate(o.from)}–{formatDate(o.to)}</p>)}
                      {c.blockers.length === 0 && c.warnings.length === 0 && <span className="text-slate-400">None</span>}
                    </td>
                    <td className="p-2 text-right"><SecondaryButton disabled={!c.eligible} onClick={() => { setPick(c); setAcceptWarnings(false) }}>{pick?.employeeId === c.employeeId ? 'Selected' : 'Select'}</SecondaryButton></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {pick && (
          <div className="space-y-2 rounded border border-slate-200 p-3">
            <p className="font-medium text-slate-700">Designate {pick.name} ({pick.employeeCode}) as Link Officer</p>
            <textarea value={remarks} onChange={(e) => setRemarks(e.target.value)} rows={2} placeholder="Optional note (e.g. work areas to be covered)..." className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            {needsAck && (
              <label className="flex items-start gap-2 text-xs text-amber-800">
                <input type="checkbox" checked={acceptWarnings} onChange={(e) => setAcceptWarnings(e.target.checked)} className="mt-0.5" />
                I have reviewed the availability warnings above and still wish to designate this officer. This is recorded.
              </label>
            )}
            {select.isError && <ErrorState message={describeApiError(select.error, 'Could not designate this Link Officer.')} />}
          </div>
        )}
        <div className="flex justify-end gap-2">
          <SecondaryButton onClick={onClose}>Close</SecondaryButton>
          <PrimaryButton onClick={() => select.mutate()} disabled={!pick || (needsAck && !acceptWarnings) || select.isPending}>Designate Link Officer</PrimaryButton>
        </div>
      </div>
    </ReviewDialog>
  )
}

