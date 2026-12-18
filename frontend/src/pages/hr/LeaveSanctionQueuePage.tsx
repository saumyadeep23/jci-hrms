import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { LeaveApprovalDrawer } from '../../components/leave/LeaveApprovalDrawer'
import { LeaveWorkbenchCalendar } from '../../components/leave/LeaveWorkbenchCalendar'
import { LeaveRoutingModal } from '../../components/leave/LeaveRoutingModal'
import { LinkOfficerDialog } from '../../components/leave/LinkOfficerDialog'
import { LeaveConversionInbox } from '../../components/leave/LeaveConversion'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../components/common/ui'
import type { LeaveSanctionHistoryResponse, Page, WorkbenchInboxCounts, WorkbenchInboxItem, WorkbenchOutboxItem } from '../../types/api'

const STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = {
  DRAFT: 'neutral',
  PENDING_APPROVAL: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'neutral',
}

const WORKFLOW_STAGE_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = {
  SUBMITTED: 'warning',
  RECOMMENDED: 'warning',
  BALANCE_HELD: 'warning',
  SANCTIONED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'neutral',
}

const LINK_OFFICER_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_REQUIRED: 'neutral',
  MISSING: 'danger',
  ACTIVE: 'success',
  REVALIDATION_REQUIRED: 'warning',
}

const MONTH_NAMES = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
]

type Tab = 'pending' | 'outbox' | 'history'

/**
 * Sanction / Forwarding Inbox: the applications the signed-in officer CURRENTLY HOLDS (Workbench backend, current assignee only). Replaces the older
 * "list every pending application" view; Forward / Sanction / Reject keep their existing endpoints. Link Officer readiness is shown per row and is display-only
 * with respect to routing.
 */
function PendingSanctionsTab() {
  const [reviewTarget, setReviewTarget] = useState<{ item: WorkbenchInboxItem } | null>(null)
  const [search, setSearch] = useState('')
  const [leaveType, setLeaveType] = useState('')
  const [missingOnly, setMissingOnly] = useState(false)
  const [page, setPage] = useState(0)
  const inbox = useQuery({
    queryKey: ['leave-workbench-inbox', search, leaveType, missingOnly, page],
    queryFn: async () =>
      (await apiClient.get<Page<WorkbenchInboxItem>>('/v1/leave-workbench/inbox', {
        params: { search: search.trim() || undefined, leaveType: leaveType.trim() || undefined, linkOfficerMissing: missingOnly || undefined, page, size: 20 },
      })).data,
  })
  const counts = useQuery({
    queryKey: ['leave-workbench-counts'],
    queryFn: async () => (await apiClient.get<WorkbenchInboxCounts>('/v1/leave-workbench/inbox/counts')).data,
  })

  const [linkTarget, setLinkTarget] = useState<WorkbenchInboxItem | null>(null)

  const rows = inbox.data?.content ?? []
  return (
    <>
      <div className="mb-3 grid grid-cols-3 gap-2 text-center text-xs">
        <Card><p className="text-slate-500">Awaiting me</p><p className="text-lg font-semibold">{counts.data?.pending ?? '—'}</p></Card>
        <Card><p className="text-slate-500">Link Officer needed</p><p className="text-lg font-semibold text-rose-700">{counts.data?.linkOfficerMissing ?? '—'}</p></Card>
        <Card><p className="text-slate-500">Revalidation needed</p><p className="text-lg font-semibold text-amber-700">{counts.data?.linkOfficerRevalidationRequired ?? '—'}</p></Card>
      </div>
      <div className="mb-3 flex flex-wrap items-center gap-2 text-xs">
        <input aria-label="Search applicant" value={search} onChange={(e) => { setSearch(e.target.value); setPage(0) }} placeholder="Search applicant name / code" className="rounded border border-slate-300 px-2 py-1.5" />
        <input aria-label="Leave type code" value={leaveType} onChange={(e) => { setLeaveType(e.target.value); setPage(0) }} placeholder="Leave type (e.g. EL)" className="w-32 rounded border border-slate-300 px-2 py-1.5" />
        <label className="flex items-center gap-1 text-slate-600"><input type="checkbox" checked={missingOnly} onChange={(e) => { setMissingOnly(e.target.checked); setPage(0) }} />Link Officer missing only</label>
      </div>
      {inbox.isPending && <LoadingState />}
      {inbox.isError && <ErrorState message={describeApiError(inbox.error, 'Could not load your inbox. Please try again.')} />}
      {!inbox.isPending && !inbox.isError && rows.length === 0 && <EmptyState message="No applications are awaiting your action." />}

      <div className="space-y-3">
        {rows.map((application) => {
          const lo = application.linkOfficer
          return (
            <Card key={application.id} className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <p className="font-medium text-slate-800">#{application.id} · {application.applicantCode} · {application.applicantName} · {application.leaveTypeCode} <span className="text-xs font-normal text-slate-500">({application.applicationNumber})</span></p>
                <p className="text-sm text-slate-500">
                  {formatDate(application.startDate)} to {formatDate(application.endDate)} ({application.totalDays} days){application.applicantDesignation ? ` · ${application.applicantDesignation}` : ''}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Link Officer:{' '}
                  {lo.state === 'NOT_REQUIRED' ? 'not required (3 days or less)'
                    : lo.state === 'MISSING' ? 'REQUIRED - none designated'
                    : lo.state === 'ACTIVE' ? `${lo.name}${lo.acknowledged ? ' (acknowledged)' : ' (awaiting acknowledgement)'}`
                    : `${lo.name} - revalidation required`}
                </p>
                <p className="mt-1 text-xs text-slate-500">Route {application.routeSequence}/{application.totalRouteSteps}: {application.currentAuthority?.name ?? 'unavailable'}{application.nextAuthority ? ` → ${application.nextAuthority.name}` : ' (final authority)'}</p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone={LINK_OFFICER_TONE[lo.state] ?? 'neutral'}>{lo.state === 'NOT_REQUIRED' ? 'NO LINK OFFICER NEEDED' : `LINK OFFICER ${lo.state.replace(/_/g, ' ')}`}</Badge>
                <Badge tone={WORKFLOW_STAGE_TONE[application.workflowStage] ?? 'neutral'}>{application.workflowStage.replace(/_/g, ' ')}</Badge>
                <SecondaryButton onClick={() => setReviewTarget({ item: application })}>View details</SecondaryButton>
                {application.applicationType === 'LEAVE' && <SecondaryButton onClick={() => setLinkTarget(application)}>{lo.state === 'ACTIVE' ? 'Change Link Officer' : 'Link Officer'}</SecondaryButton>}
              </div>
            </Card>
          )
        })}
      </div>
      {inbox.data && inbox.data.totalElements > 20 && (
        <div className="mt-3 flex items-center justify-between text-xs text-slate-500">
          <span>{inbox.data.totalElements} application(s)</span>
          <div className="flex gap-2">
            <SecondaryButton disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</SecondaryButton>
            <SecondaryButton disabled={(page + 1) * 20 >= inbox.data.totalElements} onClick={() => setPage(page + 1)}>Next</SecondaryButton>
          </div>
        </div>
      )}

      {reviewTarget && <LeaveApprovalDrawer key={reviewTarget.item.id} item={rows.find(row => row.id === reviewTarget.item.id && row.applicationType === reviewTarget.item.applicationType) ?? reviewTarget.item} onClose={() => setReviewTarget(null)} />}
      {linkTarget && (
        <LinkOfficerDialog
          application={{ id: linkTarget.id, applicantName: linkTarget.applicantName, applicantCode: linkTarget.applicantCode, startDate: linkTarget.startDate, endDate: linkTarget.endDate, totalDays: linkTarget.totalDays }}
          current={linkTarget.linkOfficer}
          onClose={() => setLinkTarget(null)}
        />
      )}
    </>
  )
}

