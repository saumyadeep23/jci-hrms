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
import { EmployeeCodeSelector } from '../../../components/pims/EmployeeCodeSelector'
import { PostBusinessSelector } from '../../../components/pims/PostBusinessSelector'
import { describeApiErrorList } from '../../../lib/apiError'
import { formatInstantIST } from '../../../lib/date'
import { formatEmployee, formatPostShort } from '../../../lib/postManagementLabels'
import type {
  EmployeeLookupResult,
  Page,
  PostLookupResult,
  RosterMappingApprovalRequest,
  RosterMappingRequestResponse,
  RosterMappingSubmitRequest,
} from '../../../types/api'

const STATUS_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
}

const STATUS_LABEL: Record<string, string> = {
  DRAFT: 'Draft',
  SUBMITTED: 'Submitted',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  WITHDRAWN: 'Withdrawn',
}

const ROSTER_CATEGORIES = ['SC', 'ST', 'OBC', 'EWS', 'UR'] as const

const emptySubmitForm = (): Omit<RosterMappingSubmitRequest, 'targetPostId'> => ({
  rosterCategory: 'SC',
  rosterPointReference: '',
  liaisonOfficerReference: '',
  liaisonOfficerEmployeeId: null,
  verifiedOn: '',
  effectiveFrom: '',
  sourceOrderReference: '',
  sourceOrderDate: '',
  remarks: '',
})

