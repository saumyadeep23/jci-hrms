import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  PrimaryButton,
  SecondaryButton,
} from '../../../components/common/ui'
import { FormErrorBanner } from '../../../components/common/FormErrorBanner'
import { PostBusinessSelector } from '../../../components/pims/PostBusinessSelector'
import { describeApiErrorList } from '../../../lib/apiError'
import { formatPostShort, postCodeOf } from '../../../lib/postManagementLabels'
import type { Page, PostLookupResult, ReconciliationRequestResponse } from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'

const targetPostLabel = (req: ReconciliationRequestResponse) =>
  formatPostShort({ title: req.targetPostTitle, businessPostCode: req.targetBusinessPostCode, postCode: req.targetPostCode })

const STATUS_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  HOLD_APPROVED: 'neutral',
  HOLD_REJECTED: 'danger',
  CLEARANCE_SUBMITTED: 'warning',
  CLEARED: 'success',
  WITHDRAWN: 'neutral',
}

export function ReconciliationHoldsPage() {
  const { me } = useAuth()
  const perms = me?.permissions ?? []
  const queryClient = useQueryClient()

  const canSubmit = perms.includes('POST_REQUEST_SUBMIT')

  const [statusFilter, setStatusFilter] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [activeRequest, setActiveRequest] = useState<ReconciliationRequestResponse | null>(null)
  const [showNewDraft, setShowNewDraft] = useState(false)
  const [actionForm, setActionForm] = useState({ remarks: '', clearanceReference: '', approvedCorrectionDetails: '' })

  const [newDraftPost, setNewDraftPost] = useState<PostLookupResult | null>(null)
  const [holdForm, setHoldForm] = useState({
    discrepancySummary: '',
    sourceDocRefs: '',
    requestedEffectiveDate: '',
  })

  const listQuery = useQuery({
    queryKey: ['pm-recon', statusFilter, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<ReconciliationRequestResponse>>('/v1/recon-requests', {
          params: { status: statusFilter || undefined, page: pageIndex, size: 20 },
        })
      ).data,
  })

  const createDraftMutation = useMutation({
    mutationFn: async () =>
      (
        await apiClient.post<ReconciliationRequestResponse>('/v1/recon-requests', {
          // The internal id comes only from the seat the user picked in the business selector.
          targetPostId: newDraftPost!.id,
        })
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-recon'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setShowNewDraft(false)
      setNewDraftPost(null)
      setActiveRequest(data)
    },
  })

  const submitHoldMutation = useMutation({
    mutationFn: async (id: number) =>
      (
        await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/submit-hold`, {
          discrepancySummary: holdForm.discrepancySummary,
          sourceDocRefs: holdForm.sourceDocRefs,
          requestedEffectiveDate: holdForm.requestedEffectiveDate,
        })
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-recon'] })
      setActiveRequest(data)
      setHoldForm({ discrepancySummary: '', sourceDocRefs: '', requestedEffectiveDate: '' })
    },
  })

  const submitClearanceMutation = useMutation({
    mutationFn: async (id: number) =>
      (
        await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/submit-clearance`, {
          clearanceReference: actionForm.clearanceReference,
          approvedCorrectionDetails: actionForm.approvedCorrectionDetails,
        })
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-recon'] })
      setActiveRequest(data)
    },
  })

  const withdrawMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/withdraw`))
        .data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-recon'] })
      setActiveRequest(data)
    },
  })

  function statusLabel(status: string) {
    const labels: Record<string, string> = {
      DRAFT: 'Draft',
      SUBMITTED: 'Hold Submitted',
      HOLD_APPROVED: 'Hold Approved (Frozen)',
      HOLD_REJECTED: 'Hold Rejected',
      CLEARANCE_SUBMITTED: 'Clearance Submitted',
      CLEARED: 'Cleared',
      WITHDRAWN: 'Withdrawn',
    }
    return labels[status] ?? status
  }

  return (
    <PostManagementLayout>
      <PageHeader
        title="Reconciliation & Holds"
        description="Manage audit-hold and clearance workflows for frozen sanctioned posts."
        actions={
          canSubmit ? (
            <PrimaryButton onClick={() => setShowNewDraft(true)}>+ New Hold Request</PrimaryButton>
          ) : null
        }
      />

      {showNewDraft && canSubmit && (
        <Card className="mb-4">
          <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
            New Hold Request Draft
          </p>
          <form
            className="space-y-3"
            onSubmit={(e) => {
              e.preventDefault()
              createDraftMutation.mutate()
            }}
          >
            {createDraftMutation.isError && (
              <FormErrorBanner
                title="Could not create draft"
                errors={describeApiErrorList(createDraftMutation.error, 'Could not create draft.')}
              />
            )}
            <PostBusinessSelector
              label="Target Post"
              purpose="RECON_HOLD"
              required
              value={newDraftPost}
              onChange={setNewDraftPost}
            />
            <div className="flex gap-2">
              <PrimaryButton
                type="submit"
                disabled={createDraftMutation.isPending || newDraftPost === null}
              >
                Create Draft
              </PrimaryButton>
              <SecondaryButton onClick={() => { setShowNewDraft(false); setNewDraftPost(null) }}>Cancel</SecondaryButton>
            </div>
          </form>
        </Card>
      )}

      {/* Detail panel for selected request */}
      {activeRequest && (
        <Card className="mb-4">
          <div className="mb-3 flex items-center justify-between">
            <div>
              <span className="font-mono text-sm font-semibold text-slate-700">
                {activeRequest.requestNumber}
              </span>
              <span className="ml-2">
                <Badge tone={STATUS_TONE[activeRequest.status] ?? 'neutral'}>
                  {statusLabel(activeRequest.status)}
                </Badge>
              </span>
            </div>
            <SecondaryButton onClick={() => setActiveRequest(null)} className="py-1 text-xs">
              Close
            </SecondaryButton>
          </div>

          <div className="mb-3 grid grid-cols-2 gap-4 text-xs sm:grid-cols-3">
            <div>
              <p className="text-slate-500">Target Post</p>
              <p className="font-medium">{targetPostLabel(activeRequest)}</p>
            </div>
            <div>
              <p className="text-slate-500">Freeze Reason</p>
              <p className="font-medium">{activeRequest.freezeReason}</p>
            </div>
            {activeRequest.discrepancySummary && (
              <div className="col-span-2">
                <p className="text-slate-500">Discrepancy Summary</p>
                <p>{activeRequest.discrepancySummary}</p>
              </div>
            )}
          </div>

          {/* Timeline */}
          <div className="mb-3 space-y-1.5 border-l-2 border-slate-200 pl-3 text-xs">
            {activeRequest.submittedAt && (
              <TimelineEntry actor={activeRequest.submittedBy} at={activeRequest.submittedAt} event="Hold submitted" />
            )}
            {activeRequest.holdReviewedAt && (
              <TimelineEntry actor={activeRequest.holdReviewedBy} at={activeRequest.holdReviewedAt}
                event={activeRequest.status === 'HOLD_REJECTED' ? 'Hold rejected' : 'Hold approved — post FROZEN'}
                remarks={activeRequest.holdReviewRemarks} />
            )}
            {activeRequest.clearanceSubmittedAt && (
              <TimelineEntry actor={activeRequest.clearanceSubmittedBy} at={activeRequest.clearanceSubmittedAt} event="Clearance submitted" />
            )}
            {activeRequest.clearanceReviewedAt && (
              <TimelineEntry actor={activeRequest.clearanceReviewedBy} at={activeRequest.clearanceReviewedAt}
                event={activeRequest.status === 'CLEARED' ? 'Clearance approved — post unfrozen' : 'Clearance rejected'}
                remarks={activeRequest.clearanceReviewRemarks} />
            )}
          </div>

          {/* Maker actions */}
          {canSubmit && activeRequest.status === 'DRAFT' && (
            <div className="rounded-md border border-slate-200 p-3">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                Submit Hold
              </p>
              <div className="grid grid-cols-2 gap-3">
                <div className="col-span-2">
                  <label className="mb-1 block text-xs text-slate-600">Discrepancy Summary</label>
                  <textarea
                    required
                    value={holdForm.discrepancySummary}
                    onChange={(e) => setHoldForm({ ...holdForm, discrepancySummary: e.target.value })}
                    rows={2}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-slate-600">Source Doc References</label>
                  <input
                    required
                    value={holdForm.sourceDocRefs}
                    onChange={(e) => setHoldForm({ ...holdForm, sourceDocRefs: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-slate-600">Requested Effective Date</label>
                  <input
                    required
                    type="date"
                    value={holdForm.requestedEffectiveDate}
                    onChange={(e) => setHoldForm({ ...holdForm, requestedEffectiveDate: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </div>
              {submitHoldMutation.isError && (
                <FormErrorBanner title="Could not submit" errors={describeApiErrorList(submitHoldMutation.error, 'Could not submit.')} />
              )}
              <div className="mt-2 flex gap-2">
                <PrimaryButton
                  onClick={() => submitHoldMutation.mutate(activeRequest.id)}
                  disabled={submitHoldMutation.isPending || !holdForm.discrepancySummary || !holdForm.sourceDocRefs || !holdForm.requestedEffectiveDate}
                >
                  Submit Hold
                </PrimaryButton>
                <SecondaryButton
                  onClick={() => withdrawMutation.mutate(activeRequest.id)}
                  disabled={withdrawMutation.isPending}
                  className="text-red-600 hover:bg-red-50"
                >
                  Withdraw
                </SecondaryButton>
              </div>
            </div>
          )}

          {canSubmit && activeRequest.status === 'HOLD_APPROVED' && (
            <div className="rounded-md border border-amber-200 bg-amber-50 p-3">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-amber-700">
                Submit Clearance Request
              </p>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-slate-600">Clearance Reference</label>
                  <input
                    required
                    value={actionForm.clearanceReference}
                    onChange={(e) => setActionForm({ ...actionForm, clearanceReference: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-slate-600">Approved Correction Details</label>
                  <input
                    value={actionForm.approvedCorrectionDetails}
                    onChange={(e) => setActionForm({ ...actionForm, approvedCorrectionDetails: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </div>
              {submitClearanceMutation.isError && (
                <FormErrorBanner title="Could not submit" errors={describeApiErrorList(submitClearanceMutation.error, 'Could not submit.')} />
              )}
              <PrimaryButton
                className="mt-2"
                onClick={() => submitClearanceMutation.mutate(activeRequest.id)}
                disabled={submitClearanceMutation.isPending || !actionForm.clearanceReference}
              >
                Submit Clearance
              </PrimaryButton>
            </div>
          )}

          {canSubmit && activeRequest.status === 'SUBMITTED' && (
            <SecondaryButton
              onClick={() => { if (confirm('Withdraw this hold request?')) withdrawMutation.mutate(activeRequest.id) }}
              disabled={withdrawMutation.isPending}
              className="text-red-600 hover:bg-red-50"
            >
              Withdraw
            </SecondaryButton>
          )}
        </Card>
      )}

      <Card className="mb-4">
        <div className="flex items-center gap-2">
          <label className="text-xs text-slate-500">Filter status:</label>
          <select
            value={statusFilter}
            onChange={(e) => { setStatusFilter(e.target.value); setPageIndex(0) }}
            className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
          >
            <option value="">All</option>
            <option value="DRAFT">Draft</option>
            <option value="SUBMITTED">Submitted</option>
            <option value="HOLD_APPROVED">Hold Approved</option>
            <option value="HOLD_REJECTED">Hold Rejected</option>
            <option value="CLEARANCE_SUBMITTED">Clearance Submitted</option>
            <option value="CLEARED">Cleared</option>
            <option value="WITHDRAWN">Withdrawn</option>
          </select>
        </div>
      </Card>

      <Card>
        {listQuery.isLoading && <LoadingState label="Loading reconciliation requests..." />}
        {listQuery.isError && (
          <ErrorState message="Could not load reconciliation requests. V143 may not be applied yet." />
        )}
        {listQuery.data?.content.length === 0 && (
          <EmptyState message="No reconciliation requests found." />
        )}

        {(listQuery.data?.content.length ?? 0) > 0 && (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[800px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-xs text-slate-500">
                    <th className="py-2 pr-3">Request Number</th>
                    <th className="py-2 pr-3">Post</th>
                    <th className="py-2 pr-3">Status</th>
                    <th className="py-2 pr-3">Submitted By</th>
                    <th className="py-2 pr-3">Submitted At (IST)</th>
                    <th className="py-2 pr-3">Freeze Reason</th>
                    <th className="py-2 pl-2" />
                  </tr>
                </thead>
                <tbody>
                  {listQuery.data!.content.map((req) => (
                    <tr key={req.id} className="border-b border-slate-100">
                      <td className="py-2 pr-3 font-mono text-xs">{req.requestNumber}</td>
                      <td className="py-2 pr-3">
                        <span className="font-medium">{req.targetPostTitle}</span>
                        <span className="ml-1 font-mono text-xs text-slate-500">{postCodeOf({ businessPostCode: req.targetBusinessPostCode, postCode: req.targetPostCode })}</span>
                      </td>
                      <td className="py-2 pr-3">
                        <Badge tone={STATUS_TONE[req.status] ?? 'neutral'}>{statusLabel(req.status)}</Badge>
                      </td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{req.submittedBy ?? '—'}</td>
                      <td className="py-2 pr-3 text-xs text-slate-400">
                        {formatInstantIST(req.submittedAt)}
                      </td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{req.freezeReason}</td>
                      <td className="py-2 pl-2">
                        <SecondaryButton
                          onClick={() => setActiveRequest(req)}
                          className="py-1 text-xs"
                        >
                          Details
                        </SecondaryButton>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {listQuery.data!.number + 1} of {Math.max(1, listQuery.data!.totalPages)} ({listQuery.data!.totalElements} total)
              </span>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setPageIndex((p) => Math.max(0, p - 1))} disabled={listQuery.data!.first}>
                  Previous
                </SecondaryButton>
                <SecondaryButton onClick={() => setPageIndex((p) => p + 1)} disabled={listQuery.data!.last}>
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

function TimelineEntry({
  actor,
  at,
  event,
  remarks,
}: {
  actor: string | null | undefined
  at: string | null | undefined
  event: string
  remarks?: string | null
}) {
  return (
    <div className="ml-1">
      <p className="font-medium text-slate-700">{event}</p>
      <p className="text-slate-400">
        {actor ?? 'Unknown'} · {formatInstantIST(at)} IST
      </p>
      {remarks && <p className="text-slate-500">{remarks}</p>}
    </div>
  )
}
