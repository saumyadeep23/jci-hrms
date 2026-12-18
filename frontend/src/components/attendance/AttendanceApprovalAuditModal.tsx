import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { ReviewDialog } from '../common/ReviewDialog'
import { Badge, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../common/ui'

export interface ApprovalAuditRequest {
  id: number
  status: string
  stage: string | null
  from: string
  to: string
  pendingWith: string | null
  designation: string | null
  events: { action: string; actor: string | null; forwardedTo: string | null; remarks: string | null; at: string }[]
}

export function AttendanceApprovalAuditModal({ year, month, employeeCode, date, type, onClose }: {
  year: number; month: number; employeeCode: string; date: string; type: 'LEAVE' | 'REGULARIZATION'; onClose: () => void
}) {
  const audit = useQuery({
    queryKey: ['attendance-approval-audit', year, month, employeeCode, date, type],
    queryFn: async () => (await apiClient.get<ApprovalAuditRequest[]>(`/attendance/periods/${year}/${month}/approval-audit`, {
      params: { employeeCode, date, type },
    })).data,
    retry: false,
    staleTime: 0,
  })
  const title = type === 'LEAVE' ? 'Leave approval audit trail' : 'Regularization approval audit trail'
  return <ReviewDialog title={title} onClose={onClose}>
    <div className="overflow-y-auto p-5 space-y-4">
      <p className="text-sm text-slate-600">Employee <b>{employeeCode}</b> · Attendance date <b>{formatDate(date)}</b></p>
      {audit.isPending && <LoadingState label="Loading approval audit trail..." />}
      {audit.isError && <><ErrorState message={describeApiError(audit.error, 'Could not load the approval audit trail.')} /><SecondaryButton onClick={() => audit.refetch()}>Retry</SecondaryButton></>}
      {audit.data?.length === 0 && <EmptyState message={type === 'LEAVE' ? 'No leave application found for this employee and date.' : 'No regularization request has been submitted for this employee and date.'} />}
      {audit.data?.map(request => {
        const pending = request.status === 'PENDING' || request.status === 'PENDING_APPROVAL'
        return <section key={request.id} className="rounded-lg border border-slate-200 bg-white p-4 space-y-3">
          <div className="flex flex-wrap justify-between gap-2"><span className="text-sm font-medium">Request #{request.id} · {formatDate(request.from)} to {formatDate(request.to)}</span><Badge tone={pending ? 'warning' : 'neutral'}>{request.status.replaceAll('_', ' ')}</Badge></div>
          <div className="rounded-md bg-amber-50 p-3 text-sm text-slate-800">
            {pending ? <><b>Pending with: </b>{request.pendingWith ?? 'No officer assigned — HR follow-up required'}{request.designation && ` (${request.designation})`}</> : <><b>Current status: </b>{request.status.replaceAll('_', ' ')} — no approval pending.</>}
            {request.stage && <p className="mt-1 text-xs">Workflow stage: {request.stage.replaceAll('_', ' ')}</p>}
          </div>
          {request.events.length === 0 ? <p className="text-sm text-slate-500">No recorded audit events are available for this request.</p> : <ol className="space-y-3 border-l-2 border-slate-200 pl-4" aria-label="Approval history">
            {request.events.map((event, index) => <li key={index} className="text-sm">
              <p className="font-medium">{event.action.replaceAll('_', ' ')}</p>
              <p className="text-xs text-slate-500">{formatDate(event.at, 'dd-MM-yyyy hh:mm a')} · {event.actor ?? 'Actor not recorded'}</p>
              {event.forwardedTo && <p>Forwarded to: {event.forwardedTo}</p>}
              {event.remarks && <p className="whitespace-pre-wrap text-slate-600">{event.remarks}</p>}
            </li>)}
          </ol>}
        </section>
      })}
    </div>
  </ReviewDialog>
}