export function RosterMappingPage() {
  const { me } = useAuth()
  const perms = me?.permissions ?? []
  const queryClient = useQueryClient()

  const canSubmit = perms.includes('POST_ROSTER_SUBMIT')
  const canApprove = perms.includes('POST_ROSTER_APPROVE')

  const [statusFilter, setStatusFilter] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [activeRequest, setActiveRequest] = useState<RosterMappingRequestResponse | null>(null)
  const [showNewDraft, setShowNewDraft] = useState(false)
  const [newDraftPost, setNewDraftPost] = useState<PostLookupResult | null>(null)
  const [showSubmitForm, setShowSubmitForm] = useState(false)
  const [submitForm, setSubmitForm] = useState(emptySubmitForm())
  const [liaisonOfficer, setLiaisonOfficer] = useState<EmployeeLookupResult | null>(null)
  const [approvalRemarks, setApprovalRemarks] = useState('')
  const [showApproveForm, setShowApproveForm] = useState(false)
  const [showRejectForm, setShowRejectForm] = useState(false)

  const listQuery = useQuery({
    queryKey: ['pm-roster-requests', statusFilter, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<RosterMappingRequestResponse>>('/v1/roster-mapping-requests', {
          params: { status: statusFilter || undefined, page: pageIndex, size: 20 },
        })
      ).data,
  })

  const createDraftMutation = useMutation({
    mutationFn: async () =>
      (
        await apiClient.post<RosterMappingRequestResponse>(
          '/v1/roster-mapping-requests',
          null,
          // The internal id comes only from the seat the user picked in the business selector.
          { params: { postId: newDraftPost!.id } },
        )
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-roster-requests'] })
      setShowNewDraft(false)
      setNewDraftPost(null)
      setActiveRequest(data)
      setShowSubmitForm(true)
    },
  })

  const submitMutation = useMutation({
    mutationFn: async (id: number) =>
      (
        await apiClient.post<RosterMappingRequestResponse>(
          `/v1/roster-mapping-requests/${id}/submit`,
          { ...submitForm, liaisonOfficerEmployeeId: liaisonOfficer?.id ?? null, targetPostId: activeRequest!.postId },
        )
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-roster-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setActiveRequest(data)
      setShowSubmitForm(false)
      setSubmitForm(emptySubmitForm())
      setLiaisonOfficer(null)
    },
  })

  const withdrawMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<RosterMappingRequestResponse>(`/v1/roster-mapping-requests/${id}/withdraw`))
        .data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-roster-requests'] })
      setActiveRequest(data)
    },
  })

  const approveMutation = useMutation({
    mutationFn: async ({ id, dto }: { id: number; dto: RosterMappingApprovalRequest }) =>
      (
        await apiClient.post<RosterMappingRequestResponse>(
          `/v1/roster-mapping-requests/${id}/approve`,
          dto,
        )
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-roster-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-roster-register'] })
      setActiveRequest(data)
      setShowApproveForm(false)
      setApprovalRemarks('')
    },
  })

  const rejectMutation = useMutation({
    mutationFn: async ({ id, dto }: { id: number; dto: RosterMappingApprovalRequest }) =>
      (
        await apiClient.post<RosterMappingRequestResponse>(
          `/v1/roster-mapping-requests/${id}/reject`,
          dto,
        )
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-roster-requests'] })
      setActiveRequest(data)
      setShowRejectForm(false)
      setApprovalRemarks('')
    },
  })

  const isSelf = activeRequest?.submittedBy === me?.officialEmail

  return (
    <PostManagementLayout>
      <PageHeader
        title="DoPT Roster Mapping"
        description="Maker/checker workflow for effective-dated DoPT reservation-roster mappings. The system records and stores values only — it does not calculate, auto-allocate, or infer roster points."
        actions={
          canSubmit ? (
            <PrimaryButton onClick={() => setShowNewDraft(true)}>+ New Request</PrimaryButton>
          ) : null
        }
      />

      {/* New draft form */}
      {showNewDraft && canSubmit && (
        <Card className="mb-4">
          <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
            New Roster Mapping Request
          </p>
          <FormErrorBanner
            title="Could not create draft"
            errors={describeApiErrorList(
              createDraftMutation.isError ? createDraftMutation.error : null,
              'Could not create draft.',
            )}
          />
          <div className="mb-3">
            <PostBusinessSelector
              label="Target Post"
              purpose="ROSTER_MAPPING"
              required
              value={newDraftPost}
              onChange={setNewDraftPost}
            />
          </div>
          <div className="flex gap-2">
            <PrimaryButton
              onClick={() => createDraftMutation.mutate()}
              disabled={createDraftMutation.isPending || newDraftPost === null}
            >
              Create Draft
            </PrimaryButton>
            <SecondaryButton onClick={() => { setShowNewDraft(false); setNewDraftPost(null) }}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}

      {/* Detail panel */}
      {activeRequest && (
        <Card className="mb-4">
          <div className="mb-3 flex items-center justify-between">
            <div>
              <span className="font-mono text-sm font-semibold text-slate-700">
                {activeRequest.requestNumber}
              </span>
              <span className="ml-2">
                <Badge tone={STATUS_TONE[activeRequest.status] ?? 'neutral'}>
                  {STATUS_LABEL[activeRequest.status] ?? activeRequest.status}
                </Badge>
              </span>
            </div>
            <SecondaryButton onClick={() => setActiveRequest(null)} className="py-1 text-xs">
              Close
            </SecondaryButton>
          </div>

          <div className="mb-3 grid grid-cols-2 gap-3 text-xs sm:grid-cols-3">
            <div>
              <p className="text-slate-500">Post</p>
              <p className="font-medium">{formatPostShort({ title: activeRequest.postTitle, businessPostCode: activeRequest.businessPostCode, postCode: activeRequest.postCode })}</p>
            </div>
            {activeRequest.rosterCategory && (
              <div>
                <p className="text-slate-500">Category</p>
                <p className="font-medium">{activeRequest.rosterCategory}</p>
              </div>
            )}
            {activeRequest.rosterPointReference && (
              <div>
                <p className="text-slate-500">Roster Point Ref</p>
                <p className="font-medium">{activeRequest.rosterPointReference}</p>
              </div>
            )}
            {activeRequest.liaisonOfficerReference && (
              <div className="col-span-2">
                <p className="text-slate-500">Liaison Officer (as verified)</p>
                <p className="font-medium">{activeRequest.liaisonOfficerReference}</p>
                {activeRequest.liaisonOfficerEmployeeCode && (
                  <p className="text-slate-600">
                    Validated employee: {formatEmployee(activeRequest.liaisonOfficerEmployeeCode, activeRequest.liaisonOfficerEmployeeName)}
                  </p>
                )}
              </div>
            )}
            {activeRequest.effectiveFrom && (
              <div>
                <p className="text-slate-500">Effective From</p>
                <p className="font-medium">{activeRequest.effectiveFrom}</p>
              </div>
            )}
            {activeRequest.sourceOrderReference && (
              <div>
                <p className="text-slate-500">Source Order</p>
                <p className="font-medium">{activeRequest.sourceOrderReference}</p>
              </div>
            )}
          </div>

          {/* Timeline */}
          <div className="mb-3 space-y-1 border-l-2 border-slate-200 pl-3 text-xs">
            {activeRequest.submittedAt && (
              <p>
                <span className="text-slate-400">{formatInstantIST(activeRequest.submittedAt)}</span>
                {' '}— submitted by <span className="font-medium">{activeRequest.submittedBy}</span>
              </p>
            )}
            {activeRequest.reviewedAt && (
              <p>
                <span className="text-slate-400">{formatInstantIST(activeRequest.reviewedAt)}</span>
                {' '}— {activeRequest.status === 'APPROVED' ? 'approved' : 'rejected'} by{' '}
                <span className="font-medium">{activeRequest.reviewedBy}</span>
                {activeRequest.reviewRemarks && ` · "${activeRequest.reviewRemarks}"`}
              </p>
            )}
          </div>

          {/* Maker: submit form */}
          {canSubmit && activeRequest.status === 'DRAFT' && (
            <div className="mt-2 space-y-2">
              {!showSubmitForm ? (
                <PrimaryButton onClick={() => setShowSubmitForm(true)} className="text-xs">
                  Fill &amp; Submit
                </PrimaryButton>
              ) : (
                <div className="rounded-md border border-slate-200 p-3">
                  <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    Submit Roster Mapping
                  </p>
                  {submitMutation.isError && (
                    <FormErrorBanner
                      title="Submission failed"
                      errors={describeApiErrorList(submitMutation.error, 'Submission failed.')}
                    />
                  )}
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Roster Category *</label>
                      <select
                        required
                        value={submitForm.rosterCategory}
                        onChange={(e) => setSubmitForm({ ...submitForm, rosterCategory: e.target.value as typeof submitForm.rosterCategory })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      >
                        {ROSTER_CATEGORIES.map((c) => (
                          <option key={c} value={c}>{c}</option>
                        ))}
                      </select>
                    </div>
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Roster Point Reference *</label>
                      <input
                        required
                        value={submitForm.rosterPointReference}
                        onChange={(e) => setSubmitForm({ ...submitForm, rosterPointReference: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div className="col-span-2">
                      <label className="mb-1 block text-xs text-slate-600">Liaison Officer Reference *</label>
                      <input
                        required
                        value={submitForm.liaisonOfficerReference}
                        onChange={(e) => setSubmitForm({ ...submitForm, liaisonOfficerReference: e.target.value })}
                        placeholder="Name and designation of Liaison Officer"
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div>
                      <EmployeeCodeSelector
                        label="Liaison Officer (for system validation)"
                        purpose="LIAISON_OFFICER"
                        value={liaisonOfficer}
                        onChange={setLiaisonOfficer}
                      />
                    </div>
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Verified On *</label>
                      <input
                        required
                        type="date"
                        value={submitForm.verifiedOn}
                        onChange={(e) => setSubmitForm({ ...submitForm, verifiedOn: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Effective From *</label>
                      <input
                        required
                        type="date"
                        value={submitForm.effectiveFrom}
                        onChange={(e) => setSubmitForm({ ...submitForm, effectiveFrom: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Source Order Reference *</label>
                      <input
                        required
                        value={submitForm.sourceOrderReference}
                        onChange={(e) => setSubmitForm({ ...submitForm, sourceOrderReference: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div>
                      <label className="mb-1 block text-xs text-slate-600">Source Order Date *</label>
                      <input
                        required
                        type="date"
                        value={submitForm.sourceOrderDate}
                        onChange={(e) => setSubmitForm({ ...submitForm, sourceOrderDate: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    <div className="col-span-2">
                      <label className="mb-1 block text-xs text-slate-600">Remarks</label>
                      <textarea
                        value={submitForm.remarks ?? ''}
                        onChange={(e) => setSubmitForm({ ...submitForm, remarks: e.target.value })}
                        rows={2}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                  </div>
                  <div className="mt-3 flex gap-2">
                    <PrimaryButton
                      onClick={() => submitMutation.mutate(activeRequest.id)}
                      disabled={submitMutation.isPending}
                    >
                      Submit for Approval
                    </PrimaryButton>
                    <SecondaryButton onClick={() => { setShowSubmitForm(false); setLiaisonOfficer(null) }}>Cancel</SecondaryButton>
                  </div>
                </div>
              )}
              {(activeRequest.status === 'DRAFT' || activeRequest.status === 'SUBMITTED') && (
                <SecondaryButton
                  onClick={() => withdrawMutation.mutate(activeRequest.id)}
                  disabled={withdrawMutation.isPending}
                  className="text-xs text-red-600"
                >
                  Withdraw
                </SecondaryButton>
              )}
            </div>
          )}

          {/* Maker: withdraw submitted */}
          {canSubmit && activeRequest.status === 'SUBMITTED' && !canApprove && (
            <SecondaryButton
              onClick={() => withdrawMutation.mutate(activeRequest.id)}
              disabled={withdrawMutation.isPending}
              className="mt-2 text-xs text-red-600"
            >
              Withdraw
            </SecondaryButton>
          )}

          {/* Checker: approve / reject */}
          {canApprove && activeRequest.status === 'SUBMITTED' && !isSelf && (
            <div className="mt-3 space-y-2">
              {!showApproveForm && !showRejectForm && (
                <div className="flex gap-2">
                  <PrimaryButton onClick={() => setShowApproveForm(true)} className="text-xs">
                    Approve
                  </PrimaryButton>
                  <SecondaryButton onClick={() => setShowRejectForm(true)} className="text-xs text-red-600">
                    Reject
                  </SecondaryButton>
                </div>
              )}
              {(showApproveForm || showRejectForm) && (
                <div className="rounded-md border border-slate-200 p-3">
                  <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    {showApproveForm ? 'Approve' : 'Reject'} — remarks
                  </p>
                  {(approveMutation.isError || rejectMutation.isError) && (
                    <FormErrorBanner
                      title="Action failed"
                      errors={describeApiErrorList(
                        approveMutation.isError ? approveMutation.error : rejectMutation.error,
                        'Action failed.',
                      )}
                    />
                  )}
                  <textarea
                    value={approvalRemarks}
                    onChange={(e) => setApprovalRemarks(e.target.value)}
                    rows={2}
                    placeholder="Remarks (optional for approval, required for rejection)"
                    className="mb-2 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                  <div className="flex gap-2">
                    <PrimaryButton
                      onClick={() => {
                        const dto = { expectedVersion: activeRequest.version, remarks: approvalRemarks }
                        if (showApproveForm) approveMutation.mutate({ id: activeRequest.id, dto })
                        else rejectMutation.mutate({ id: activeRequest.id, dto })
                      }}
                      disabled={approveMutation.isPending || rejectMutation.isPending}
                    >
                      Confirm
                    </PrimaryButton>
                    <SecondaryButton
                      onClick={() => { setShowApproveForm(false); setShowRejectForm(false); setApprovalRemarks('') }}
                    >
                      Cancel
                    </SecondaryButton>
                  </div>
                </div>
              )}
              {isSelf && activeRequest.status === 'SUBMITTED' && (
                <p className="text-xs text-amber-600">
                  Self-approval is not permitted. This request was submitted by you.
                </p>
              )}
            </div>
          )}

          {canApprove && activeRequest.status === 'SUBMITTED' && isSelf && (
            <p className="mt-2 text-xs text-amber-600">
              Self-approval is not permitted. This request was submitted by you.
            </p>
          )}
        </Card>
      )}

      {/* Filter */}
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <label className="text-xs text-slate-500">Filter:</label>
        {['', 'DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN'].map((s) => (
          <button
            key={s || 'ALL'}
            onClick={() => { setStatusFilter(s); setPageIndex(0) }}
            className={`rounded-full px-3 py-0.5 text-xs font-medium transition-colors ${
              statusFilter === s
                ? 'bg-brand-forest text-white'
                : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {s || 'All'}
          </button>
        ))}
      </div>

      {/* List */}
      {listQuery.isLoading && <LoadingState />}
      {listQuery.isError && (
        <ErrorState
          message="Could not load roster mapping requests."
          retry={() => listQuery.refetch()}
        />
      )}
      {listQuery.data && listQuery.data.content.length === 0 && (
        <EmptyState message="No roster mapping requests found." />
      )}
      {listQuery.data && listQuery.data.content.length > 0 && (
        <div className="space-y-2">
          {listQuery.data.content.map((req) => (
            <button
              key={req.id}
              onClick={() => setActiveRequest(req)}
              className="w-full rounded-md border border-slate-200 bg-white px-4 py-3 text-left hover:border-brand-forest/40 hover:bg-slate-50"
            >
              <div className="flex items-center justify-between">
                <span className="font-mono text-sm font-semibold text-slate-700">
                  {req.requestNumber}
                </span>
                <Badge tone={STATUS_TONE[req.status] ?? 'neutral'}>
                  {STATUS_LABEL[req.status] ?? req.status}
                </Badge>
              </div>
              <div className="mt-1 flex flex-wrap gap-x-4 gap-y-0.5 text-xs text-slate-500">
                <span>{formatPostShort({ title: req.postTitle, businessPostCode: req.businessPostCode, postCode: req.postCode })}</span>
                {req.rosterCategory && <span>Category: {req.rosterCategory}</span>}
                {req.effectiveFrom && <span>Effective: {req.effectiveFrom}</span>}
                <span>{formatInstantIST(req.createdAt)}</span>
              </div>
            </button>
          ))}

          {/* Pagination */}
          <div className="flex items-center gap-3 pt-2 text-xs text-slate-500">
            <SecondaryButton
              onClick={() => setPageIndex((p) => Math.max(0, p - 1))}
              disabled={pageIndex === 0}
              className="px-2 py-1 text-xs"
            >
              ← Prev
            </SecondaryButton>
            <span>Page {pageIndex + 1} of {listQuery.data.totalPages}</span>
            <SecondaryButton
              onClick={() => setPageIndex((p) => p + 1)}
              disabled={pageIndex >= listQuery.data.totalPages - 1}
              className="px-2 py-1 text-xs"
            >
              Next →
            </SecondaryButton>
          </div>
        </div>
      )}
    </PostManagementLayout>
  )
}
