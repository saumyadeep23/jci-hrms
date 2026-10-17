import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import {
  AlertTriangle,
  BarChart3,
  Building2,
  CheckSquare,
  ClipboardList,
  FileText,
  Search,
  Snowflake,
  Users,
} from 'lucide-react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  ErrorState,
  LoadingState,
  PageHeader,
  SecondaryButton,
} from '../../../components/common/ui'
import type {
  Page,
  PostManagementDashboardResponse,
  PostMasterResponse,
  ReconciliationRequestResponse,
} from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'
import { formatPostShort, postCodeOf } from '../../../lib/postManagementLabels'
import { WorkforceExceptionPanel } from './WorkforceExceptionPanel'
import { EstablishmentAnalyticsPanel } from './EstablishmentAnalyticsPanel'

type WorkforcePosition = { businessDate: string; groups: Array<{ groupId: number; groupCode: string; sanctioned: number; allocated: number; occupied: number; vacant: number; reserved: number; unallocated: number; excessSeats: number; excessIncumbents: number }>; diagnostics: string[] }
type WorkforceForecast = { from: string; to: string; projections: Array<{ employeeId: number; postId: number; expectedDate: string; source: string; status: string; evidence: string | null }>; diagnostics: string[] }

const VACANCY_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  OCCUPIED: 'success',
  VACANT: 'warning',
  FROZEN: 'neutral',
  ABOLISHED: 'danger',
}

