import { formatDate } from '../../lib/date'
import type { LeaveApplicationResponse } from '../../types/api'
export function CombinedLeaveBreakdown({ application }: { application: LeaveApplicationResponse }) {
  const details = application.categoryDetails
  if (details?.combinedWorkflow !== 'CL_RH_PERIOD_V1' || !Array.isArray(details.combinedSegments)) return null
  const segments = details.combinedSegments as { id: number; leaveType: string; startDate: string; endDate: string; days: number }[]
  const calendar = Array.isArray(details.combinedCalendar) ? details.combinedCalendar as { date: string; kind: string; label: string }[] : []
  return <section className="rounded-xl border border-emerald-200 bg-emerald-50/40 p-4" aria-label="Combined application segments"><h3 className="text-sm font-semibold">Combined CL + RH · one decision for all segments</h3><ul className="mt-3 space-y-2 text-sm">{segments.map(segment => <li key={segment.id}><strong>{segment.leaveType}: {segment.days} day(s)</strong> · {formatDate(segment.startDate)}{segment.endDate !== segment.startDate ? `–${formatDate(segment.endDate)}` : ''}</li>)}</ul><details className="mt-3"><summary className="cursor-pointer text-xs font-semibold">View every calendar day</summary><ul className="mt-2 space-y-1 text-xs">{calendar.map(day => <li key={day.date}>{formatDate(day.date)} · {day.label} · {day.kind === 'NON_WORKING' ? 'No debit' : `1 ${day.kind}`}</li>)}</ul></details><p className="mt-3 text-xs text-slate-600">Forwarding, sanction, rejection and withdrawal apply to the complete combined application.</p></section>
}
