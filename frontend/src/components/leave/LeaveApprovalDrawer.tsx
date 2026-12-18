import { CombinedLeaveBreakdown } from './CombinedLeaveBreakdown'
import { useRef, useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, CalendarDays, Clock, ShieldCheck, Users } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import type { LeaveApplicationResponse, LeaveRoutingActionResponse, LeaveLedgerEntryResponse, LeaveEvidenceView, WorkbenchInboxItem } from '../../types/api'
import type { LeaveReviewContext } from '../../types/leaveReview'
import { ReviewDialog } from '../common/ReviewDialog'
import { Badge, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { LeaveDecisionSupport } from './LeaveDecisionSupport'
import { LeaveReviewContextPanel } from './LeaveReviewContextPanel'
import { LinkOfficerDialog } from './LinkOfficerDialog'
import { LeaveWorkbenchCalendar } from './LeaveWorkbenchCalendar'

export type SanctionAction = 'forward' | 'sanction' | 'reject'
const labels: Record<SanctionAction, string> = { forward: 'Forward', sanction: 'Sanction', reject: 'Reject' }
const suggestions: Record<SanctionAction, string[]> = { forward: ['Recommended for review', 'Please review the supporting details'], sanction: ['Approved as per policy', 'Handover verified'], reject: ['Please refer to the policy requirement stated below'] }
function Section({ title, icon, children }: { title: string; icon: ReactNode; children: ReactNode }) {
  return <section className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"><h3 className="mb-4 flex items-center gap-2 text-sm font-semibold text-slate-900"><span className="text-brand-forest">{icon}</span>{title}</h3>{children}</section>
}
function calendarDays(start: string, end: string) { return Math.round((Date.parse(`${end}T12:00:00Z`) - Date.parse(`${start}T12:00:00Z`)) / 86400000) + 1 }

/** Real workflow review: permissions and route come from the inbox; decisions use the existing server endpoints. */
export function LeaveApprovalDrawer({ item, initialAction, onClose }: { item: WorkbenchInboxItem; initialAction?: SanctionAction; onClose: () => void }) {
  const client = useQueryClient()
  const [action, setAction] = useState<SanctionAction>(initialAction ?? (item.canSanction ? 'sanction' : item.canForward ? 'forward' : 'reject'))
  const [remarks, setRemarks] = useState('')
  const [reviewedStamp, setReviewedStamp] = useState('')
  const [validation, setValidation] = useState('')
  const [confirmation, setConfirmation] = useState(false)
  const [completed, setCompleted] = useState<string | null>(null)
  const [showLink, setShowLink] = useState(false)
  const [longReason, setLongReason] = useState(false)
  const panel = useRef<HTMLElement>(null)
  const input = useRef<HTMLTextAreaElement>(null)
  const submitting = useRef(false)
  const isLeave = item.applicationType === 'LEAVE'
  const application = useQuery({ queryKey: ['leave-application', item.id], enabled: isLeave, queryFn: async () => (await apiClient.get<LeaveApplicationResponse>(`/leave-applications/${item.id}`)).data })
  const history = useQuery({ queryKey: ['leave-routing-history', item.id], enabled: isLeave, retry: false, queryFn: async () => (await apiClient.get<LeaveRoutingActionResponse[]>(`/v1/leaves/${item.id}/routing-history`)).data })
  const context = useQuery({ queryKey: ['leave-review-context', item.id, item.startDate], enabled: isLeave && !!application.data && !completed, retry: false, queryFn: async () => (await apiClient.get<LeaveReviewContext>(`/v1/leave-workbench/leaves/${item.id}/review-context`, { params: { from: item.startDate }, timeout: 20000, timeoutErrorMessage: 'Review context timed out. Refresh context to retry.' })).data })
  const ledger = useQuery({ queryKey: ['workbench-track-record', item.id], enabled: isLeave && !!application.data && !completed, retry: false, queryFn: async () => (await apiClient.get<LeaveLedgerEntryResponse[]>(`/v1/leaves/${item.id}/applicant-ledger`)).data })
  const evidence = useQuery({ queryKey: ['leave-evidence', item.id], enabled: isLeave && !!application.data?.accountingMode && !completed, retry: false, queryFn: async () => (await apiClient.get<LeaveEvidenceView>(`/leave-applications/${item.id}/evidence`)).data })
  const reviewReady = !isLeave || (application.isSuccess && history.isSuccess && context.isSuccess && ledger.isSuccess && (!application.data?.accountingMode || evidence.isSuccess))
  const reviewStamp = JSON.stringify([application.data?.updatedAt, item.linkOfficer, history.data, context.data?.balances, context.data?.team, context.data?.holidays, ledger.data, evidence.data])
  const reviewed = reviewReady && reviewedStamp === reviewStamp
  const data = application.data
  const blocked = item.linkOfficer.blockedReason != null
  const active = !completed && (!isLeave || (!!data && !application.isError && data.status === 'PENDING_APPROVAL'))
  const allowed = { forward: item.canForward, sanction: item.canSanction, reject: item.canReject }
  const canSubmit = reviewed && active && allowed[action] && (action === 'reject' || !blocked)
  const decision = useMutation({
    mutationFn: async () => {
      const endpoint = isLeave ? `/v1/leaves/${item.id}/${action}` : `/station-leave/${item.id}/${action === 'forward' ? 'recommend' : action}`
      return (await apiClient.post(endpoint, { remarks: remarks.trim() || null })).data
    },
    onSuccess: () => {
      setCompleted(action === 'sanction' ? 'Sanctioned' : action === 'forward' ? 'Forwarded' : 'Rejected')
      setConfirmation(false)
      // The decision can end the current officer's access to assignee-only review data.
      for (const queryKey of [['workbench-track-record', item.id], ['leave-review-context', item.id], ['leave-evidence', item.id]]) {
        void client.invalidateQueries({ queryKey, refetchType: 'none' })
      }
      for (const queryKey of [['leave-workbench-inbox'], ['leave-workbench-counts'], ['leave-workbench-calendar'], ['leave-workbench-outbox'], ['leave-sanctions-history'], ['leave-application', item.id], ['leave-routing-history', item.id]]) void client.invalidateQueries({ queryKey })
    },
    onError: () => { setConfirmation(false) },
    onSettled: () => { submitting.current = false },
  })
  function review() {
    if (!canSubmit || decision.isPending) return
    if (action === 'reject' && !remarks.trim()) { setValidation('Enter a reason for rejection.'); input.current?.focus(); return }
    setValidation(''); decision.reset(); setConfirmation(true)
  }
  function submit() {
    if (!canSubmit || submitting.current || decision.isPending) return
    submitting.current = true; decision.mutate()
  }
  const reason = data?.reason ?? item.reason
  const status = completed ?? (data ? data.status.replace(/_/g, ' ') : item.workflowStage.replace(/_/g, ' '))
  const initials = item.applicantName.split(/\s+/).slice(0, 2).map(part => part[0]).join('')
  const historySteps = [...(history.data ?? [])].sort((a, b) => a.createdAt.localeCompare(b.createdAt) || a.id - b.id)
  return <ReviewDialog wide title="Leave application review" onClose={onClose} locked={decision.isPending}>
    <div className="shrink-0 border-b border-slate-200 bg-white px-5 py-4 sm:px-7"><div className="flex flex-wrap items-center justify-between gap-2"><p className="font-semibold">{item.applicationNumber} <span className="ml-2 text-xs font-normal text-slate-500">Submitted {formatDate(item.submittedAt)}</span></p><Badge tone={completed ? 'success' : 'warning'}>{status}</Badge></div><p className="mt-1 text-xs text-slate-500">Current authority: {item.currentAuthority?.name ?? 'Unavailable'}{item.currentAuthority?.designation ? ` · ${item.currentAuthority.designation}` : ''}</p></div>
    <div className="min-h-0 flex-1 overflow-y-auto">
      <details className="border-b border-slate-200 px-5 py-3 sm:px-7">
        <summary className="cursor-pointer text-sm font-semibold text-brand-forest">Refer to leave calendar</summary>
        <div className="mt-3"><LeaveWorkbenchCalendar initialDate={item.startDate} /></div>
      </details>
      <div className="grid grid-cols-2 gap-4 border-b border-slate-200 bg-emerald-50/50 p-5 sm:grid-cols-4 sm:px-7">{[['Leave type', item.leaveTypeName], ['Requested leave', `${item.totalDays} day(s)`], ['Route progress', `${item.routeSequence} of ${item.totalRouteSteps}`], ['Link Officer', item.linkOfficer.state.replace(/_/g, ' ')]].map(([label, value]) => <div key={label}><p className="text-[11px] uppercase tracking-wide text-slate-500">{label}</p><p className="mt-1 text-sm font-semibold">{value}</p></div>)}</div>
      <div className="grid items-start gap-5 p-5 sm:p-7 lg:grid-cols-[11fr_9fr]">
        <div className="space-y-5">
          {data && <CombinedLeaveBreakdown application={data} />}
          <Section title="Applicant" icon={<Users size={18} />}><div className="flex items-center gap-3"><span className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl bg-brand-forest text-lg font-semibold text-white">{initials}</span><div><p className="font-semibold">{item.applicantName}</p><p className="text-xs text-slate-500">{item.applicantCode} · {item.applicantDesignation ?? 'Designation unavailable'}</p></div></div><dl className="mt-4 grid grid-cols-2 gap-3 text-sm"><div><dt className="text-xs text-slate-500">Department</dt><dd>{item.department ?? 'Unavailable'}</dd></div><div><dt className="text-xs text-slate-500">Office</dt><dd>{item.office ?? 'Unavailable'}</dd></div></dl></Section>
          <Section title="Application details" icon={<CalendarDays size={18} />}><div className="flex flex-wrap items-center justify-between gap-3"><Badge tone="neutral">{item.leaveTypeCode}</Badge><p><strong className="text-3xl text-brand-forest">{item.totalDays}</strong><span className="ml-2 text-sm text-slate-500">requested leave days</span></p></div><div className="mt-4 grid grid-cols-2 gap-3 rounded-xl bg-slate-50 p-4 text-sm"><div><p className="text-xs text-slate-500">From</p><strong>{formatDate(item.startDate)}</strong></div><div><p className="text-xs text-slate-500">Through</p><strong>{formatDate(item.endDate)}</strong></div></div><p className="mt-3 text-xs text-slate-500">{calendarDays(item.startDate, item.endDate)} calendar days · Session: {data?.leaveSession?.replace(/_/g, ' ') ?? (isLeave ? 'Unavailable' : 'Not applicable')}</p><h4 className="mt-5 text-xs font-semibold uppercase text-slate-500">Reason for leave</h4><p className="mt-2 whitespace-pre-wrap break-words text-sm leading-relaxed">{reason ? longReason || reason.length < 260 ? reason : `${reason.slice(0, 260)}…` : 'Not provided'}</p>{reason && reason.length >= 260 && <button className="mt-2 text-xs font-semibold text-brand-forest underline" aria-expanded={longReason} onClick={() => setLongReason(!longReason)}>{longReason ? 'Show less' : 'Show more'}</button>}{isLeave && application.isPending && <LoadingState label="Loading application details…" />}{application.isError && <><ErrorState message={describeApiError(application.error, 'Application details could not be loaded. Decisions are unavailable until refreshed.')} /><SecondaryButton onClick={() => void application.refetch()}>Retry application</SecondaryButton></>}</Section>
          <Section title="Duty cover & station leave" icon={<ShieldCheck size={18} />}><p className="font-medium">{item.linkOfficer.name ?? (item.linkOfficer.required ? 'No Link Officer designated' : 'Link Officer not required')}</p><div className="mt-2 flex flex-wrap gap-2"><Badge tone={blocked ? 'warning' : 'neutral'}>{item.linkOfficer.state.replace(/_/g, ' ')}</Badge>{item.linkOfficer.name && <Badge tone={item.linkOfficer.acknowledged ? 'success' : 'warning'}>{item.linkOfficer.acknowledged ? 'Acknowledged' : 'Awaiting acknowledgement'}</Badge>}</div>{blocked && <p className="mt-3 rounded-lg bg-amber-50 p-3 text-xs text-amber-900">Forwarding and sanction are blocked: {item.linkOfficer.blockedReason?.replace(/_/g, ' ')}. Rejection remains subject to your permissions.</p>}<p className="mt-3 text-xs text-slate-500">Link Officer duty cover is separate from the sanction route.</p>{isLeave && active && <div className="mt-3"><SecondaryButton disabled={decision.isPending} onClick={() => setShowLink(true)}>{item.linkOfficer.name ? 'Change Link Officer' : 'Select Link Officer'}</SecondaryButton></div>}<div className="mt-4 border-t border-slate-100 pt-4 text-sm">{isLeave ? data ? <><p>Station leave requested: {data.outstationIntent ? 'Yes' : 'No'}</p>{data.outstationIntent && <><p className="mt-2 break-words">Address: {data.outstationAddress ?? 'Not provided'}</p><p className="mt-1">Contact: {data.outstationContact ?? 'Not provided'}</p></>}</> : <p>Outstation details unavailable.</p> : <><p className="break-words">Destination: {item.stationAddress ?? 'Not provided'}</p><p className="mt-1">Contact: {item.stationContact ?? 'Not provided'}</p></>}</div></Section>
          <Section title="Workflow audit trail" icon={<Clock size={18} />}>
            {isLeave && history.isPending && <LoadingState label="Loading audit trail…" />}{isLeave && history.isError && <><ErrorState message="Audit history could not be loaded." /><SecondaryButton onClick={() => void history.refetch()}>Retry audit history</SecondaryButton></>}
            {historySteps.length > 0 && <ol className="ml-2 space-y-4 border-l border-slate-200 pl-5">{historySteps.map(step => <li key={step.id}><details><summary className="cursor-pointer text-sm font-semibold">{step.actionType.replace(/_/g, ' ')}<span className="mt-1 block text-xs font-normal text-slate-500">{step.actionByName} · {new Date(step.createdAt).toLocaleString('en-IN', { timeZone: 'Asia/Kolkata' })} IST</span></summary><div className="mt-2 rounded-lg bg-slate-50 p-3 text-xs"><p>Designation: {step.actionByDesignation ?? 'Unavailable'}</p>{step.forwardedToName && <p className="mt-1">To: {step.forwardedToName}</p>}<p className="mt-1 whitespace-pre-wrap">Remarks: {step.remarks || 'None supplied'}</p></div></details></li>)}</ol>}
            {isLeave && history.data?.length === 0 && <p className="text-xs text-slate-500">No recorded audit events are available.</p>}<details className="mt-4 border-t border-slate-100 pt-3" open={!isLeave}><summary className="cursor-pointer text-xs font-semibold">Frozen proper-channel route</summary><ol className="mt-3 space-y-3">{item.frozenRoute.map(step => <li key={step.sequence} className="text-xs"><strong>{step.sequence}. {step.name}</strong><p className="text-slate-500">{step.designation ?? 'Designation unavailable'} · {step.stepType.replace(/_/g, ' ')} · {step.status.replace(/_/g, ' ')}</p></li>)}</ol></details>
          </Section>
        </div>
        <div className="space-y-5">
          {isLeave && data && !completed && <Section title="Decision context" icon={<Users size={18} />}><LeaveReviewContextPanel applicationId={item.id} startDate={item.startDate} endDate={item.endDate} /></Section>}
          {isLeave && data && <Section title="Policy, evidence & leave account" icon={<ShieldCheck size={18} />}><LeaveDecisionSupport application={data} showAvailabilityMessage={false} /></Section>}
          {!isLeave && <Section title="Station leave context" icon={<ShieldCheck size={18} />}><p className="text-sm text-slate-600">Station leave is processed separately from leave entitlement. Link Officer assignment is not applicable.</p>{item.linkedLeaveApplicationId && <p className="mt-3 text-sm">Linked leave application: #{item.linkedLeaveApplicationId}</p>}</Section>}
          <section ref={panel} className="rounded-2xl border border-emerald-200 bg-white p-5 shadow-sm"><h3 className="text-sm font-semibold">Workflow decision</h3><p className="mt-2 text-xs text-slate-500">Decisions are recorded against this application and its proper-channel route.</p>
            {!completed && <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 p-4"><h4 className="text-sm font-semibold text-amber-950">Review required before a decision</h4><p className="mt-2 text-xs text-amber-900">Check the applicant and dates, reason, duty cover and route, balances, calendar context and supporting evidence above.</p>{!reviewReady && <p role="status" className="mt-2 text-xs text-amber-900">All required review information must load successfully before actions are available. Use the retry controls on any failed section.</p>}<div className="mt-3"><SecondaryButton disabled={decision.isPending} onClick={() => { if (isLeave) { void application.refetch(); void history.refetch(); void context.refetch(); void ledger.refetch(); if (data?.accountingMode) void evidence.refetch() } }}>Refresh review information</SecondaryButton></div><label className="mt-3 flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={reviewed} disabled={!reviewReady || decision.isPending} onChange={event => setReviewedStamp(event.target.checked ? reviewStamp : '')} /><span>I have reviewed the application details, leave account, evidence and routing information.</span></label></div>}
            {completed ? <p role="status" className="mt-4 rounded-lg bg-emerald-50 p-4 text-sm text-emerald-900">{completed} successfully. The inbox and audit trail have been refreshed.</p> : <><div role="group" aria-label="Choose workflow action" className="mt-4 flex flex-wrap gap-2">{(['forward', 'sanction', 'reject'] as SanctionAction[]).filter(key => allowed[key]).map(key => <button key={key} disabled={!reviewed || decision.isPending || (key !== 'reject' && blocked)} aria-pressed={key === action} onClick={() => { setAction(key); setValidation(''); decision.reset() }} className={`rounded-lg border px-3 py-2 text-xs font-semibold ${key === action ? 'border-brand-forest bg-emerald-50 text-brand-forest' : 'border-slate-200'}`}>{labels[key]}</button>)}</div>{!Object.values(allowed).some(Boolean) && <p className="mt-3 text-sm text-slate-500">No actions are available for this assignment.</p>}{action === 'forward' && <div className="mt-4 rounded-lg bg-blue-50 p-3 text-xs text-blue-900"><p>Next authority · frozen proper-channel route</p><strong className="mt-1 block">{item.nextAuthority?.name ?? 'Resolved by the server'}</strong>{item.nextAuthority?.designation}</div>}<label htmlFor="leave-decision-remarks" className="mt-4 block text-xs font-semibold">Remarks {action === 'reject' ? '(required)' : '(optional)'}</label><textarea ref={input} id="leave-decision-remarks" rows={4} maxLength={2000} value={remarks} disabled={decision.isPending} aria-invalid={!!validation} aria-describedby={validation ? 'leave-decision-validation' : undefined} onChange={event => { setRemarks(event.target.value); setValidation('') }} className="mt-2 w-full rounded-lg border border-slate-300 p-3 text-sm" placeholder="Record your review remarks…" /><div className="mt-2 flex flex-wrap gap-2">{suggestions[action].map(text => <button key={text} disabled={decision.isPending} onClick={() => setRemarks(value => `${value}${value ? '\n' : ''}${text}`.slice(0, 2000))} className="rounded-full border border-slate-200 px-3 py-1.5 text-xs text-slate-600">{text}</button>)}</div><p className="mt-2 text-xs text-slate-500">Only use a remark if it reflects your own review.</p>{validation && <p id="leave-decision-validation" role="alert" className="mt-3 text-xs text-red-700">{validation}</p>}{decision.isError && <div className="mt-3"><ErrorState message={describeApiError(decision.error, 'The decision could not be recorded. Your remarks have been preserved. Refresh the inbox if the assignment has changed.')} /></div>}{isLeave && data && data.status !== 'PENDING_APPROVAL' && <p className="mt-3 text-xs text-amber-900">This application is no longer pending approval. Close this review and refresh the inbox.</p>}<div className="mt-4"><PrimaryButton onClick={review} disabled={!canSubmit || decision.isPending}>Review {labels[action].toLowerCase()}</PrimaryButton></div><p className="mt-4 text-xs text-slate-500">Send back is not available in the current workflow.</p></>}
          </section>
        </div>
      </div>
    </div>
    <footer className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-t border-slate-200 bg-white px-5 py-3 sm:px-7"><p className="text-xs text-slate-500">{item.applicationNumber} · {item.applicantName}</p><div className="flex flex-wrap gap-2"><SecondaryButton disabled={decision.isPending} onClick={() => panel.current?.scrollIntoView({ block: 'start' })}>Decision panel</SecondaryButton>{completed ? <PrimaryButton onClick={onClose}>Done</PrimaryButton> : <PrimaryButton disabled={!canSubmit || decision.isPending} onClick={review}>{decision.isPending ? 'Submitting…' : `Continue with ${labels[action].toLowerCase()}`}<ArrowRight size={14} /></PrimaryButton>}</div></footer>
    {confirmation && <ReviewDialog title={`Confirm ${labels[action].toLowerCase()}`} onClose={() => setConfirmation(false)} locked={decision.isPending}><div className="overflow-auto p-5"><p className="text-sm">{labels[action]} {item.applicationNumber} for <strong>{item.applicantName}</strong>?</p><p className="mt-2 text-sm text-slate-500">{item.leaveTypeCode} · {formatDate(item.startDate)}–{formatDate(item.endDate)} · {item.totalDays} day(s)</p>{action === 'forward' && <p className="mt-3 text-sm">Next authority: {item.nextAuthority?.name ?? 'Resolved by the server'}</p>}<p className="my-4 whitespace-pre-wrap break-words rounded-lg bg-slate-50 p-3 text-sm">{remarks.trim() || 'No remarks supplied.'}</p><div className="flex justify-end gap-2"><SecondaryButton disabled={decision.isPending} onClick={() => setConfirmation(false)}>Keep reviewing</SecondaryButton><PrimaryButton disabled={decision.isPending || !canSubmit} onClick={submit}>{decision.isPending ? 'Submitting…' : labels[action]}</PrimaryButton></div><p role="status" className="mt-3 text-xs">{decision.isPending ? 'Recording decision…' : ''}</p></div></ReviewDialog>}
    {showLink && <LinkOfficerDialog application={{ id: item.id, applicantName: item.applicantName, applicantCode: item.applicantCode, startDate: item.startDate, endDate: item.endDate, totalDays: item.totalDays }} current={item.linkOfficer} onClose={() => setShowLink(false)} />}
  </ReviewDialog>
}