function SanctionHistoryTab({ onViewHistory }: { onViewHistory: (id: number) => void }) {
  const now = new Date()
  const [year, setYear] = useState(now.getFullYear())
  const [month, setMonth] = useState<number | ''>('')
  const [status, setStatus] = useState<'ALL' | 'APPROVED' | 'REJECTED'>('ALL')

  const { data, isLoading, isError } = useQuery({
    queryKey: ['leave-sanctions-history', year, month, status],
    queryFn: async () =>
      (await apiClient.get<LeaveSanctionHistoryResponse[]>('/v1/leaves/sanctions/history', {
        params: { year, month: month || undefined, status },
      })).data,
  })

  return (
    <>
      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Year</label>
            <input
              type="number"
              value={year}
              onChange={(e) => setYear(Number(e.target.value))}
              className="w-28 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Month</label>
            <select
              value={month}
              onChange={(e) => setMonth(e.target.value ? Number(e.target.value) : '')}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">Whole Year</option>
              {MONTH_NAMES.map((name, idx) => (
                <option key={name} value={idx + 1}>
                  {name}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Status</label>
            <select
              value={status}
              onChange={(e) => setStatus(e.target.value as typeof status)}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="ALL">All</option>
              <option value="APPROVED">Sanctioned</option>
              <option value="REJECTED">Rejected</option>
            </select>
          </div>
        </div>
      </Card>

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load sanction history." />}
      {!isLoading && !isError && (data ?? []).length === 0 && <EmptyState message="No sanctioned/rejected applications in this period." />}

      {!isLoading && !isError && (data ?? []).length > 0 && (
        <Card className="overflow-x-auto">
          <table className="w-full min-w-[900px] border-collapse text-xs">
            <thead>
              <tr className="border-b border-slate-300 text-left text-slate-500">
                <th className="py-2 pr-3">App ID</th>
                <th className="py-2 pr-3">Employee</th>
                <th className="py-2 pr-3">Leave Type</th>
                <th className="py-2 pr-3">Dates</th>
                <th className="py-2 pr-3 text-right">Days</th>
                <th className="py-2 pr-3">Forwarded By</th>
                <th className="py-2 pr-3">Sanctioned By</th>
                <th className="py-2 pr-3">Sanctioned Date</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2 pl-3" />
              </tr>
            </thead>
            <tbody>
              {(data ?? []).map((row) => (
                <tr key={row.id} className="border-b border-slate-100">
                  <td className="py-1.5 pr-3 tabular-nums">#{row.id}</td>
                  <td className="py-1.5 pr-3">
                    {row.employeeCode} - {row.employeeName}
                  </td>
                  <td className="py-1.5 pr-3">{row.leaveTypeCode}</td>
                  <td className="py-1.5 pr-3 tabular-nums">
                    {formatDate(row.startDate)} to {formatDate(row.endDate)}
                  </td>
                  <td className="py-1.5 pr-3 text-right tabular-nums">{row.totalDays}</td>
                  <td className="py-1.5 pr-3">{row.forwardedByName ?? '--'}</td>
                  <td className="py-1.5 pr-3">{row.sanctionedByName ?? '--'}</td>
                  <td className="py-1.5 pr-3 tabular-nums">{formatDate(row.decidedAt)}</td>
                  <td className="py-1.5 pr-3">
                    <Badge tone={STATUS_TONE[row.status] ?? 'neutral'}>{row.status.replace(/_/g, ' ')}</Badge>
                  </td>
                  <td className="py-1.5 pl-3">
                    <SecondaryButton onClick={() => onViewHistory(row.id)}>View Audit Trail</SecondaryButton>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </>
  )
}

function MyOutboxTab({ onReview }: { onReview: (id: number) => void }) {
  const outbox = useQuery({ queryKey: ['leave-workbench-outbox'], queryFn: async () => (await apiClient.get<WorkbenchOutboxItem[]>('/v1/leave-workbench/outbox')).data })
  const tone = (action: WorkbenchOutboxItem['action']) => action === 'SANCTION' ? 'success' : action === 'REJECT' ? 'danger' : 'warning'
  if (outbox.isPending) return <LoadingState />
  if (outbox.isError) return <ErrorState message={describeApiError(outbox.error, 'Could not load your outbox.')} />
  if (!outbox.data?.length) return <EmptyState message="No applications have been forwarded, sanctioned or rejected by you yet." />
  return <div className="space-y-3">{outbox.data.map(item => <Card key={item.actionId} className="flex flex-wrap items-center justify-between gap-3"><div><p className="font-medium text-slate-800">{item.applicationNumber} · {item.applicantCode} · {item.applicantName} · {item.leaveTypeCode}</p><p className="text-sm text-slate-500">{formatDate(item.startDate)} to {formatDate(item.endDate)} ({item.totalDays} days) · {new Date(item.actionedAt).toLocaleString()}</p>{item.forwardedToName && <p className="mt-1 text-xs text-slate-500">Forwarded to: {item.forwardedToName}</p>}{item.remarks && <p className="mt-1 text-xs text-slate-500">Remarks: {item.remarks}</p>}</div><div className="flex items-center gap-2"><Badge tone={tone(item.action)}>{item.action.replace(/_/g, ' ')}</Badge>{item.applicationType === 'LEAVE' && <SecondaryButton onClick={() => onReview(item.applicationId)}>View audit trail</SecondaryButton>}</div></Card>)}</div>
}

export function LeaveSanctionQueuePage() {
  const [tab, setTab] = useState<Tab>('pending')
  const [routingModalId, setRoutingModalId] = useState<number | null>(null)
  // The organisation-wide register and conversion-decision queue still use their dedicated permission model.
  const canViewOrganisationRegister = false

  return (
    <div>
      <PageHeader title="Sanction / Forwarding Workbench" description="Your inbox of applications to forward, sanction or reject - with Link Officer readiness - and the sanction history register" />
      {canViewOrganisationRegister && <div className="mb-4"><LeaveConversionInbox /></div>}

      <div className="mb-4 flex gap-2">
        {(['pending', 'outbox', ...(canViewOrganisationRegister ? ['history'] : [])] as Tab[]).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setTab(t)}
            className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              tab === t ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'
            }`}
          >
            {t === 'pending' ? 'My Inbox' : t === 'outbox' ? 'My Outbox' : 'Sanction History'}
          </button>
        ))}
      </div>

      {(tab === 'pending' || tab === 'outbox') && <LeaveWorkbenchCalendar />}
      {tab === 'pending' ? (
        <PendingSanctionsTab />
      ) : tab === 'outbox' ? (
        <MyOutboxTab onReview={setRoutingModalId} />
      ) : canViewOrganisationRegister ? (
        <SanctionHistoryTab onViewHistory={setRoutingModalId} />
      ) : null}

      {routingModalId !== null && <LeaveRoutingModal applicationId={routingModalId} onClose={() => setRoutingModalId(null)} />}
    </div>
  )
}


