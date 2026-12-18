import { canonicalCategory } from '../../lib/travelClasses'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader } from '../../components/common/ui'
import type { EmployeeTadaEntitlementResponse } from '../../types/api'

/**
 * Employee self-service "My TA/DA Entitlement" - read-only. Shows only what applies to the
 * caller's own Pay Scale/posting office (resolved server-side from the JWT), resolved
 * exclusively from the five authoritative policy tables - never tada_rate_master, which is
 * blank and not an authoritative policy source.
 */
export function TadaEntitlementPage() {
  const { data, isLoading, isError } = useQuery({
    queryKey: ['ess-tada-entitlement'],
    queryFn: async () => (await apiClient.get<EmployeeTadaEntitlementResponse>('/v1/self-service/tada-entitlement/mine')).data,
  })

  return (
    <div>
      <PageHeader title="My TA/DA Entitlement" description="Entitlement is resolved by your Pay Scale, posting office, journey type, and the applicable effective policy. Designation is shown as profile information only." />

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load your TA/DA entitlement." />}

      {data && (
        <div className="space-y-6">
          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Your Profile</h2>
            <div className="grid gap-3 sm:grid-cols-3">
              <div>
                <dt className="text-xs text-slate-400">Designation</dt>
                <dd className="font-semibold text-slate-700">{data.designationTitle ?? '-'}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-400">Pay Scale (eligibility basis)</dt>
                <dd className="font-semibold text-slate-700">{data.scaleCode ?? '-'}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-400">Posting Office City Class</dt>
                <dd className="font-semibold text-slate-700">{data.regionalOfficeCityClass ?? '-'}</dd>
              </div>
            </div>
          </Card>

          <Card>
            <h2 className="mb-2 text-sm font-semibold text-slate-700">Policy Context</h2>
            {data.policy ? (
              <p className="text-sm text-slate-600">
                Policy <b>{data.policy.policyCode}</b> ({data.policy.policyName}) · Reference: {data.policy.approvalReference} · Effective {data.policy.effectiveFrom}
                {data.policy.effectiveTo ? ` to ${data.policy.effectiveTo}` : ' onward'}
              </p>
            ) : (
              <EmptyState message="No active TA/DA policy is currently effective." />
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Journey Entitlement</h2>
            {data.journeyEntitlements.length === 0 ? (
              <EmptyState message="Not configured for your Pay Scale under the current policy." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr>
                    <th className="p-2">Mode</th>
                    <th className="p-2">Category</th>
                    <th className="p-2">Travel Class</th>
                    <th className="p-2">Fare Basis / Ceiling</th>
                    <th className="p-2">Tour / LTC</th>
                    <th className="p-2">Admissible</th>
                  </tr>
                </thead>
                <tbody>
                  {data.journeyEntitlements.map((row) => (
                    <tr key={row.id} className="border-t border-slate-100">
                      <td className="p-2">{row.journeyMode}</td>
                      <td className="p-2">{canonicalCategory(row.travelCategory)}</td>
                      <td className="p-2">{row.classLabel ?? row.classCode ?? '-'}</td>
                      <td className="p-2">{row.fareBasis ?? '-'}{row.fareLimit != null ? ` · ₹${row.fareLimit.toFixed(2)}` : ''}</td>
                      <td className="p-2">{[row.applicableForTour ? 'Tour' : null, row.applicableForLtc ? 'LTC' : null].filter(Boolean).join(' / ') || '-'}</td>
                      <td className="p-2"><Badge tone={row.admissible ? 'success' : 'danger'}>{row.admissible ? 'Admissible' : 'Not admissible'}</Badge></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Road Journey Entitlement</h2>
            {data.roadEntitlements.length === 0 ? (
              <EmptyState message="Not configured for your Pay Scale under the current policy." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr>
                    <th className="p-2">Vehicle Type</th>
                    <th className="p-2">Fare Basis</th>
                    <th className="p-2">Rate / km</th>
                    <th className="p-2">Maximum Amount</th>
                    <th className="p-2">Conditions</th>
                    <th className="p-2">Admissible</th>
                  </tr>
                </thead>
                <tbody>
                  {data.roadEntitlements.map((row) => (
                    <tr key={row.id} className="border-t border-slate-100">
                      <td className="p-2">{row.vehicleType}</td>
                      <td className="p-2">{row.fareBasis}</td>
                      <td className="p-2">{row.ratePerKm != null ? `₹${row.ratePerKm.toFixed(2)}` : '-'}</td>
                      <td className="p-2">{row.maxAmount != null ? `₹${row.maxAmount.toFixed(2)}` : '-'}</td>
                      <td className="p-2 text-slate-500">{row.conditions ?? '-'}</td>
                      <td className="p-2"><Badge tone={row.admissible ? 'success' : 'danger'}>{row.admissible ? 'Admissible' : 'Not admissible'}</Badge></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Local Tour Entitlement</h2>
            {data.localTourEntitlements.length === 0 ? (
              <EmptyState message="Not configured for your Pay Scale under the current policy." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr>
                    <th className="p-2">Minimum Distance</th>
                    <th className="p-2">Daily Rate Basis</th>
                    <th className="p-2">Amount</th>
                    <th className="p-2">Conditions</th>
                  </tr>
                </thead>
                <tbody>
                  {data.localTourEntitlements.map((row) => (
                    <tr key={row.id} className="border-t border-slate-100">
                      <td className="p-2">{row.minimumDistanceKm} km</td>
                      <td className="p-2">{row.rateBasis}</td>
                      <td className="p-2">{row.dailyRate != null ? `₹${row.dailyRate.toFixed(2)} / day` : '-'}</td>
                      <td className="p-2 text-slate-500">{row.conditions ?? '-'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Outstation Entitlement</h2>
            {data.outstationEntitlements.length === 0 ? (
              <EmptyState message="Not configured for your Pay Scale / posting office city category under the current policy." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr>
                    <th className="p-2">City Category</th>
                    <th className="p-2">Room Rent</th>
                    <th className="p-2">Daily Allowance</th>
                    <th className="p-2">Conditions</th>
                  </tr>
                </thead>
                <tbody>
                  {data.outstationEntitlements.map((row) => (
                    <tr key={row.id} className="border-t border-slate-100">
                      <td className="p-2">{row.cityCategory}</td>
                      <td className="p-2">{row.roomRentBasis}{row.roomRentAmount != null ? ` · ₹${row.roomRentAmount.toFixed(2)}` : ''}</td>
                      <td className="p-2">{row.daBasis}{row.daAmount != null ? ` · ₹${row.daAmount.toFixed(2)}` : ''}</td>
                      <td className="p-2 text-slate-500">{row.conditions ?? '-'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">DA Duration Rules</h2>
            {data.durationRules.length === 0 ? (
              <EmptyState message="No DA duration rules are configured under the current policy." />
            ) : (
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500">
                  <tr>
                    <th className="p-2">Applicable To</th>
                    <th className="p-2">Duration Range</th>
                    <th className="p-2">DA Percentage</th>
                    <th className="p-2">Rule</th>
                  </tr>
                </thead>
                <tbody>
                  {data.durationRules.map((row) => (
                    <tr key={row.id} className="border-t border-slate-100">
                      <td className="p-2">{row.applicableTo}</td>
                      <td className="p-2">
                        {row.minMinutes != null ? `${row.minInclusive ? '≥' : '>'} ${row.minMinutes} min` : 'no lower bound'}
                        {row.maxMinutes != null ? ` and ${row.maxInclusive ? '≤' : '<'} ${row.maxMinutes} min` : ''}
                      </td>
                      <td className="p-2 font-semibold">{row.ratePercent}%</td>
                      <td className="p-2 text-slate-500">{row.sourceCondition}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>

          {data.notes.length > 0 && (
            <Card>
              <h2 className="mb-2 text-sm font-semibold text-slate-700">Notes</h2>
              <ul className="list-inside list-disc space-y-1 text-sm text-slate-500">
                {data.notes.map((note) => <li key={note}>{note}</li>)}
              </ul>
            </Card>
          )}
        </div>
      )}
    </div>
  )
}
