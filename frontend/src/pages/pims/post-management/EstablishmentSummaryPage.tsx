import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Card,
  ErrorState,
  LoadingState,
  PageHeader,
} from '../../../components/common/ui'
import type { EstablishmentSummaryResponse, RosterCategory } from '../../../types/api'

const CATEGORY_LABEL: Record<RosterCategory, string> = {
  SC: 'Scheduled Caste (SC)',
  ST: 'Scheduled Tribe (ST)',
  OBC: 'Other Backward Classes (OBC)',
  EWS: 'Economically Weaker Section (EWS)',
  UR: 'Unreserved (UR)',
}

const CATEGORY_ORDER: RosterCategory[] = ['SC', 'ST', 'OBC', 'EWS', 'UR']

function pct(n: number, total: number) {
  if (total === 0) return '—'
  return ((n / total) * 100).toFixed(1) + '%'
}

export function EstablishmentSummaryPage() {
  const summaryQuery = useQuery({
    queryKey: ['pm-establishment-summary'],
    queryFn: async () =>
      (await apiClient.get<EstablishmentSummaryResponse>('/v1/post-establishment/summary')).data,
  })

  if (summaryQuery.isLoading) return <PostManagementLayout><LoadingState /></PostManagementLayout>
  if (summaryQuery.isError) {
    return (
      <PostManagementLayout>
        <ErrorState
          message="Could not load establishment summary."
          retry={() => summaryQuery.refetch()}
        />
      </PostManagementLayout>
    )
  }

  const data = summaryQuery.data!
  const { totalSanctioned, totalOccupied, totalAssignableVacant, totalFrozen, totalAbolished } = data

  // Sort by DoPT category order; categories not in CATEGORY_ORDER appear last
  const sortedCategories = [...data.byCategory].sort((a, b) => {
    const ai = CATEGORY_ORDER.indexOf(a.rosterCategory as RosterCategory)
    const bi = CATEGORY_ORDER.indexOf(b.rosterCategory as RosterCategory)
    if (ai === -1 && bi === -1) return 0
    if (ai === -1) return 1
    if (bi === -1) return -1
    return ai - bi
  })

  return (
    <PostManagementLayout>
      <PageHeader
        title="Establishment Strength Summary"
        description="DoPT reservation-category breakdown of current sanctioned posts. Values reflect recorded approved mappings only — no inferences are made by this system."
      />

      {/* Totals row */}
      <div className="mb-6 grid grid-cols-2 gap-3 sm:grid-cols-5">
        <SummaryTile label="Total Sanctioned" value={totalSanctioned} accent />
        <SummaryTile label="Occupied" value={totalOccupied} sub={pct(totalOccupied, totalSanctioned)} />
        <SummaryTile label="Assignable Vacant" value={totalAssignableVacant} sub={pct(totalAssignableVacant, totalSanctioned)} />
        <SummaryTile label="Frozen" value={totalFrozen} sub={pct(totalFrozen, totalSanctioned)} warn={totalFrozen > 0} />
        <SummaryTile label="Abolished" value={totalAbolished} sub={pct(totalAbolished, totalSanctioned)} />
      </div>

      {/* Per-category breakdown */}
      {sortedCategories.length === 0 ? (
        <Card>
          <p className="text-sm text-slate-500">
            No roster mappings found. Once roster mappings are approved they will appear here.
          </p>
        </Card>
      ) : (
        <div className="overflow-x-auto rounded-md border border-slate-200">
          <table className="min-w-full text-xs">
            <thead className="bg-slate-50 text-slate-500">
              <tr>
                <th className="px-4 py-2 text-left font-medium">Category</th>
                <th className="px-4 py-2 text-right font-medium">Sanctioned</th>
                <th className="px-4 py-2 text-right font-medium">Occupied</th>
                <th className="px-4 py-2 text-right font-medium">% Filled</th>
                <th className="px-4 py-2 text-right font-medium">Assignable Vacant</th>
                <th className="px-4 py-2 text-right font-medium">Frozen</th>
                <th className="px-4 py-2 text-right font-medium">Abolished</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 bg-white">
              {sortedCategories.map((row) => (
                <tr key={row.rosterCategory} className="hover:bg-slate-50">
                  <td className="px-4 py-2 font-medium">
                    {CATEGORY_LABEL[row.rosterCategory as RosterCategory] ?? row.rosterCategory}
                  </td>
                  <td className="px-4 py-2 text-right font-mono">{row.sanctioned}</td>
                  <td className="px-4 py-2 text-right font-mono">{row.occupied}</td>
                  <td className="px-4 py-2 text-right text-slate-500">
                    {pct(row.occupied, row.sanctioned)}
                  </td>
                  <td className="px-4 py-2 text-right font-mono">{row.assignableVacant}</td>
                  <td className={`px-4 py-2 text-right font-mono ${row.frozen > 0 ? 'text-amber-600' : ''}`}>
                    {row.frozen}
                  </td>
                  <td className="px-4 py-2 text-right font-mono text-slate-400">{row.abolished}</td>
                </tr>
              ))}
            </tbody>
            <tfoot className="border-t-2 border-slate-300 bg-slate-50 font-semibold">
              <tr>
                <td className="px-4 py-2">Total</td>
                <td className="px-4 py-2 text-right font-mono">{totalSanctioned}</td>
                <td className="px-4 py-2 text-right font-mono">{totalOccupied}</td>
                <td className="px-4 py-2 text-right text-slate-500">
                  {pct(totalOccupied, totalSanctioned)}
                </td>
                <td className="px-4 py-2 text-right font-mono">{totalAssignableVacant}</td>
                <td className={`px-4 py-2 text-right font-mono ${totalFrozen > 0 ? 'text-amber-600' : ''}`}>
                  {totalFrozen}
                </td>
                <td className="px-4 py-2 text-right font-mono text-slate-400">{totalAbolished}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      )}

      <p className="mt-4 text-xs text-slate-400">
        Only posts with an active approved roster mapping appear in the summary.
        Posts not yet mapped are not counted.
      </p>
    </PostManagementLayout>
  )
}

function SummaryTile({
  label,
  value,
  sub,
  accent,
  warn,
}: {
  label: string
  value: number
  sub?: string
  accent?: boolean
  warn?: boolean
}) {
  return (
    <Card className={accent ? 'border-brand-forest/30 bg-brand-forest/5' : ''}>
      <p className="text-xs text-slate-500">{label}</p>
      <p className={`text-2xl font-bold ${warn ? 'text-amber-600' : accent ? 'text-brand-forest' : 'text-slate-800'}`}>
        {value}
      </p>
      {sub && <p className="text-xs text-slate-400">{sub}</p>}
    </Card>
  )
}
