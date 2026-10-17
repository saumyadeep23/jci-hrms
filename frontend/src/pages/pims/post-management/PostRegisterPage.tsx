import { Fragment, useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useSearchParams } from 'react-router-dom'
import { AlertTriangle, ChevronDown, ChevronRight, X } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  SecondaryButton,
} from '../../../components/common/ui'
import type { Page, PostIncumbencyResponse, PostMasterResponse } from '../../../types/api'
import { formatDate, formatInstantIST } from '../../../lib/date'
import { formatEmployee, postCodeOf } from '../../../lib/postManagementLabels'

const VACANCY_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  OCCUPIED: 'success',
  VACANT: 'warning',
  FROZEN: 'neutral',
  ABOLISHED: 'danger',
}

export function PostRegisterPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const [pageIndex, setPageIndex] = useState(0)
  const [expandedPostId, setExpandedPostId] = useState<number | null>(null)

  const vacancyStatusParam = searchParams.get('vacancyStatus') ?? ''
  // Deep link by business reference (e.g. ?post=HO-IT-E3-004) - never by internal id.
  const postRefParam = searchParams.get('post')

  const [filters, setFilters] = useState({
    search: searchParams.get('search') ?? postRefParam ?? '',
    departmentId: '',
    designationId: '',
    vacancyStatus: vacancyStatusParam,
    isBudgeted: '',
  })

  function applyFilter(key: string, value: string) {
    const updated = { ...filters, [key]: value }
    setFilters(updated)
    setPageIndex(0)
    const next = new URLSearchParams(searchParams)
    if (value) next.set(key, value)
    else next.delete(key)
    setSearchParams(next, { replace: true })
  }

  const listQuery = useQuery({
    queryKey: ['pm-register', filters, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostMasterResponse>>('/v1/posts', {
          params: {
            search: filters.search || undefined,
            departmentId: filters.departmentId || undefined,
            designationId: filters.designationId || undefined,
            vacancyStatus: filters.vacancyStatus || undefined,
            isBudgeted: filters.isBudgeted || undefined,
            page: pageIndex,
            size: 20,
          },
        })
      ).data,
  })

  const historyQuery = useQuery({
    queryKey: ['pm-incumbency-history', expandedPostId],
    queryFn: async () =>
      (
        await apiClient.get<PostIncumbencyResponse[]>(
          `/v1/posts/${expandedPostId}/incumbency-history`
        )
      ).data,
    enabled: expandedPostId !== null,
  })

  // auto-expand the post named by the ?post= business reference
  const posts = listQuery.data?.content ?? []
  const targetPost = postRefParam
    ? posts.find((p) =>
        [p.businessPostCode, p.postNumber, p.legacyPostCode, p.postCode].some(
          (code) => code && code.toLowerCase() === postRefParam.toLowerCase(),
        ),
      ) ?? null
    : null
  const autoExpanded = useRef(false)
  useEffect(() => {
    if (targetPost && !autoExpanded.current) {
      autoExpanded.current = true
      setExpandedPostId(targetPost.id)
    }
  }, [targetPost])

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Register"
        description="Paginated, filterable register of sanctioned seats. Read-only view — use Post Requests or Reconciliation to initiate changes."
      />

      <Card className="mb-4">
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
          <input
            value={filters.search}
            onChange={(e) => applyFilter('search', e.target.value)}
            placeholder="Search title, business code, post number, legacy code, department, designation or incumbent..."
            className="col-span-2 rounded-md border border-slate-300 px-3 py-2 text-sm"
            aria-label="Search posts"
          />
          <select
            value={filters.vacancyStatus}
            onChange={(e) => applyFilter('vacancyStatus', e.target.value)}
            className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            aria-label="Filter by status"
          >
            <option value="">All Statuses</option>
            <option value="VACANT">Vacant</option>
            <option value="OCCUPIED">Occupied</option>
            <option value="FROZEN">Frozen</option>
            <option value="ABOLISHED">Abolished</option>
          </select>
          <select
            value={filters.isBudgeted}
            onChange={(e) => applyFilter('isBudgeted', e.target.value)}
            className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            aria-label="Filter by budget"
          >
            <option value="">Budgeted: All</option>
            <option value="true">Budgeted</option>
            <option value="false">Unbudgeted</option>
          </select>
          {(filters.search || filters.vacancyStatus || filters.isBudgeted) && (
            <button
              type="button"
              onClick={() => {
                setFilters({ search: '', departmentId: '', designationId: '', vacancyStatus: '', isBudgeted: '' })
                setSearchParams({}, { replace: true })
                setPageIndex(0)
              }}
              className="flex items-center gap-1 text-xs text-slate-500 hover:text-slate-700"
            >
              <X size={12} /> Clear filters
            </button>
          )}
        </div>
      </Card>

      <Card>
        {listQuery.isLoading && <LoadingState label="Loading post register..." />}
        {listQuery.isError && <ErrorState message="Could not load posts. Check POST_MASTER_VIEW permission." />}
        {listQuery.data?.content.length === 0 && <EmptyState message="No posts match these filters." />}

        {(listQuery.data?.content.length ?? 0) > 0 && (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[900px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-xs text-slate-500">
                    <th className="w-6 py-2 pr-2" />
                    <th className="py-2 pr-3">Post Title</th>
                    <th className="py-2 pr-3">Business Code</th>
                    <th className="py-2 pr-3">Post Number</th>
                    <th className="py-2 pr-3">Department</th>
                    <th className="py-2 pr-3">Designation</th>
                    <th className="py-2 pr-3">Office</th>
                    <th className="py-2 pr-3">Budget</th>
                    <th className="py-2 pr-3">Status</th>
                    <th className="py-2 pr-3">Updated</th>
                  </tr>
                </thead>
                <tbody>
                  {listQuery.data!.content.map((post) => (
                    <Fragment key={post.id}>
                      <tr
                        className={`cursor-pointer border-b border-slate-100 hover:bg-slate-50 ${
                          (expandedPostId === post.id || targetPost?.id === post.id)
                            ? 'bg-brand-forest/5'
                            : ''
                        }`}
                        onClick={() =>
                          setExpandedPostId(expandedPostId === post.id ? null : post.id)
                        }
                        tabIndex={0}
                        onKeyDown={(e) =>
                          e.key === 'Enter' &&
                          setExpandedPostId(expandedPostId === post.id ? null : post.id)
                        }
                        aria-expanded={expandedPostId === post.id}
                      >
                        <td className="py-2 pr-2 text-slate-400">
                          {expandedPostId === post.id ? (
                            <ChevronDown size={14} />
                          ) : (
                            <ChevronRight size={14} />
                          )}
                        </td>
                        <td className="py-2 pr-3">
                          <span className="font-semibold text-slate-800">{post.title}</span>
                          {post.legacyPostCode && (
                            <span className="ml-1 font-mono text-xs text-slate-400">
                              ({post.legacyPostCode})
                            </span>
                          )}
                        </td>
                        <td className="py-2 pr-3 font-mono text-xs">
                          {post.businessPostCode ?? <span className="text-slate-300">—</span>}
                        </td>
                        <td className="py-2 pr-3 font-mono text-xs">
                          {post.postNumber ?? <span className="text-slate-300">—</span>}
                        </td>
                        <td className="py-2 pr-3 text-slate-500">{post.departmentName}</td>
                        <td className="py-2 pr-3 text-slate-500">{post.designationTitle}</td>
                        <td className="py-2 pr-3 text-xs text-slate-400">
                          {post.dpcName ?? post.roName ?? 'Head Office'}
                        </td>
                        <td className="py-2 pr-3">
                          <Badge tone={post.isBudgeted ? 'brand' : 'neutral'}>
                            {post.isBudgeted ? 'Budgeted' : 'Unbudgeted'}
                          </Badge>
                        </td>
                        <td className="py-2 pr-3">
                          <div className="flex items-center gap-1">
                            <Badge tone={VACANCY_TONE[post.vacancyStatus] ?? 'neutral'}>
                              {post.vacancyStatus}
                            </Badge>
                            {post.vacancyStatus === 'FROZEN' && (
                              <span title="Frozen — new assignments blocked" aria-label="Frozen — new assignments blocked">
                                <AlertTriangle size={12} className="text-amber-500" aria-hidden="true" />
                              </span>
                            )}
                          </div>
                        </td>
                        <td className="py-2 pr-3 text-xs text-slate-400">
                          {formatInstantIST(post.updatedAt)}
                        </td>
                      </tr>

                      {expandedPostId === post.id && (
                        <tr key={`${post.id}-detail`} className="bg-slate-50">
                          <td colSpan={10} className="px-4 py-4">
                            <PostDetailDrawer post={post} history={historyQuery.data} historyLoading={historyQuery.isLoading} />
                          </td>
                        </tr>
                      )}
                    </Fragment>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {listQuery.data!.number + 1} of{' '}
                {Math.max(1, listQuery.data!.totalPages)} ({listQuery.data!.totalElements} total)
              </span>
              <div className="flex gap-2">
                <SecondaryButton
                  onClick={() => setPageIndex((p) => Math.max(0, p - 1))}
                  disabled={listQuery.data!.first}
                >
                  Previous
                </SecondaryButton>
                <SecondaryButton
                  onClick={() => setPageIndex((p) => p + 1)}
                  disabled={listQuery.data!.last}
                >
                  Next
                </SecondaryButton>
              </div>
            </div>
          </>
        )}
      </Card>
    </PostManagementLayout>
  )
}

function PostDetailDrawer({
  post,
  history,
  historyLoading,
}: {
  post: PostMasterResponse
  history: PostIncumbencyResponse[] | undefined
  historyLoading: boolean
}) {
  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
      <div>
        <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Identifiers
        </p>
        <dl className="space-y-0.5 text-xs">
          <Row label="Post Title" value={post.title} />
          <Row label="Business Code" value={postCodeOf(post)} mono />
          <Row label="Post Number" value={post.postNumber} mono />
          <Row label="Legacy Code" value={post.legacyPostCode} mono />
        </dl>
      </div>

      <div>
        <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Classification
        </p>
        <dl className="space-y-0.5 text-xs">
          <Row label="Department" value={post.departmentName} />
          <Row label="Designation" value={post.designationTitle} />
          <Row label="Office" value={post.dpcName ?? post.roName ?? 'Head Office'} />
          <Row label="Budgeted" value={post.isBudgeted ? 'Yes' : 'No'} />
          <Row label="Active" value={post.active ? 'Yes' : 'No'} />
        </dl>
      </div>

      <div>
        <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Reporting
        </p>
        <dl className="space-y-0.5 text-xs">
          <Row label="Operational" value={post.operationalReportingPostTitle} />
          <Row label="Administrative" value={post.administrativeReportingPostTitle} />
          <Row label="Accepting Authority" value={post.acceptingAuthorityPostTitle} />
        </dl>
      </div>

      {post.vacancyStatus === 'FROZEN' && (
        <div className="col-span-full rounded-md border border-amber-300 bg-amber-50 p-3">
          <p className="flex items-center gap-2 text-sm font-semibold text-amber-800">
            <AlertTriangle size={14} /> FROZEN — Under Audit Review
          </p>
          <p className="mt-1 text-xs text-amber-700">
            Recruitment, promotion, substantive posting, transfer-in, joining, and new
            incumbency assignments are blocked until the reconciliation hold is cleared.
          </p>
        </div>
      )}

      <div className="col-span-full">
        <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Incumbency History
        </p>
        {historyLoading && <LoadingState label="Loading..." />}
        {history?.length === 0 && <EmptyState message="No incumbency records." />}
        {(history ?? []).map((inc) => (
          <div
            key={inc.id}
            className="mb-1 flex items-center justify-between rounded-md border border-slate-200 px-3 py-1.5 text-xs"
          >
            <span>
              <span className="font-medium text-slate-700">{formatEmployee(inc.employeeCode, inc.employeeName)}</span>
              <span className="ml-2 text-slate-500">
                {inc.assignmentType} · {formatDate(inc.startDate)} →{' '}
                {inc.endDate ? formatDate(inc.endDate) : 'present'}
              </span>
            </span>
            {inc.active && <Badge tone="success">Current</Badge>}
          </div>
        ))}
      </div>
    </div>
  )
}

function Row({ label, value, mono }: { label: string; value: string | null | undefined; mono?: boolean }) {
  return (
    <div className="flex gap-1">
      <dt className="w-32 shrink-0 text-slate-500">{label}:</dt>
      <dd className={`text-slate-700 ${mono ? 'font-mono' : ''}`}>{value ?? '—'}</dd>
    </div>
  )
}
