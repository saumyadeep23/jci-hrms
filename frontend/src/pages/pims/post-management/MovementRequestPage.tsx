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
  MovementApprovalRequest,
  MovementRequestResponse,
  MovementSubmitRequest,
  Page,
  PostLookupPurpose,
  PostLookupResult,
  PostMovementRequestStatus,
  PostMovementType,
} from '../../../types/api'

const MOVEMENT_TYPE_LABEL: Record<PostMovementType, string> = {
  JOINING_POSTING: 'Joining / Posting',
  TRANSFER: 'Transfer',
  PROMOTION: 'Promotion',
  RELEASE: 'Release',
  ADDITIONAL_CHARGE: 'Additional Charge',
  ACTING: 'Acting',
  LOOK_AFTER: 'Look After',
}

const STATUS_TONE: Record<PostMovementRequestStatus, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  APPROVED: 'warning',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
  EFFECTIVE: 'success',
  CANCELLED: 'neutral',
}

const SUBSTANTIVE_TYPES: PostMovementType[] = ['JOINING_POSTING', 'TRANSFER', 'PROMOTION', 'RELEASE']

function isSubstantive(type: PostMovementType): boolean {
  return SUBSTANTIVE_TYPES.includes(type)
}

const needsSourcePost = (type: PostMovementType) => type === 'TRANSFER' || type === 'RELEASE' || type === 'PROMOTION'
const needsDestinationPost = (type: PostMovementType) => type !== 'RELEASE'

/** Joining / Transfer / Promotion need an eligible vacant seat; Acting / Additional Charge / Look After may sit on an occupied one. */
const destinationPurpose = (type: PostMovementType): PostLookupPurpose =>
  isSubstantive(type) ? 'MOVEMENT_DESTINATION_SUBSTANTIVE' : 'MOVEMENT_DESTINATION_NON_SUBSTANTIVE'

function sourcePostLabel(req: MovementRequestResponse): string | null {
  return req.sourcePostTitle
    ? formatPostShort({ title: req.sourcePostTitle, businessPostCode: req.sourceBusinessPostCode, postCode: req.sourcePostCode })
    : null
}

function destinationPostLabel(req: MovementRequestResponse): string | null {
  return req.destinationPostTitle
    ? formatPostShort({ title: req.destinationPostTitle, businessPostCode: req.destinationBusinessPostCode, postCode: req.destinationPostCode })
    : null
}

type ViewMode = 'list' | 'create' | 'submit' | 'approve-reject'

