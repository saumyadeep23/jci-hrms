import { useQuery } from '@tanstack/react-query'
import { Card, EmptyState, ErrorState, LoadingState } from '../../../../components/common/ui'
import { formatDate } from '../../../../lib/date'
import { describeApiError } from '../../../../lib/apiError'
import type { CeaEligibilityStatus } from '../../../../types/api'
import { fetchMyCeaEligibility } from './ceaApi'
import { CLAIM_TYPE_LABELS, formatInr } from './ceaShared'

const ELIGIBILITY_BADGE: Record<CeaEligibilityStatus, { label: string; className: string }> = {
  ELIGIBLE_STANDARD: { label: 'ELIGIBLE (STANDARD)', className: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  ELIGIBLE_DIVYANG: { label: 'ELIGIBLE (DIVYANG)', className: 'bg-blue-50 text-blue-700 border-blue-200' },
  INELIGIBLE_OVERAGE: { label: 'INELIGIBLE (OVERAGE)', className: 'bg-rose-50 text-rose-700 border-rose-200' },
}

function EligibilityBadge({ status }: { status: CeaEligibilityStatus | null }) {
  if (status === null) return <span className="text-xs text-slate-400">Not applicable (not a son/daughter)</span>
  const { label, className } = ELIGIBILITY_BADGE[status]
  return <span className={`inline-block whitespace-nowrap rounded-full border px-2 py-0.5 text-[10px] font-semibold ${className}`}>{label}</span>
}

/**
 * Employee Eligibility tab content - the Family Register dependent list, each with relationship,
 * DOB, dependent/Divyang status, the server-computed eligibility result, and this academic year's
 * existing claims. Reused by both the ESS page and the workspace's Eligibility tab (same component,
 * same underlying data) so an employee sees identical eligibility information everywhere.
 */
export function EligibilityPanel({ academicYear, onSelectDependent }: { academicYear: string; onSelectDependent?: (dependentId: number) => void }) {
  const eligibilityQuery = useQuery({
    queryKey: ['cea-my-eligibility', academicYear],
    queryFn: () => fetchMyCeaEligibility(academicYear),
  })

  if (eligibilityQuery.isLoading) return <LoadingState label="Loading Family Register..." />
  if (eligibilityQuery.isError) {
    return <ErrorState message={describeApiError(eligibilityQuery.error, 'Could not load eligibility details.')} retry={eligibilityQuery.refetch} />
  }
  const items = eligibilityQuery.data ?? []
  const childItems = items.filter((i) => i.dependent.relationship === 'SON' || i.dependent.relationship === 'DAUGHTER')

  if (childItems.length === 0) {
    return <EmptyState message="No son/daughter dependents found in your Family Register. Add one under Profile > Family & Nominees first." />
  }

  return (
    <div className="space-y-3">
      {childItems.map((item) => (
        <Card key={item.dependent.id} className="!p-4">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <p className="text-sm font-semibold text-slate-800">
                {item.dependent.name} <span className="font-normal text-slate-500">({item.dependent.relationship})</span>
              </p>
              <p className="mt-0.5 text-xs text-slate-500">
                DOB: {formatDate(item.dependent.dateOfBirth)} &middot; Dependent: {item.dependent.isDependent ? 'Yes' : 'No'} &middot; Divyang:{' '}
                {item.dependent.isDivyang ? 'Yes' : 'No'}
                {item.dependent.isMultipleBirthSecondDelivery && ' · Multiple-birth delivery'}
              </p>
            </div>
            <EligibilityBadge status={item.dependent.ceaEligibility} />
          </div>

          <div className="mt-3 border-t border-slate-100 pt-3">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
              {academicYear} usage ({item.claimsForAcademicYear.length} claim{item.claimsForAcademicYear.length === 1 ? '' : 's'})
            </p>
            {item.claimsForAcademicYear.length === 0 ? (
              <p className="text-xs text-slate-400">No claim recorded for this academic year.</p>
            ) : (
              <ul className="space-y-1 text-xs text-slate-600">
                {item.claimsForAcademicYear.map((c) => (
                  <li key={c.id}>
                    #{c.claimNo} &middot; {CLAIM_TYPE_LABELS[c.claimType]} &middot; {formatDate(c.periodFrom)}&ndash;{formatDate(c.periodTo)} &middot;{' '}
                    {c.claimStatus} &middot; Claimed {formatInr(c.claimedAmount)}
                  </li>
                ))}
              </ul>
            )}
          </div>

          {onSelectDependent && item.dependent.ceaEligibility !== 'INELIGIBLE_OVERAGE' && (
            <button
              type="button"
              onClick={() => onSelectDependent(item.dependent.id)}
              className="mt-3 text-xs font-medium text-brand-forest hover:underline"
            >
              Proceed to claim form for {item.dependent.name} &rarr;
            </button>
          )}
        </Card>
      ))}
    </div>
  )
}
