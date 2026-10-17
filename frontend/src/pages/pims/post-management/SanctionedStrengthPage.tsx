import { useEffect, useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { SanctionedGroupForm } from './SanctionedGroupForm'
import type {
  SanctionedStrengthGroupResponse,
  SanctionedStrengthRequestResponse,
  SanctionedGroupStatus,
  SanctionedGroupRequestStatus,
} from '../../../types/api'

interface PageResponse<T> {
  content: T[]
  totalElements: number
  totalPages: number
}

const STATUS_BADGE: Record<SanctionedGroupStatus, string> = {
  ACTIVE: 'bg-green-100 text-green-800',
  INACTIVE: 'bg-slate-100 text-slate-600',
}

const REQUEST_STATUS_BADGE: Record<SanctionedGroupRequestStatus, string> = {
  SUBMITTED: 'bg-yellow-100 text-yellow-800',
  APPROVED: 'bg-green-100 text-green-800',
  REJECTED: 'bg-red-100 text-red-800',
  WITHDRAWN: 'bg-slate-100 text-slate-600',
  RETURNED: 'bg-orange-100 text-orange-800',
}

const formatDate = (value?: string | null) => {
  if (!value) return '—'
  const [year, month, day] = value.slice(0, 10).split('-')
  return year && month && day ? `${day}-${month}-${year}` : '—'
}

const formatDateTime = (value?: string | null) => {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  const parts = new Intl.DateTimeFormat('en-GB', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false }).formatToParts(date)
  const part = (type: string) => parts.find(p => p.type === type)?.value ?? ''
  return `${part('day')}-${part('month')}-${part('year')} ${part('hour')}:${part('minute')}`
}

