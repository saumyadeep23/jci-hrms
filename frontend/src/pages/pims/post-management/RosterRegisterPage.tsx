import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  SecondaryButton,
} from '../../../components/common/ui'
import { PostBusinessSelector } from '../../../components/pims/PostBusinessSelector'
import type { Page, PostLookupResult, RosterMappingResponse } from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'
import { formatEmployee, postCodeOf } from '../../../lib/postManagementLabels'

type ViewMode = 'current' | 'asof' | 'history'

export function RosterRegisterPage() {
  const [viewMode, setViewMode] = useState<ViewMode>('current')
  const [asOfDate, setAsOfDate] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [historyPost, setHistoryPost] = useState<PostLookupResult | null>(null)

  const currentQuery = useQuery({
    queryKey: ['pm-roster-register', 'current', pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<RosterMappingResponse>>('/v1/post-establishment/roster-register', {
          params: { page: pageIndex, size: 20 },
        })
      ).data,
    enabled: viewMode === 'current',
  })

  const asOfQuery = useQuery({
    queryKey: ['pm-roster-register', 'asof', asOfDate, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<RosterMappingResponse>>('/v1/post-establishment/roster-register/as-of', {
          params: { asOf: asOfDate, page: pageIndex, size: 20 },
        })
      ).data,
    enabled: viewMode === 'asof' && !!asOfDate,
  })

  const historyQuery = useQuery({
    queryKey: ['pm-roster-history', historyPost?.id],
    queryFn: async () =>
      (
        await apiClient.get<RosterMappingResponse[]>(
          `/v1/roster-mapping-requests/history/${historyPost!.id}`,
        )
      ).data,
    enabled: viewMode === 'history' && historyPost !== null,
  })

  const activeData = viewMode === 'current' ? currentQuery : viewMode === 'asof' ? asOfQuery : null
  const isLoading = viewMode === 'history' ? historyQuery.isLoading : activeData?.isLoading
  const isError = viewMode === 'history' ? historyQuery.isError : activeData?.isError
  const refetch = viewMode === 'history' ? historyQuery.refetch : activeData?.refetch

  return (
    <PostManagementLayout>
      <PageHeader
        title="DoPT Roster Register"
        description="Effective-dated reservation-roster register for sanctioned posts. Values are externally verified and recorded; no allocation is performed by this system."
      />

      {/* View mode tabs */}
      <div className="mb-4 flex gap-2 border-b border-slate-200 pb-0">
        {(['current', 'asof', 'history'] as ViewMode[]).map((m) => (
          <button
            key={m}
            onClick={() => { setViewMode(m); setPageIndex(0) }}
            className={`rounded-t-md border-b-2 px-4 py-2 text-sm font-medium transition-colors ${
              viewMode === m
                ? 'border-brand-forest text-brand-forest'
                : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {m === 'current' ? 'Current Register' : m === 'asof' ? 'As-Of Register' : 'Post History'}
          </button>
        ))}
      </div>

      {/* As-of date picker */}
      {viewMode === 'asof' && (
        <div className="mb-4 flex items-center gap-3">
          <label className="text-xs font-medium text-slate-600">As of date:</label>
          <input
            type="date"
            value={asOfDate}
            onChange={(e) => { setAsOfDate(e.target.value); setPageIndex(0) }}
            className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
          />
          {!asOfDate && (
            <span className="text-xs text-slate-400">Select a date to view the register.</span>
          )}
        </div>
      )}

      {/* Post history search */}
      {viewMode === 'history' && (
        <div className="mb-4 max-w-2xl">
          <PostBusinessSelector
            label="Post"
            purpose="HISTORY_ROSTER"
            value={historyPost}
            onChange={setHistoryPost}
          />
          {!historyPost && (
            <p className="mt-1 text-xs text-slate-400">Select a post to view its roster mapping history.</p>
          )}
        </div>
      )}

      {/* Results */}
      {isLoading && <LoadingState />}
      {isError && (
        <ErrorState
          message="Could not load register data."
          retry={() => refetch?.()}
        />
      )}

      {/* Paginated register */}
      {(viewMode === 'current' || (viewMode === 'asof' && asOfDate)) && activeData?.data && (
        <>
          {activeData.data.content.length === 0 ? (
            <EmptyState message="No roster mappings found." />
          ) : (
            <div className="space-y-2">
              <RosterTable rows={activeData.data.content} />
              <div className="flex items-center gap-3 pt-2 text-xs text-slate-500">
                <SecondaryButton
                  onClick={() => setPageIndex((p) => Math.max(0, p - 1))}
                  disabled={pageIndex === 0}
                  className="px-2 py-1 text-xs"
                >
                  ← Prev
                </SecondaryButton>
                <span>Page {pageIndex + 1} of {activeData.data.totalPages}</span>
                <SecondaryButton
                  onClick={() => setPageIndex((p) => p + 1)}
                  disabled={pageIndex >= activeData.data.totalPages - 1}
                  className="px-2 py-1 text-xs"
                >
                  Next →
                </SecondaryButton>
              </div>
            </div>
          )}
        </>
      )}

      {/* History list */}
      {viewMode === 'history' && historyPost !== null && historyQuery.data && (
        <>
          {historyQuery.data.length === 0 ? (
            <EmptyState message="No roster history found for this post." />
          ) : (
            <div className="space-y-2">
              <p className="text-xs text-slate-500">
                {historyQuery.data.length} mapping{historyQuery.data.length !== 1 ? 's' : ''} in history
              </p>
              <RosterTable rows={historyQuery.data} showDates />
            </div>
          )}
        </>
      )}
    </PostManagementLayout>
  )
}

function RosterTable({
  rows,
  showDates = false,
}: {
  rows: RosterMappingResponse[]
  showDates?: boolean
}) {
  return (
    <div className="overflow-x-auto rounded-md border border-slate-200">
      <table className="min-w-full text-xs">
        <thead className="bg-slate-50 text-slate-500">
          <tr>
            <th className="px-3 py-2 text-left font-medium">Post Title</th>
            <th className="px-3 py-2 text-left font-medium">Business Post Code</th>
            <th className="px-3 py-2 text-left font-medium">Category</th>
            <th className="px-3 py-2 text-left font-medium">Roster Point</th>
            <th className="px-3 py-2 text-left font-medium">Effective From</th>
            {showDates && <th className="px-3 py-2 text-left font-medium">Effective To</th>}
            <th className="px-3 py-2 text-left font-medium">Liaison Officer</th>
            <th className="px-3 py-2 text-left font-medium">Source Order</th>
            <th className="px-3 py-2 text-left font-medium">Approved By</th>
            <th className="px-3 py-2 text-left font-medium">Approved At</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100 bg-white">
          {rows.map((m) => (
            <tr key={m.id} className="hover:bg-slate-50">
              <td className="px-3 py-2 font-medium text-slate-800">{m.postTitle}</td>
              <td className="px-3 py-2 font-mono">{postCodeOf({ businessPostCode: m.businessPostCode, postCode: m.postCode })}</td>
              <td className="px-3 py-2">
                <Badge tone="neutral">{m.rosterCategory}</Badge>
              </td>
              <td className="px-3 py-2 font-mono">{m.rosterPointReference}</td>
              <td className="px-3 py-2">{m.effectiveFrom}</td>
              {showDates && (
                <td className="px-3 py-2">{m.effectiveTo ?? <span className="text-slate-400">—</span>}</td>
              )}
              <td className="px-3 py-2">
                {m.liaisonOfficerEmployeeCode
                  ? formatEmployee(m.liaisonOfficerEmployeeCode, m.liaisonOfficerEmployeeName)
                  : m.liaisonOfficerReference}
              </td>
              <td className="px-3 py-2">{m.sourceOrderReference}</td>
              <td className="px-3 py-2">{m.approvedBy}</td>
              <td className="px-3 py-2">{formatInstantIST(m.approvedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
