import type { TravelClaimActionHistoryEntry } from '../../types/api'
import { formatInstantIST } from '../../lib/date'

export function TravelClaimHistoryEntries({ entries }: { entries: TravelClaimActionHistoryEntry[] }) {
  const ordered = [...entries].sort((a, b) => Date.parse(a.actedAt) - Date.parse(b.actedAt) || a.id - b.id)
  const start = ordered.findIndex(entry => entry.actionType === 'SUBMIT')
  if (start < 0) return <p>No submission recorded yet. History starts when the bill is submitted.</p>
  return <ol className="space-y-4 text-sm text-slate-600">
    {ordered.slice(start).map(entry => <li key={entry.id} className="border-b border-slate-100 pb-3 last:border-0">
      <div className="flex flex-wrap justify-between gap-2">
        <strong>{entry.actionType === 'SUBMIT' ? 'Submission' : entry.actionType.replace(/_/g, ' ')}</strong>
        <time dateTime={entry.actedAt}>{formatInstantIST(entry.actedAt)} IST</time>
      </div>
      <div className="mt-1 font-medium text-slate-800">{entry.actorFullName || entry.actorEmployeeCode || 'Name unavailable'}</div>
      <div>{entry.actorDesignation || 'Designation unavailable'}</div>
      {entry.fromStatus && entry.toStatus && <div className="mt-1 text-xs">{entry.fromStatus} → {entry.toStatus}</div>}
      {entry.actionReason && <p className="mt-1">{entry.actionReason}</p>}
    </li>)}
  </ol>
}