export function MovementRequestPage() {
  const { me } = useAuth()
  const qc = useQueryClient()
  const [viewMode, setViewMode] = useState<ViewMode>('list')
  const [selectedRequest, setSelectedRequest] = useState<MovementRequestResponse | null>(null)
  const [filterStatus, setFilterStatus] = useState<PostMovementRequestStatus | ''>('')
  const [formError, setFormError] = useState<string[] | null>(null)

  const canSubmit = me?.permissions?.includes('POST_MOVEMENT_SUBMIT') ?? false
  const canApprove = me?.permissions?.includes('POST_MOVEMENT_APPROVE') ?? false

  // Draft creation form state
  const [draftMovementType, setDraftMovementType] = useState<PostMovementType>('JOINING_POSTING')
  const [draftEmployee, setDraftEmployee] = useState<EmployeeLookupResult | null>(null)
  const [draftSourcePost, setDraftSourcePost] = useState<PostLookupResult | null>(null)
  const [sourceTouched, setSourceTouched] = useState(false)
  const [draftDestPost, setDraftDestPost] = useState<PostLookupResult | null>(null)

  // The employee's own substantive seat is the natural source: suggest it when it is the only candidate.
  const sourceSuggestionQuery = useQuery({
    queryKey: ['pm-movement-source-suggestion', draftEmployee?.id],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostLookupResult>>('/v1/post-management/lookups/posts', {
          params: { q: '', purpose: 'MOVEMENT_SOURCE', incumbentEmployeeId: draftEmployee!.id, page: 0, size: 2 },
        })
      ).data.content,
    enabled: viewMode === 'create' && draftEmployee !== null && needsSourcePost(draftMovementType),
  })
  const suggestedSource = sourceSuggestionQuery.data?.length === 1 ? sourceSuggestionQuery.data[0] : null
  const effectiveSourcePost = sourceTouched ? draftSourcePost : suggestedSource

  function changeMovementType(type: PostMovementType) {
    setDraftMovementType(type)
    setDraftSourcePost(null)
    setSourceTouched(false)
    setDraftDestPost(null)
  }

  function changeEmployee(employee: EmployeeLookupResult | null) {
    setDraftEmployee(employee)
    setDraftSourcePost(null)
    setSourceTouched(false)
  }

  const draftReady =
    draftEmployee !== null &&
    (!needsSourcePost(draftMovementType) || effectiveSourcePost !== null) &&
    (!needsDestinationPost(draftMovementType) || draftDestPost !== null)

  // Submit form state
  const [submitEffectiveDate, setSubmitEffectiveDate] = useState('')
  const [submitOrderRef, setSubmitOrderRef] = useState('')
  const [submitOrderDate, setSubmitOrderDate] = useState('')
  const [submitReason, setSubmitReason] = useState('')

  // Approval form state
  const [approvalRemarks, setApprovalRemarks] = useState('')

  const requestsQuery = useQuery({
    queryKey: ['movement-requests', filterStatus],
    queryFn: () =>
      apiClient.get<Page<MovementRequestResponse>>(
        filterStatus
          ? `/v1/movement-requests?statuses=${filterStatus}&size=50`
          : `/v1/movement-requests?size=50`
      ).then((r) => r.data),
  })

  const createDraftMutation = useMutation({
    // The API takes internal ids, but only ever the ones carried by records the user picked from a lookup.
    mutationFn: () => {
      const params = new URLSearchParams({
        movementType: draftMovementType,
        employeeId: String(draftEmployee!.id),
      })
      if (needsSourcePost(draftMovementType) && effectiveSourcePost) params.append('sourcePostId', String(effectiveSourcePost.id))
      if (needsDestinationPost(draftMovementType) && draftDestPost) params.append('destinationPostId', String(draftDestPost.id))
      return apiClient.post<MovementRequestResponse>(`/v1/movement-requests?${params}`, {})
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
      setViewMode('list')
      setFormError(null)
      changeEmployee(null)
      setDraftDestPost(null)
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'Could not create the movement request.')),
  })

  const submitMutation = useMutation({
    mutationFn: (req: MovementRequestResponse) => {
      const body: MovementSubmitRequest = {
        movementType: req.movementType,
        employeeId: req.employeeId,
        sourcePostId: req.sourcePostId ?? undefined,
        destinationPostId: req.destinationPostId ?? undefined,
        effectiveDate: submitEffectiveDate,
        orderReference: submitOrderRef,
        orderDate: submitOrderDate,
        reason: submitReason || null,
      }
      return apiClient.post<MovementRequestResponse>(`/v1/movement-requests/${req.id}/submit`, body)
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
      setViewMode('list')
      setFormError(null)
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'The action could not be completed.')),
  })

  const withdrawMutation = useMutation({
    mutationFn: (req: MovementRequestResponse) =>
      apiClient.post<MovementRequestResponse>(`/v1/movement-requests/${req.id}/withdraw`, {}),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
      setViewMode('list')
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'The action could not be completed.')),
  })

  const approveMutation = useMutation({
    mutationFn: (req: MovementRequestResponse) => {
      const body: MovementApprovalRequest = {
        expectedVersion: req.version,
        remarks: approvalRemarks || null,
      }
      return apiClient.post<MovementRequestResponse>(`/v1/movement-requests/${req.id}/approve`, body)
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
      setViewMode('list')
      setFormError(null)
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'The action could not be completed.')),
  })

  const rejectMutation = useMutation({
    mutationFn: (req: MovementRequestResponse) => {
      const body: MovementApprovalRequest = {
        expectedVersion: req.version,
        remarks: approvalRemarks || null,
      }
      return apiClient.post<MovementRequestResponse>(`/v1/movement-requests/${req.id}/reject`, body)
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
      setViewMode('list')
      setFormError(null)
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'The action could not be completed.')),
  })

  const activateMutation = useMutation({
    mutationFn: (req: MovementRequestResponse) =>
      apiClient.post<MovementRequestResponse>(`/v1/movement-requests/${req.id}/activate`, {}),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['movement-requests'] })
    },
    onError: (err: unknown) => setFormError(describeApiErrorList(err, 'The action could not be completed.')),
  })

  const isSelfSubmitter = (req: MovementRequestResponse) =>
    req.submittedBy != null && req.submittedBy === me?.officialEmail

  if (viewMode === 'create' && canSubmit) {
    return (
      <PostManagementLayout>
        <PageHeader title="New Movement Request" />
        <Card className="max-w-lg">
          <div className="space-y-4 p-4">
            <div>
              <label htmlFor="movement-type" className="block text-sm font-medium mb-1">Movement Type</label>
              <select
                id="movement-type"
                className="form-input w-full"
                value={draftMovementType}
                onChange={(e) => changeMovementType(e.target.value as PostMovementType)}
              >
                {(Object.keys(MOVEMENT_TYPE_LABEL) as PostMovementType[]).map((t) => (
                  <option key={t} value={t}>{MOVEMENT_TYPE_LABEL[t]}</option>
                ))}
              </select>
            </div>
            <EmployeeCodeSelector
              label="Employee"
              purpose="MOVEMENT"
              required
              value={draftEmployee}
              onChange={changeEmployee}
            />
            {draftEmployee?.currentPost && (
              <p className="text-xs text-secondary">
                Current post: {formatPostShort(draftEmployee.currentPost)}
              </p>
            )}
            {needsSourcePost(draftMovementType) && (
              <PostBusinessSelector
                label="Source Post"
                purpose="MOVEMENT_SOURCE"
                required
                disabled={draftEmployee === null}
                incumbentEmployeeId={draftEmployee?.id ?? null}
                value={effectiveSourcePost}
                onChange={(post) => { setDraftSourcePost(post); setSourceTouched(true) }}
                helpText={draftEmployee === null ? 'Select the employee first.' : undefined}
              />
            )}
            {needsDestinationPost(draftMovementType) && (
              <PostBusinessSelector
                label="Destination Post"
                purpose={destinationPurpose(draftMovementType)}
                required
                value={draftDestPost}
                onChange={setDraftDestPost}
              />
            )}
            {formError && <FormErrorBanner errors={formError} />}
            <div className="flex gap-2">
              <PrimaryButton onClick={() => createDraftMutation.mutate()} disabled={!draftReady || createDraftMutation.isPending}>
                Create Draft
              </PrimaryButton>
              <SecondaryButton onClick={() => { setViewMode('list'); setFormError(null) }}>Cancel</SecondaryButton>
            </div>
          </div>
        </Card>
      </PostManagementLayout>
    )
  }

  if (viewMode === 'submit' && selectedRequest && canSubmit) {
    return (
      <PostManagementLayout>
        <PageHeader title={`Submit Request: ${selectedRequest.requestNumber}`} />
        <Card className="max-w-lg">
          <div className="space-y-4 p-4">
            <p className="text-sm text-secondary">
              {MOVEMENT_TYPE_LABEL[selectedRequest.movementType]} · {formatEmployee(selectedRequest.employeeCode, selectedRequest.employeeName)}
            </p>
            <div>
              <label htmlFor="mv-effective-date" className="block text-sm font-medium mb-1">Effective Date</label>
              <input id="mv-effective-date" type="date" className="form-input w-full" value={submitEffectiveDate} onChange={(e) => setSubmitEffectiveDate(e.target.value)} />
            </div>
            <div>
              <label htmlFor="mv-order-ref" className="block text-sm font-medium mb-1">Order Reference</label>
              <input id="mv-order-ref" className="form-input w-full" value={submitOrderRef} onChange={(e) => setSubmitOrderRef(e.target.value)} placeholder="Order number / reference" />
            </div>
            <div>
              <label htmlFor="mv-order-date" className="block text-sm font-medium mb-1">Order Date</label>
              <input id="mv-order-date" type="date" className="form-input w-full" value={submitOrderDate} onChange={(e) => setSubmitOrderDate(e.target.value)} />
            </div>
            <div>
              <label htmlFor="mv-reason" className="block text-sm font-medium mb-1">Reason (optional)</label>
              <textarea id="mv-reason" className="form-input w-full" rows={2} value={submitReason} onChange={(e) => setSubmitReason(e.target.value)} />
            </div>
            {formError && <FormErrorBanner errors={formError} />}
            <div className="flex gap-2">
              <PrimaryButton
                onClick={() => submitMutation.mutate(selectedRequest)}
                disabled={!submitEffectiveDate || !submitOrderRef || !submitOrderDate}
              >
                Submit for Approval
              </PrimaryButton>
              <SecondaryButton onClick={() => setViewMode('list')}>Cancel</SecondaryButton>
            </div>
          </div>
        </Card>
      </PostManagementLayout>
    )
  }

  if (viewMode === 'approve-reject' && selectedRequest && canApprove) {
    const selfBlock = isSelfSubmitter(selectedRequest)
    return (
      <PostManagementLayout>
        <PageHeader title={`Review: ${selectedRequest.requestNumber}`} />
        <Card className="max-w-lg">
          <div className="space-y-3 p-4">
            <dl className="text-sm space-y-1">
              <div className="flex gap-2"><dt className="text-secondary w-36">Type:</dt><dd>{MOVEMENT_TYPE_LABEL[selectedRequest.movementType]}</dd></div>
              <div className="flex gap-2"><dt className="text-secondary w-36">Employee:</dt><dd>{formatEmployee(selectedRequest.employeeCode, selectedRequest.employeeName)}</dd></div>
              {sourcePostLabel(selectedRequest) && <div className="flex gap-2"><dt className="text-secondary w-36">From Post:</dt><dd>{sourcePostLabel(selectedRequest)}</dd></div>}
              {destinationPostLabel(selectedRequest) && <div className="flex gap-2"><dt className="text-secondary w-36">To Post:</dt><dd>{destinationPostLabel(selectedRequest)}</dd></div>}
              <div className="flex gap-2"><dt className="text-secondary w-36">Effective Date:</dt><dd>{selectedRequest.effectiveDate ?? '—'}</dd></div>
              <div className="flex gap-2"><dt className="text-secondary w-36">Order Ref:</dt><dd>{selectedRequest.orderReference ?? '—'}</dd></div>
              <div className="flex gap-2"><dt className="text-secondary w-36">Submitted By:</dt><dd>{selectedRequest.submittedBy ?? '—'}</dd></div>
            </dl>
            {selfBlock && (
              <p className="text-sm text-danger font-medium">You submitted this request; self-approval is not permitted.</p>
            )}
            <div>
              <label className="block text-sm font-medium mb-1">Remarks</label>
              <textarea className="form-input w-full" rows={2} value={approvalRemarks} onChange={(e) => setApprovalRemarks(e.target.value)} />
            </div>
            {formError && <FormErrorBanner errors={formError} />}
            <div className="flex gap-2">
              <PrimaryButton onClick={() => approveMutation.mutate(selectedRequest)} disabled={selfBlock}>
                Approve
              </PrimaryButton>
              <SecondaryButton onClick={() => rejectMutation.mutate(selectedRequest)} disabled={selfBlock}>
                Reject
              </SecondaryButton>
              <SecondaryButton onClick={() => setViewMode('list')}>Back</SecondaryButton>
            </div>
          </div>
        </Card>
      </PostManagementLayout>
    )
  }

  // ================================================================ List view
  return (
    <PostManagementLayout>
      <PageHeader
        title="Movement Requests"
        actions={canSubmit ? <PrimaryButton onClick={() => setViewMode('create')}>New Request</PrimaryButton> : undefined}
      />

      <div className="mb-4 flex gap-2 flex-wrap">
        {(['', 'DRAFT', 'SUBMITTED', 'APPROVED', 'EFFECTIVE', 'REJECTED', 'WITHDRAWN', 'CANCELLED'] as const).map((s) => (
          <button
            key={s}
            onClick={() => setFilterStatus(s as PostMovementRequestStatus | '')}
            className={`px-3 py-1 rounded text-sm border transition-colors ${filterStatus === s ? 'bg-brand-forest text-white border-brand-forest' : 'border-border text-secondary hover:border-brand-forest'}`}
          >
            {s === '' ? 'All' : s}
          </button>
        ))}
      </div>

      {requestsQuery.isLoading && <LoadingState />}
      {requestsQuery.isError && <ErrorState message="Failed to load movement requests." />}
      {requestsQuery.isSuccess && (requestsQuery.data?.content ?? []).length === 0 && (
        <EmptyState message="No movement requests found." />
      )}

      {requestsQuery.isSuccess && (requestsQuery.data?.content ?? []).length > 0 && (
        <div className="space-y-2">
          {(requestsQuery.data?.content ?? []).map((req) => (
            <Card key={req.id} className="p-3">
              <div className="flex items-start justify-between gap-2">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="font-mono text-sm font-medium">{req.requestNumber}</span>
                    <Badge tone={STATUS_TONE[req.status]}>{req.status}</Badge>
                    <span className="text-xs text-secondary">{MOVEMENT_TYPE_LABEL[req.movementType]}</span>
                    {isSubstantive(req.movementType) && (
                      <span className="text-xs bg-blue-50 text-blue-700 rounded px-1">Substantive</span>
                    )}
                  </div>
                  <p className="text-sm mt-1">{formatEmployee(req.employeeCode, req.employeeName)}</p>
                  {sourcePostLabel(req) && <p className="text-xs text-secondary">From: {sourcePostLabel(req)}</p>}
                  {destinationPostLabel(req) && <p className="text-xs text-secondary">To: {destinationPostLabel(req)}</p>}
                  {req.effectiveDate && <p className="text-xs text-secondary">Effective: {req.effectiveDate}</p>}
                  <p className="text-xs text-secondary mt-0.5">{formatInstantIST(req.createdAt)}</p>
                </div>
                <div className="flex gap-1 flex-shrink-0">
                  {canSubmit && req.status === 'DRAFT' && (
                    <>
                      <SecondaryButton onClick={() => { setSelectedRequest(req); setSubmitEffectiveDate(''); setSubmitOrderRef(''); setSubmitOrderDate(''); setViewMode('submit') }}>Submit</SecondaryButton>
                      <SecondaryButton onClick={() => withdrawMutation.mutate(req)}>Withdraw</SecondaryButton>
                    </>
                  )}
                  {canSubmit && req.status === 'SUBMITTED' && (
                    <SecondaryButton onClick={() => withdrawMutation.mutate(req)}>Withdraw</SecondaryButton>
                  )}
                  {canApprove && req.status === 'SUBMITTED' && (
                    <SecondaryButton onClick={() => { setSelectedRequest(req); setApprovalRemarks(''); setViewMode('approve-reject') }}>Review</SecondaryButton>
                  )}
                  {canApprove && req.status === 'APPROVED' && (
                    <SecondaryButton onClick={() => activateMutation.mutate(req)}>Activate</SecondaryButton>
                  )}
                </div>
              </div>
            </Card>
          ))}
        </div>
      )}
    </PostManagementLayout>
  )
}