export function SanctionedStrengthPage() {
  const { hasPermission } = useAuth()
  const [groups, setGroups] = useState<SanctionedStrengthGroupResponse[]>([])
  const [requests, setRequests] = useState<SanctionedStrengthRequestResponse[]>([])
  const [loadingGroups, setLoadingGroups] = useState(true)
  const [loadingRequests, setLoadingRequests] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [activeTab, setActiveTab] = useState<'groups' | 'requests'>('groups')
  const [creating, setCreating] = useState(false)
  const [notice, setNotice] = useState('')
  const [review, setReview] = useState<{ request: SanctionedStrengthRequestResponse; action: string } | null>(null)
  const [reviewRemarks, setReviewRemarks] = useState('')
  const [reviewBusy, setReviewBusy] = useState(false)

  const loadGroups = () => {
    setLoadingGroups(true)
    apiClient
      .get<PageResponse<SanctionedStrengthGroupResponse>>(
        '/v1/post-management/sanctioned-strength/groups?size=1000',
      )
      .then((r) => setGroups(r.data.content))
      .catch(() => setError('Failed to load sanctioned scale groups.'))
      .finally(() => setLoadingGroups(false))
  }

  const loadRequests = () => {
    setLoadingRequests(true)
    apiClient
      .get<PageResponse<SanctionedStrengthRequestResponse>>(
        '/v1/post-management/sanctioned-strength/requests?size=1000',
      )
      .then((r) => setRequests(r.data.content))
      .catch(() => setError('Failed to load sanctioned-strength requests.'))
      .finally(() => setLoadingRequests(false))
  }

  useEffect(() => {
    loadGroups()
    loadRequests()
  }, [])

  const reviewScope = review?.request.proposedDepartmentName ?? review?.request.proposedRoName ?? review?.request.proposedDpcName ?? 'Organisation-wide'
  const reviewScaleIds = review?.request.proposedGradeScaleIds ?? []
  const underProcess = (status: SanctionedGroupRequestStatus) => status === 'SUBMITTED' || status === 'RETURNED'
  const relatedGroups = review ? groups.filter(group =>
    group.id !== review.request.targetGroupId && (
      (review.request.proposedDepartmentId != null && group.departmentId === review.request.proposedDepartmentId)
      || (review.request.proposedRoId != null && group.roId === review.request.proposedRoId)
      || (review.request.proposedDpcId != null && group.dpcId === review.request.proposedDpcId)
      || group.gradeScales.some(scale => reviewScaleIds.includes(scale.id))
    ),
  ).slice(0, 6) : []
  const cumulativeStrength = (kind: 'TOTAL' | 'DEPARTMENT' | 'RO' | 'DPC') => {
    if (!review) return { approved: 0, pending: 0 }
    const matchesRequest = (request: SanctionedStrengthRequestResponse) => kind === 'TOTAL'
      || kind === 'DEPARTMENT' && request.proposedDepartmentId === review.request.proposedDepartmentId && review.request.proposedDepartmentId != null
      || kind === 'RO' && request.proposedRoId === review.request.proposedRoId && review.request.proposedRoId != null
      || kind === 'DPC' && request.proposedDpcId === review.request.proposedDpcId && review.request.proposedDpcId != null
    const matchesGroup = (group: SanctionedStrengthGroupResponse) => kind === 'TOTAL'
      || kind === 'DEPARTMENT' && group.departmentId === review.request.proposedDepartmentId && review.request.proposedDepartmentId != null
      || kind === 'RO' && group.roId === review.request.proposedRoId && review.request.proposedRoId != null
      || kind === 'DPC' && group.dpcId === review.request.proposedDpcId && review.request.proposedDpcId != null
    return {
      approved: groups.filter(matchesGroup).reduce((total, group) => total + group.sanctionedNumber, 0),
      pending: requests.filter(request => underProcess(request.status) && matchesRequest(request)).reduce((total, request) => total + (request.proposedSanctionedNumber ?? 0), 0),
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-lg font-semibold text-slate-800">
            Establishment: Sanctioned Scale Groups
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Approved sanctioned capacity per cadre/scope, spanning one or more grade scales.
            Individual posts are assigned to approved groups separately.
          </p>
        </div>
        <button
          onClick={() => { loadGroups(); loadRequests() }}
          className="rounded border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50"
        >
          Refresh
        </button>
      </div>

      <div className="grid gap-3 rounded-xl border border-slate-200 bg-slate-50 p-4 text-sm text-slate-700 md:grid-cols-3">
        <div><p className="font-semibold text-slate-900">1. Create a request</p><p className="mt-1 text-xs leading-5 text-slate-500">Record the sanctioned capacity, effective date, order reference and permitted scale combinations.</p></div>
        <div><p className="font-semibold text-slate-900">2. Independent review</p><p className="mt-1 text-xs leading-5 text-slate-500">A separate authorised checker approves, returns or rejects the submitted request.</p></div>
        <div><p className="font-semibold text-slate-900">3. Use the approved group</p><p className="mt-1 text-xs leading-5 text-slate-500">After approval, the group is available for post assignment. It does not create posts by itself.</p></div>
      </div>

      {hasPermission('POST_ESTABLISHMENT_SUBMIT') && !creating && <button className="rounded bg-green-800 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:opacity-90" onClick={() => setCreating(true)}>Create sanctioned strength request</button>}
      {creating && <SanctionedGroupForm onCancel={() => setCreating(false)} onSubmitted={() => {
        setCreating(false); setNotice('Group request submitted. It will appear under Approved Groups after independent approval.'); setActiveTab('requests'); loadRequests()
      }} />}
      {notice && <p role="status" className="text-green-800">{notice}</p>}
      {review && <form className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm" aria-label="Sanctioned strength approval" onSubmit={async e => {
        e.preventDefault(); setReviewBusy(true); setError(null)
        try {
          await apiClient.post(`/v1/post-management/sanctioned-strength/requests/${review.request.id}/${review.action}`, { expectedVersion: review.request.version, remarks: reviewRemarks.trim() })
          setReview(null); setNotice(`Request ${review.request.requestNumber} has been ${review.action === 'return' ? 'returned to the maker' : `${review.action}d`}.`); loadRequests(); loadGroups()
        } catch (err) { setError((err as { response?: { data?: { message?: string } } }).response?.data?.message || 'Review failed. Check permission, independent actor and request version.') }
        finally { setReviewBusy(false) }
      }}>
        <div className={`px-5 py-4 sm:px-6 ${review.action === 'approve' ? 'bg-green-50' : review.action === 'return' ? 'bg-amber-50' : 'bg-red-50'}`}>
          <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between"><div><p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Checker decision</p><h3 className="mt-1 text-base font-semibold text-slate-900">{review.action === 'approve' ? 'Approve sanctioned strength request' : review.action === 'return' ? 'Return request for correction' : 'Reject sanctioned strength request'}</h3><p className="mt-1 text-sm text-slate-600">Reviewing <span className="font-mono font-medium text-slate-800">{review.request.requestNumber}</span></p></div><span className={`w-fit rounded-full px-3 py-1 text-xs font-semibold ${review.action === 'approve' ? 'bg-green-100 text-green-800' : review.action === 'return' ? 'bg-amber-100 text-amber-800' : 'bg-red-100 text-red-800'}`}>{review.action === 'approve' ? 'Will activate after approval' : review.action === 'return' ? 'Maker action needed' : 'Final decision'}</span></div>
        </div>
        <div className="grid gap-5 p-5 sm:p-6 lg:grid-cols-[minmax(0,1fr)_18rem]">
          <div><section aria-labelledby="review-summary-heading"><h4 id="review-summary-heading" className="text-sm font-semibold text-slate-800">Request summary</h4><dl className="mt-3 grid gap-x-5 gap-y-3 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm sm:grid-cols-2"><div><dt className="text-xs text-slate-500">Proposed group</dt><dd className="mt-1 font-medium text-slate-800">{review.request.proposedGroupCode ?? review.request.targetGroupCode ?? 'New group'}</dd></div><div><dt className="text-xs text-slate-500">Title</dt><dd className="mt-1 font-medium text-slate-800">{review.request.proposedTitle ?? '—'}</dd></div><div><dt className="text-xs text-slate-500">Sanctioned strength</dt><dd className="mt-1 font-medium text-slate-800">{review.request.proposedSanctionedNumber ?? '—'}</dd></div><div><dt className="text-xs text-slate-500">Effective from</dt><dd className="mt-1 font-medium text-slate-800">{formatDate(review.request.proposedEffectiveFrom)}</dd></div><div><dt className="text-xs text-slate-500">Scope</dt><dd className="mt-1 font-medium text-slate-800">{reviewScope}</dd></div><div><dt className="text-xs text-slate-500">Sanction order / reference</dt><dd className="mt-1 font-medium text-slate-800">{review.request.proposedSourceReference ?? '—'}</dd></div><div><dt className="text-xs text-slate-500">Submitted by</dt><dd className="mt-1 font-medium text-slate-800">{review.request.submittedBy ?? '—'}</dd></div><div><dt className="text-xs text-slate-500">Created date & time</dt><dd className="mt-1 font-medium text-slate-800">{formatDateTime(review.request.createdAt)}</dd></div><div><dt className="text-xs text-slate-500">Submitted date & time</dt><dd className="mt-1 font-medium text-slate-800">{formatDateTime(review.request.submittedAt)}</dd></div><div><dt className="text-xs text-slate-500">Request type</dt><dd className="mt-1 font-medium text-slate-800">{review.request.requestType.replace('_', ' ')}</dd></div></dl></section>
          <section className="mt-5 rounded-lg border border-slate-200 p-4"><h4 className="text-sm font-semibold text-slate-800">Scale and designation check</h4><p className="mt-1 text-xs text-slate-500">Confirm that each permitted designation belongs to the requested scale and scope.</p><div className="mt-3 flex flex-wrap gap-2">{(review.request.proposedCombinations ?? []).length ? review.request.proposedCombinations.map(combo => <span key={`${combo.designationId}-${combo.gradeScaleId}`} className="rounded-md bg-blue-50 px-2.5 py-1 text-xs font-medium text-blue-800">{combo.designationTitle} · {combo.scaleCode}</span>) : (review.request.proposedGradeScales ?? []).map(scale => <span key={scale.id} className="rounded-md bg-blue-50 px-2.5 py-1 text-xs font-medium text-blue-800">{scale.scaleCode}</span>)}</div></section>
          <section className="mt-5 rounded-lg border border-slate-200 p-4"><div className="flex flex-wrap items-baseline justify-between gap-2"><div><h4 className="text-sm font-semibold text-slate-800">Cumulative sanctioned strength</h4><p className="mt-1 text-xs text-slate-500">Approved capacity and requests still under process across the sanctioned-strength register.</p></div><span className="text-xs text-slate-500">Under process = Submitted or Returned</span></div><div className="mt-3 overflow-x-auto"><table className="min-w-full text-left text-xs"><thead className="bg-slate-50 text-slate-600"><tr><th className="px-3 py-2 font-medium">Scope</th><th className="px-3 py-2 text-right font-medium">Approved</th><th className="px-3 py-2 text-right font-medium">Under process</th></tr></thead><tbody className="divide-y divide-slate-100">{(['TOTAL', 'DEPARTMENT', 'RO', 'DPC'] as const).map(kind => { const count = cumulativeStrength(kind); const label = kind === 'TOTAL' ? 'All scopes' : kind === 'DEPARTMENT' ? `Department: ${review.request.proposedDepartmentName ?? 'Not applicable'}` : kind === 'RO' ? `Regional office: ${review.request.proposedRoName ?? 'Not applicable'}` : `DPC: ${review.request.proposedDpcName ?? 'Not applicable'}`; return <tr key={kind}><td className="px-3 py-2 text-slate-700">{label}</td><td className="px-3 py-2 text-right font-semibold text-green-800">{count.approved}</td><td className="px-3 py-2 text-right font-semibold text-amber-800">{count.pending}</td></tr> })}</tbody></table></div></section>
          {relatedGroups.length > 0 && <section className="mt-5 rounded-lg border border-slate-200 p-4"><h4 className="text-sm font-semibold text-slate-800">Related approved groups</h4><p className="mt-1 text-xs text-slate-500">Groups sharing this request’s scope or grade scale. Use this as a comparison before deciding.</p><div className="mt-3 space-y-2">{relatedGroups.map(group => <div key={group.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md bg-slate-50 px-3 py-2 text-xs"><div><span className="font-mono font-semibold text-slate-800">{group.groupCode}</span><span className="ml-2 text-slate-700">{group.title}</span><span className="ml-2 text-slate-500">{group.departmentName ?? group.roName ?? group.dpcName ?? 'Organisation-wide'}</span></div><div className="flex items-center gap-2"><span className="font-semibold text-slate-800">{group.sanctionedNumber}</span><span className="text-slate-500">{group.gradeScales.map(scale => scale.scaleCode).join(', ')}</span></div></div>)}</div></section>}
          <section className="mt-5"><label htmlFor="review-remarks" className="block text-sm font-semibold text-slate-800">Decision remarks {review.action !== 'approve' ? <span className="text-red-700">*</span> : <span className="font-normal text-slate-500">(Optional)</span>}</label><p className="mt-1 text-xs leading-5 text-slate-500">{review.action === 'approve' ? 'Optional: record any approval note for the audit trail.' : review.action === 'return' ? 'Required: explain exactly what the maker must correct before resubmitting.' : 'Required: record the reason for rejecting this request.'}</p><textarea id="review-remarks" required={review.action !== 'approve'} value={reviewRemarks} onChange={e => setReviewRemarks(e.target.value)} rows={4} maxLength={2000} placeholder={review.action === 'approve' ? 'Optional approval note' : review.action === 'return' ? 'Example: Please confirm the effective date against order reference…' : 'State the reason for rejection'} className="mt-2 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm outline-none transition focus:border-brand-forest focus:ring-2 focus:ring-brand-forest/20" /></section>
          <div className="mt-5 flex flex-col-reverse gap-3 border-t border-slate-100 pt-5 sm:flex-row sm:justify-end"><button type="button" disabled={reviewBusy} onClick={() => setReview(null)} className="rounded-md px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-100">Cancel review</button><button disabled={reviewBusy} className={`rounded-md px-4 py-2 text-sm font-semibold text-white shadow-sm disabled:cursor-not-allowed disabled:opacity-60 ${review.action === 'approve' ? 'bg-green-700 hover:bg-green-800' : review.action === 'return' ? 'bg-amber-700 hover:bg-amber-800' : 'bg-red-700 hover:bg-red-800'}`}>{reviewBusy ? 'Saving decision…' : `Confirm ${review.action}`}</button></div></div>
          <aside className="h-fit rounded-lg border border-blue-100 bg-blue-50/60 p-4 text-xs leading-5 text-slate-700"><h4 className="text-sm font-semibold text-slate-900">Decision guide</h4><div className="mt-3 space-y-3"><div><p className="font-semibold text-slate-800">Approve</p><p>Use only when the sanction, scope, strength and permitted combinations are complete and correct. The group becomes available after approval.</p></div><div><p className="font-semibold text-slate-800">Return</p><p>Use when the maker can correct the request. Give a specific correction instruction; remarks are required.</p></div><div><p className="font-semibold text-slate-800">Reject</p><p>Use when the request cannot proceed. Record the decision reason; remarks are required.</p></div><div><p className="font-semibold text-slate-800">Before deciding</p><p>Check the sanction order, effective date, shared strength and the requested scale combinations. You cannot approve your own request.</p></div></div></aside>
        </div>
      </form>}

      {error && (
        <div className="rounded border border-red-200 bg-red-50 p-3 text-sm text-red-700">{error}</div>
      )}

      {/* Tabs */}
      <div className="flex gap-2 border-b border-slate-200">
        {(['groups', 'requests'] as const).map((tab) => (
          <button
            key={tab}
            onClick={() => setActiveTab(tab)}
            className={`border-b-2 px-4 py-2 text-sm font-medium transition-colors ${
              activeTab === tab
                ? 'border-brand-forest text-brand-forest'
                : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab === 'groups' ? `Approved Groups (${groups.length})` : `Requests (${requests.length})`}
          </button>
        ))}
      </div>

      {/* Approved groups table */}
      {activeTab === 'groups' && (
        <div>
          {loadingGroups ? (
            <div className="py-8 text-center text-sm text-slate-400">Loading groups…</div>
          ) : groups.length === 0 ? (
            <div className="rounded border border-slate-100 bg-slate-50 py-10 text-center text-sm text-slate-400">
              No sanctioned scale groups have been approved yet.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-sm" aria-label="Sanctioned scale groups">
                <thead className="bg-slate-50">
                  <tr>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Code</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Title</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Cadre</th>
                    <th className="px-4 py-2 text-right font-medium text-slate-600">Sanctioned</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Effective From</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Scope</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Grade Scales</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {groups.map((g) => (
                    <tr key={g.id} className="hover:bg-slate-50">
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{g.groupCode}</td>
                      <td className="px-4 py-2 text-slate-800">{g.title}</td>
                      <td className="px-4 py-2 text-slate-600">{g.cadre}</td>
                      <td className="px-4 py-2 text-right font-semibold text-slate-800">
                        {g.sanctionedNumber}
                      </td>
                      <td className="px-4 py-2 text-slate-600">{g.effectiveFrom}</td>
                      <td className="px-4 py-2 text-slate-600">
                        {g.departmentName ?? g.roName ?? g.dpcName ?? 'Org-wide'}
                      </td>
                      <td className="px-4 py-2">
                        {g.gradeScales.length === 0 ? (
                          <span className="text-slate-400">—</span>
                        ) : (
                          <div className="flex flex-wrap gap-1">
                            {g.gradeScales.map((s) => (
                              <span
                                key={s.id}
                                className="rounded bg-blue-50 px-1.5 py-0.5 text-xs text-blue-700"
                              >
                                {s.scaleCode}
                              </span>
                            ))}
                          </div>
                        )}
                      </td>
                      <td className="px-4 py-2">
                        <span
                          className={`rounded px-2 py-0.5 text-xs font-medium ${STATUS_BADGE[g.status]}`}
                        >
                          {g.status}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {/* Requests table */}
      {activeTab === 'requests' && (
        <div>
          {loadingRequests ? (
            <div className="py-8 text-center text-sm text-slate-400">Loading requests…</div>
          ) : requests.length === 0 ? (
            <div className="rounded border border-slate-100 bg-slate-50 py-10 text-center text-sm text-slate-400">
              No sanctioned-strength requests found.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-sm" aria-label="Sanctioned strength requests">
                <thead className="bg-slate-50">
                  <tr>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Request #</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Type</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Target Group</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Proposed Title</th>
                    <th className="px-4 py-2 text-right font-medium text-slate-600">Proposed #</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Submitted By</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Status</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Return Reason</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {requests.map((r) => (
                    <tr key={r.id} className="hover:bg-slate-50">
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{r.requestNumber}</td>
                      <td className="px-4 py-2 text-slate-600">{r.requestType.replace('_', ' ')}</td>
                      <td className="px-4 py-2 font-mono text-xs text-slate-600">
                        {r.targetGroupCode ?? '—'}
                      </td>
                      <td className="px-4 py-2 text-slate-800">{r.proposedTitle ?? '—'}</td>
                      <td className="px-4 py-2 text-right text-slate-800">
                        {r.proposedSanctionedNumber != null ? r.proposedSanctionedNumber : '—'}
                      </td>
                      <td className="px-4 py-2 text-slate-600">{r.submittedBy ?? '—'}</td>
                      <td className="px-4 py-2">
                        <span
                          className={`rounded px-2 py-0.5 text-xs font-medium ${REQUEST_STATUS_BADGE[r.status]}`}
                        >
                          {r.status}
                        </span>
                      </td>
                      <td className="px-4 py-2 text-sm text-slate-600">
                        {r.status === 'RETURNED' ? (
                          <span className="text-orange-700">{r.reviewRemarks ?? '—'}</span>
                        ) : '—'}
                      </td>
                      <td className="px-4 py-2">
                        {r.status === 'SUBMITTED' && hasPermission('POST_ESTABLISHMENT_APPROVE') && <div className="flex min-w-48 flex-wrap gap-1.5">{['approve', 'return', 'reject'].map(action => <button key={action} className={`rounded-md border px-2.5 py-1.5 text-xs font-semibold transition ${action === 'approve' ? 'border-green-200 bg-green-50 text-green-800 hover:bg-green-100' : action === 'return' ? 'border-amber-200 bg-amber-50 text-amber-800 hover:bg-amber-100' : 'border-red-200 bg-red-50 text-red-800 hover:bg-red-100'}`} onClick={() => { setReview({ request: r, action }); setReviewRemarks('') }}>{action === 'approve' ? 'Approve' : action === 'return' ? 'Return' : 'Reject'}</button>)}</div>}
                        {r.status === 'RETURNED' && hasPermission('POST_ESTABLISHMENT_SUBMIT') && (
                          <button
                            onClick={() =>
                              apiClient
                                .post(`/v1/post-management/sanctioned-strength/requests/${r.id}/resubmit`)
                                .then(() => loadRequests())
                                .catch(() => setError('Resubmit failed.'))
                            }
                            className="rounded border border-slate-300 px-2 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
                          >
                            Resubmit
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