export function PostManagementDashboardPage() {
  const { me } = useAuth()
  const navigate = useNavigate()
  const perms = me?.permissions ?? []

  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState<PostMasterResponse[] | null>(null)
  const [searching, setSearching] = useState(false)

  const dashboardQuery = useQuery({
    queryKey: ['pm-dashboard'],
    queryFn: async () =>
      (await apiClient.get<PostManagementDashboardResponse>('/v1/post-management/dashboard')).data,
  })
  const [businessDate, setBusinessDate] = useState('')
  const workforceQuery = useQuery({ queryKey: ['workforce-position', businessDate], queryFn: async () => (await apiClient.get<WorkforcePosition>('/v1/workforce-planning/position', { params: businessDate ? { businessDate } : {} })).data, enabled: perms.includes('POST_MASTER_VIEW') })
  const forecastQuery = useQuery({ queryKey: ['workforce-forecast'], queryFn: async () => (await apiClient.get<WorkforceForecast>('/v1/workforce-planning/forecast', { params: { from: new Date().toISOString().slice(0, 10), to: new Date(Date.now() + 90 * 86400000).toISOString().slice(0, 10) } })).data, enabled: perms.includes('POST_MASTER_VIEW') })

  const frozenQuery = useQuery({
    queryKey: ['pm-frozen-seats'],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostMasterResponse>>('/v1/posts', {
          params: { vacancyStatus: 'FROZEN', size: 10, page: 0 },
        })
      ).data.content,
    enabled: perms.includes('POST_MASTER_VIEW'),
  })

  const pendingReconQuery = useQuery({
    queryKey: ['pm-pending-recon'],
    queryFn: async () =>
      (
        await apiClient.get<Page<ReconciliationRequestResponse>>('/v1/recon-requests', {
          params: { size: 10, page: 0 },
        })
      ).data.content,
    enabled: perms.some((p) => ['POST_REQUEST_VIEW', 'POST_REQUEST_APPROVE'].includes(p)),
  })

  async function runSearch() {
    if (!searchQuery.trim()) return
    setSearching(true)
    try {
      const resp = await apiClient.get<Page<PostMasterResponse>>('/v1/posts', {
        params: { search: searchQuery.trim(), size: 20, page: 0 },
      })
      setSearchResults(resp.data.content)
    } catch {
      setSearchResults([])
    } finally {
      setSearching(false)
    }
  }

  /** Deep-links by business reference (business code, else post number) - the internal id never appears in the URL. */
  function openInRegister(p: PostMasterResponse) {
    navigate(`/pims/post-management/register?post=${encodeURIComponent(postCodeOf(p) ?? p.title)}`)
  }

  const d = dashboardQuery.data

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Management Dashboard"
        description="Sanctioned seat metrics, pending actions, and global search"
      />

      {/* Summary cards */}
      <div className="mb-6 grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
        <SummaryCard label="Sanctioned" value={d?.totalSanctioned} icon={Building2} tone="brand" />
        <SummaryCard label="Occupied" value={d?.occupied} icon={Users} tone="success" />
        <SummaryCard label="Vacant" value={d?.vacant} icon={Building2} tone="warning" />
        <SummaryCard label="Frozen" value={d?.frozen} icon={Snowflake} tone="neutral" />
        <SummaryCard label="Abolished" value={d?.abolished} icon={Building2} tone="danger" />
        <SummaryCard label="Pending Requests" value={d?.pendingCreationRequests} icon={FileText} tone="info" />
        <SummaryCard label="Pending Approvals" value={d?.pendingReconApprovals} icon={CheckSquare} tone="info" />
      </div>

      {dashboardQuery.isLoading && <LoadingState label="Loading dashboard metrics..." />}
      {dashboardQuery.isError && <ErrorState message="Could not load dashboard metrics. Check POST_MASTER_VIEW permission." />}

      {perms.includes('POST_MASTER_VIEW') && <Card className="mb-6"><div className="mb-3 flex items-center justify-between"><p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Workforce planning</p><input aria-label="Workforce business date" type="date" value={businessDate} onChange={(e) => setBusinessDate(e.target.value)} className="rounded border border-slate-300 px-2 py-1 text-sm" /></div>{workforceQuery.isLoading && <LoadingState label="Calculating workforce position..." />}{workforceQuery.isError && <ErrorState message="Workforce planning data is unavailable." />}{workforceQuery.data && <div className="space-y-2 text-sm">{workforceQuery.data.groups.map((g) => <div key={g.groupId} className="flex flex-wrap gap-x-4 rounded border border-slate-200 p-2"><b>{g.groupCode}</b><span>Sanctioned {g.sanctioned}</span><span>Allocated {g.allocated}</span><span>Occupied {g.occupied}</span><span>Vacant {g.vacant}</span><span>Reserved {g.reserved}</span><span>Unallocated {g.unallocated}</span>{(g.excessSeats > 0 || g.excessIncumbents > 0) && <Badge tone="danger">Excess seats {g.excessSeats}; incumbents {g.excessIncumbents}</Badge>}</div>)}{workforceQuery.data.diagnostics.map((x) => <p key={x} className="text-xs text-amber-700">{x}</p>)}</div>}</Card>}
      {perms.includes('POST_MASTER_VIEW') && <Card className="mb-6"><p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">90-day vacancy forecast</p>{forecastQuery.isError && <ErrorState message="Forecast data is unavailable." />}{forecastQuery.data?.projections.map((p) => <p key={`${p.employeeId}-${p.postId}`} className="text-sm">{p.expectedDate} · {p.source} · post {p.postId} {p.evidence ? `(${p.evidence})` : ''}</p>)}{forecastQuery.data?.diagnostics.map((x) => <p key={x} className="text-xs text-amber-700">{x}</p>)}</Card>}
      <WorkforceExceptionPanel canSubmit={perms.includes('WORKFORCE_PLANNING_EXCEPTION_SUBMIT')} canApprove={perms.includes('WORKFORCE_PLANNING_EXCEPTION_APPROVE')} />
      <EstablishmentAnalyticsPanel enabled={perms.includes('POST_MASTER_VIEW')} />

      {/* Global search */}
      <Card className="mb-6">
        <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Global Post Search
        </p>
        <div className="flex gap-2">
          <div className="relative flex-1">
            <Search className="absolute left-3 top-2.5 text-slate-400" size={16} />
            <input
              value={searchQuery}
              onChange={(e) => {
                setSearchQuery(e.target.value)
                if (!e.target.value.trim()) setSearchResults(null)
              }}
              onKeyDown={(e) => e.key === 'Enter' && runSearch()}
              placeholder="Search by post number, business code, legacy code, title, department, designation..."
              className="w-full rounded-md border border-slate-300 py-2 pl-9 pr-3 text-sm"
              aria-label="Global post search"
            />
          </div>
          <SecondaryButton onClick={runSearch} disabled={searching || !searchQuery.trim()}>
            {searching ? 'Searching…' : 'Search'}
          </SecondaryButton>
        </div>

        {searchResults !== null && (
          <div className="mt-3">
            {searchResults.length === 0 && (
              <p className="text-sm text-slate-500">No posts matched "{searchQuery}".</p>
            )}
            {searchResults.length > 0 && (
              <table className="w-full min-w-[640px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-200 text-left text-xs text-slate-500">
                    <th className="py-1.5 pr-3">Post Title</th>
                    <th className="py-1.5 pr-3">Business Code</th>
                    <th className="py-1.5 pr-3">Post Number</th>
                    <th className="py-1.5 pr-3">Legacy Code</th>
                    <th className="py-1.5 pr-3">Department</th>
                    <th className="py-1.5 pr-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {searchResults.map((p) => (
                    <tr
                      key={p.id}
                      className="cursor-pointer border-b border-slate-100 hover:bg-slate-50"
                      onClick={() => openInRegister(p)}
                      tabIndex={0}
                      onKeyDown={(e) => e.key === 'Enter' && openInRegister(p)}
                    >
                      <td className="py-1.5 pr-3 font-semibold text-slate-800">{p.title}</td>
                      <td className="py-1.5 pr-3 font-mono text-xs">{p.businessPostCode ?? '—'}</td>
                      <td className="py-1.5 pr-3 font-mono text-xs">{p.postNumber ?? '—'}</td>
                      <td className="py-1.5 pr-3 font-mono text-xs">{p.legacyPostCode ?? '—'}</td>
                      <td className="py-1.5 pr-3 text-slate-500">{p.departmentName}</td>
                      <td className="py-1.5 pr-3">
                        <Badge tone={VACANCY_TONE[p.vacancyStatus] ?? 'neutral'}>{p.vacancyStatus}</Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        )}
      </Card>

      {/* Attention panels */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        {/* Frozen seats */}
        {perms.includes('POST_MASTER_VIEW') && (
          <Card>
            <div className="mb-3 flex items-center justify-between">
              <p className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <Snowflake size={14} className="text-slate-400" /> Frozen Seats
              </p>
              <SecondaryButton
                onClick={() => navigate('/pims/post-management/register?vacancyStatus=FROZEN')}
                className="py-1 text-xs"
              >
                View all
              </SecondaryButton>
            </div>
            {frozenQuery.isLoading && <LoadingState label="Loading frozen seats..." />}
            {frozenQuery.data?.length === 0 && (
              <p className="text-sm text-slate-500">No frozen seats.</p>
            )}
            {(frozenQuery.data ?? []).map((p) => (
              <div
                key={p.id}
                className="mb-2 rounded-md border border-amber-200 bg-amber-50 p-2 text-sm"
              >
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <span className="font-semibold text-slate-800">{p.title}</span>
                    {postCodeOf(p) && (
                      <span className="ml-2 font-mono text-xs text-slate-500">
                        {postCodeOf(p)}
                      </span>
                    )}
                    <p className="text-xs text-slate-500">{[p.departmentName, p.designationTitle].filter(Boolean).join(' / ')}</p>
                  </div>
                  <Badge tone="neutral">UNDER_AUDIT_REVIEW</Badge>
                </div>
                <p className="mt-1 flex items-center gap-1 text-xs text-amber-700">
                  <AlertTriangle size={11} />
                  New incumbency assignments are blocked on this post.
                </p>
              </div>
            ))}
          </Card>
        )}

        {/* Pending reconciliation requests */}
        {perms.some((p) => ['POST_REQUEST_VIEW', 'POST_REQUEST_APPROVE'].includes(p)) && (
          <Card>
            <div className="mb-3 flex items-center justify-between">
              <p className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <ClipboardList size={14} className="text-slate-400" /> Pending Reconciliation
              </p>
              <SecondaryButton
                onClick={() => navigate('/pims/post-management/reconciliation')}
                className="py-1 text-xs"
              >
                View all
              </SecondaryButton>
            </div>
            {pendingReconQuery.isLoading && (
              <LoadingState label="Loading pending requests..." />
            )}
            {pendingReconQuery.isError && (
              <p className="text-xs text-slate-400">
                Reconciliation data unavailable (V143 may not be applied yet).
              </p>
            )}
            {pendingReconQuery.data?.length === 0 && (
              <p className="text-sm text-slate-500">No pending reconciliation requests.</p>
            )}
            {(pendingReconQuery.data ?? [])
              .filter((r) =>
                ['SUBMITTED', 'CLEARANCE_SUBMITTED'].includes(r.status)
              )
              .map((r) => (
                <div
                  key={r.id}
                  className="mb-2 rounded-md border border-slate-200 p-2 text-sm"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <span className="font-mono text-xs font-medium text-slate-700">
                        {r.requestNumber}
                      </span>
                      <p className="text-xs text-slate-500">
                        {formatPostShort({ title: r.targetPostTitle, businessPostCode: r.targetBusinessPostCode, postCode: r.targetPostCode })}
                      </p>
                    </div>
                    <Badge
                      tone={r.status === 'CLEARANCE_SUBMITTED' ? 'brand' : 'warning'}
                    >
                      {r.status === 'CLEARANCE_SUBMITTED' ? 'CLEARANCE' : 'HOLD'}
                    </Badge>
                  </div>
                  <p className="mt-0.5 text-xs text-slate-400">
                    Submitted {formatInstantIST(r.submittedAt)} IST
                  </p>
                </div>
              ))}
          </Card>
        )}
      </div>

      {/* Quick actions */}
      <Card className="mt-6">
        <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Quick Actions
        </p>
        <div className="flex flex-wrap gap-2">
          {perms.includes('POST_MASTER_VIEW') && (
            <QuickAction
              icon={Building2}
              label="Browse Post Register"
              onClick={() => navigate('/pims/post-management/register')}
            />
          )}
          {perms.includes('POST_REQUEST_SUBMIT') && (
            <QuickAction
              icon={FileText}
              label="New Post Request"
              onClick={() => navigate('/pims/post-management/requests?action=new')}
            />
          )}
          {perms.includes('POST_REQUEST_APPROVE') && (
            <QuickAction
              icon={CheckSquare}
              label="Review Approvals"
              onClick={() => navigate('/pims/post-management/approvals')}
            />
          )}
          {perms.some((p) => ['POST_REQUEST_SUBMIT', 'POST_FREEZE'].includes(p)) && (
            <QuickAction
              icon={Snowflake}
              label="Reconciliation & Holds"
              onClick={() => navigate('/pims/post-management/reconciliation')}
            />
          )}
          {perms.includes('POST_REPORT_VIEW') && (
            <QuickAction
              icon={BarChart3}
              label="Post Reports"
              onClick={() => navigate('/pims/post-management/reports')}
            />
          )}
        </div>
      </Card>
    </PostManagementLayout>
  )
}

function SummaryCard({
  label,
  value,
  icon: Icon,
  tone,
}: {
  label: string
  value: number | undefined
  icon: typeof Building2
  tone: 'brand' | 'success' | 'warning' | 'neutral' | 'danger' | 'info'
}) {
  const tones: Record<string, string> = {
    brand: 'border-brand-forest/30 bg-brand-forest/5',
    success: 'border-emerald-200 bg-emerald-50',
    warning: 'border-amber-200 bg-amber-50',
    neutral: 'border-slate-200 bg-slate-50',
    danger: 'border-red-200 bg-red-50',
    info: 'border-blue-200 bg-blue-50',
  }
  return (
    <div className={`rounded-xl border p-3 ${tones[tone]}`}>
      <div className="flex items-center gap-1.5 text-slate-500">
        <Icon size={13} />
        <p className="text-xs font-medium">{label}</p>
      </div>
      <p className="mt-1 text-2xl font-semibold text-slate-800">{value ?? '—'}</p>
    </div>
  )
}

function QuickAction({
  icon: Icon,
  label,
  onClick,
}: {
  icon: typeof Building2
  label: string
  onClick: () => void
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex items-center gap-2 rounded-md border border-slate-200 bg-white px-3 py-2 text-sm font-medium text-slate-700 hover:border-brand-forest/40 hover:text-brand-forest"
    >
      <Icon size={14} />
      {label}
    </button>
  )
}
