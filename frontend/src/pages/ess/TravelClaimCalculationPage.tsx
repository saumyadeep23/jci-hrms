import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import type { TravelClaimCalculationResponse } from '../../types/api'

function formatInr(amount: number | null): string {
  return amount != null ? `₹${amount.toFixed(2)}` : '-'
}

function stateTone(state: string): 'success' | 'warning' | 'danger' | 'neutral' {
  if (state === 'RESOLVED') return 'success'
  if (state === 'NON_ADMISSIBLE') return 'danger'
  if (state === 'BILL_REQUIRED' || state === 'CLAIM_AMOUNT_REQUIRED' || state === 'ABOVE_ENTITLED_CLASS' || state === 'POLICY_CONFIGURATION_GAP' || state === 'UNRESOLVED' || state === 'NOT_CONFIGURED') return 'warning'
  return 'neutral'
}

/**
 * TA2: read-only, system-calculated TA/DA eligibility and ceiling breakdown for one Travel Claim.
 * Every result shown here is an immutable, versioned snapshot - "Recalculate" creates a new
 * version, it never edits or replaces a prior one. No editing or sanctioned-amount control exists
 * on this page; that is TA3 (claim editing) and TA4 (Bill Section sanctioning).
 */
export function TravelClaimCalculationPage() {
  const { claimId: claimIdParam } = useParams()
  const claimId = Number(claimIdParam)
  const { me } = useAuth()
  const employeeCode = me?.employeeCode
  const { show } = useToast()
  const queryClient = useQueryClient()

  const historyKey = ['travel-claim-calculation-history', employeeCode, claimId]

  const { data, isLoading, isError } = useQuery({
    queryKey: historyKey,
    enabled: !!employeeCode && Number.isFinite(claimId),
    queryFn: async () =>
      (
        await apiClient.get<TravelClaimCalculationResponse[]>(
          `/v1/travel-claims/portal/employee/${employeeCode}/claims/${claimId}/calculation/history`,
        )
      ).data,
  })

  const recalculateMutation = useMutation({
    mutationFn: async () =>
      (
        await apiClient.post<TravelClaimCalculationResponse>(
          `/v1/travel-claims/portal/employee/${employeeCode}/claims/${claimId}/calculation`,
        )
      ).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Calculation complete.' })
      queryClient.invalidateQueries({ queryKey: historyKey })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not calculate this claim.') }),
  })

  const latest = data?.[0] ?? null

  return (
    <div>
      <PageHeader
        title="TA/DA Calculation Preview"
        description="System-calculated eligibility and ceilings for this travel claim, resolved exclusively from the five authoritative TA/DA policy tables. This is a read-only preview - it does not sanction or approve any amount."
      />

      <div className="mb-4 flex flex-wrap items-center gap-3">
        <Link to={`/self-service/travel-claims?claimId=${claimId}`} className="rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50">
          Back to draft bill
        </Link>
        <button
          type="button"
          onClick={() => recalculateMutation.mutate()}
          disabled={recalculateMutation.isPending || !employeeCode}
          className="rounded-md bg-slate-800 px-4 py-2 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
        >
          {recalculateMutation.isPending ? 'Calculating…' : 'Recalculate'}
        </button>
      </div>

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load this claim's calculation history." />}

      {!isLoading && !latest && (
        <EmptyState message="No calculation has been run for this claim yet. Click Recalculate to produce the first one." />
      )}

      {latest && (
        <div className="space-y-6">
          <Card>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-sm font-semibold text-slate-700">
                Snapshot v{latest.snapshotVersion} · {formatDate(latest.createdAt)} · by {latest.createdBy}
              </h2>
              <div className="flex gap-2">
                {latest.hasIncompleteInput && <Badge tone="warning">Incomplete Input</Badge>}
                {latest.hasPolicyConfigurationGap && <Badge tone="warning">Policy Configuration Gap</Badge>}
                {latest.hasNonAdmissibleItem && <Badge tone="danger">Non-Admissible Item(s)</Badge>}
                {latest.hasAmountDeferredToTa3 && <Badge tone="neutral">Amount(s) Pending TA3</Badge>}
              </div>
            </div>
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Component Totals</h2>
            <div className="grid gap-3 sm:grid-cols-3 lg:grid-cols-6">
              <Total label="Journey" value={latest.totals.journeyTotal} />
              <Total label="Road" value={latest.totals.roadTotal} />
              <Total label="Local Tour" value={latest.totals.localTourTotal} />
              <Total label="Accommodation" value={latest.totals.accommodationTotal} />
              <Total label="DA" value={latest.totals.daTotal} />
              <Total label="Grand Total" value={latest.totals.grandTotal} emphasize />
            </div>
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Journey Eligibility</h2>
            {latest.journeyEligibility.length === 0 ? (
              <EmptyState message="No AIR/RAIL/WATER journey legs on this claim." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr><th className="p-2">Leg</th><th className="p-2">Mode / Category</th><th className="p-2">Fare Basis</th><th className="p-2">State</th><th className="p-2">Amount</th></tr>
                </thead>
                <tbody>
                  {latest.journeyEligibility.map((row) => (
                    <tr key={row.legId} className="border-t border-slate-100">
                      <td className="p-2">#{row.sequenceNo}</td>
                      <td className="p-2">{row.journeyMode} / {row.travelCategory ?? '-'}</td>
                      <td className="p-2">{row.fareBasis ?? '-'}</td>
                      <td className="p-2"><Badge tone={stateTone(row.state)}>{row.state}</Badge>{row.reason && <div className="mt-1 text-xs text-slate-400">{row.reason}</div>}</td>
                      <td className="p-2 font-semibold">{formatInr(row.eligibleAmount)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Road &amp; Local Tour Eligibility</h2>
            {latest.roadEligibility.length === 0 && latest.localTourEligibility.length === 0 ? (
              <EmptyState message="No ROAD legs and no LOCAL_TOUR days on this claim." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr><th className="p-2">Item</th><th className="p-2">Basis</th><th className="p-2">State</th><th className="p-2">Amount</th></tr>
                </thead>
                <tbody>
                  {latest.roadEligibility.map((row) => (
                    <tr key={`road-${row.legId}`} className="border-t border-slate-100">
                      <td className="p-2">Road leg #{row.sequenceNo} ({row.roadVehicleType ?? '-'})</td>
                      <td className="p-2">{row.fareBasis ?? '-'}</td>
                      <td className="p-2"><Badge tone={stateTone(row.state)}>{row.state}</Badge>{row.reason && <div className="mt-1 text-xs text-slate-400">{row.reason}</div>}{row.actualFareClaim && <div className="text-xs text-amber-700">Actual fare requested: {formatInr(row.claimedActualAmount ?? null)}; subject to explicit Finance approval.</div>}</td>
                      <td className="p-2 font-semibold">{formatInr(row.eligibleAmount)}</td>
                    </tr>
                  ))}
                  {latest.localTourEligibility.map((row) => (
                    <tr key={`local-${row.date}`} className="border-t border-slate-100">
                      <td className="p-2">Local tour day ({row.date})</td>
                      <td className="p-2">{row.dailyRate != null ? `${formatInr(row.dailyRate)} / day` : '-'}</td>
                      <td className="p-2"><Badge tone={stateTone(row.state)}>{row.state}</Badge>{row.reason && <div className="mt-1 text-xs text-slate-400">{row.reason}</div>}</td>
                      <td className="p-2 font-semibold">{formatInr(row.eligibleAmount)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Overnight Stay Accommodation Reimbursement</h2>
            {latest.accommodation.some((row) => row.stayId == null) && <p className="mb-2 text-sm text-amber-700">Historical ceiling-only calculation. Recalculate to assess actual nights, bill evidence and office-paid accommodation.</p>}
            {latest.accommodation.length === 0 ? (
              <EmptyState message="No overnight stays recorded on this claim." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr><th className="p-2">Night starting</th><th className="p-2">City Category</th><th className="p-2">Basis</th><th className="p-2">State</th><th className="p-2">Ceiling / night</th><th className="p-2">Claimed / night</th><th className="p-2">Eligible reimbursement</th></tr>
                </thead>
                <tbody>
                  {latest.accommodation.map((row) => (
                    <tr key={`${row.stayId ?? 'legacy'}-${row.date}`} className="border-t border-slate-100">
                      <td className="p-2">{row.date}</td>
                      <td className="p-2">{row.cityCategory ?? '-'}</td>
                      <td className="p-2">{row.roomRentBasis ?? '-'}</td>
                      <td className="p-2"><Badge tone={row.amountDeferredToTa3 ? 'neutral' : stateTone(row.state)}>{row.amountDeferredToTa3 ? 'Pending TA3' : row.state}</Badge>{row.reason && <div className="mt-1 text-xs text-slate-400">{row.reason}</div>}</td>
                      <td className="p-2">{formatInr(row.ceilingAmount)}</td>
                      <td className="p-2">{formatInr(row.claimedAmount ?? null)}</td>
                      <td className="p-2 font-semibold">{formatInr(row.eligibleAmount ?? null)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Day-wise DA Calculation</h2>
            {latest.dayWiseDa.length === 0 ? (
              <EmptyState message="No outstation days on this claim." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr><th className="p-2">Date</th><th className="p-2">Minutes Away</th><th className="p-2">Rate %</th><th className="p-2">State</th><th className="p-2">Amount</th></tr>
                </thead>
                <tbody>
                  {latest.dayWiseDa.map((row) => (
                    <tr key={row.date} className="border-t border-slate-100">
                      <td className="p-2">{row.date}</td>
                      <td className="p-2">{row.minutesAway}</td>
                      <td className="p-2">{row.ratePercent != null ? `${row.ratePercent}%` : '-'}</td>
                      <td className="p-2">
                        <Badge tone={row.incompleteInput ? 'warning' : row.amountDeferredToTa3 ? 'neutral' : stateTone(row.state)}>
                          {row.incompleteInput ? 'INCOMPLETE_INPUT' : row.amountDeferredToTa3 ? 'Pending TA3' : row.state}
                        </Badge>
                        {(row.incompleteReason ?? row.reason) && <div className="mt-1 text-xs text-slate-400">{row.incompleteReason ?? row.reason}</div>}
                      </td>
                      <td className="p-2 font-semibold">{formatInr(row.eligibleAmount)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          {latest.warningsAndGaps.length > 0 && (
            <Card>
              <h2 className="mb-2 text-sm font-semibold text-slate-700">Policy Findings, Missing Information &amp; Configuration Gaps</h2>
              <ul className="list-inside list-disc space-y-1 text-sm text-slate-500">
                {latest.warningsAndGaps.map((w) => <li key={w}>{w}</li>)}
              </ul>
            </Card>
          )}
        </div>
      )}
      <div className="mt-6">
        <Link to={`/self-service/travel-claims?claimId=${claimId}`} className="inline-flex rounded-md bg-brand-forest px-4 py-2 text-sm font-medium text-white">
          Continue to draft bill
        </Link>
      </div>
    </div>
  )
}

function Total({ label, value, emphasize }: { label: string; value: number | null; emphasize?: boolean }) {
  return (
    <div>
      <dt className="text-xs text-slate-400">{label}</dt>
      <dd className={emphasize ? 'text-lg font-bold text-slate-800' : 'font-semibold text-slate-700'}>{formatInr(value)}</dd>
    </div>
  )
}
