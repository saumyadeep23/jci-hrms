import { Badge, LoadingState } from '../../../../components/common/ui'
import type { CeaClaimActionResponse } from '../../../../types/api'
import { actionRoleTone, formatInr } from './ceaShared'

const ACTION_LABELS: Record<CeaClaimActionResponse['actionType'], string> = {
  SUBMIT: 'Claim submitted',
  DOCUMENT_UPLOAD: 'Supporting document uploaded',
  HR_VERIFY: 'HR verified',
  HR_REJECT: 'Rejected by HR',
  FINANCE_SANCTION: 'Finance sanctioned',
  FINANCE_REJECT: 'Rejected by Finance',
  PAYROLL_PICKUP: 'Picked up for payroll processing',
}

/**
 * Append-only action trail, oldest first - the Claim Log & Trail tab's timeline view and the Claim
 * Register's collapsible per-claim logbook both render this same list (see CeaClaimRegisterTab).
 * This is the first reuse point for this codebase's repeated inline "action history" markup
 * (TravelClaimPortalPage, TravelClaimPhysicalBillReceiptWorkspacePage each re-implement their own) -
 * extracted here since CEA needs it in two places itself.
 */
export function ActionHistoryList({ entries, isLoading, dense = false }: { entries: CeaClaimActionResponse[] | undefined; isLoading?: boolean; dense?: boolean }) {
  if (isLoading) return <LoadingState label="Loading claim trail..." />
  if (!entries || entries.length === 0) {
    return <p className="text-xs text-slate-400">No recorded actions yet.</p>
  }

  return (
    <ul className={dense ? 'space-y-2 text-xs' : 'space-y-3 text-sm'}>
      {entries.map((entry) => (
        <li key={entry.id} className="border-l-2 border-slate-200 pl-3">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-medium text-slate-800">{ACTION_LABELS[entry.actionType]}</span>
            {entry.fromStatus && entry.toStatus && entry.fromStatus !== entry.toStatus && (
              <span className="text-slate-400">
                {entry.fromStatus} &rarr; {entry.toStatus}
              </span>
            )}
            <Badge tone={actionRoleTone(entry.actorRole)} className="text-[10px]">
              {entry.actorRole}
            </Badge>
          </div>
          <p className="mt-0.5 text-slate-500">
            {entry.actorFullName} ({entry.actorEmployeeCode}) &middot; {entry.actedAt} IST
          </p>
          {(entry.claimedAmount != null || entry.admissibleAmount != null || entry.passedAmount != null) && (
            <p className="mt-0.5 text-slate-500">
              {entry.claimedAmount != null && <>Claimed: {formatInr(entry.claimedAmount)} &middot; </>}
              {entry.admissibleAmount != null && <>Admissible: {formatInr(entry.admissibleAmount)} &middot; </>}
              {entry.passedAmount != null && <>Sanctioned: {formatInr(entry.passedAmount)}</>}
            </p>
          )}
          {entry.remarks && <p className="mt-0.5 text-slate-600">{entry.remarks}</p>}
        </li>
      ))}
    </ul>
  )
}
