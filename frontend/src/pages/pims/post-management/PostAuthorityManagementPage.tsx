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
import { formatInstantIST } from '../../../lib/date'
import { formatPostShort } from '../../../lib/postManagementLabels'
import type {
  AuthorityResolutionStatus,
  Page,
  PostAuthorityConfigurationApprovalRequest,
  PostAuthorityConfigurationRequestResponse,
  PostAuthorityConfigurationRequestStatus,
  PostAuthorityConfigurationRequestType,
  PostAuthorityConfigurationResponse,
  PostAuthorityConfigurationSubmitRequest,
  PostAuthorityType,
  PostLookupResult,
  PostMasterDataOption,
} from '../../../types/api'

const STATUS_TONE: Record<PostAuthorityConfigurationRequestStatus, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  RETURNED: 'warning',
  WITHDRAWN: 'neutral',
}

const STATUS_LABEL: Record<PostAuthorityConfigurationRequestStatus, string> = {
  DRAFT: 'Draft', SUBMITTED: 'Submitted', APPROVED: 'Approved',
  REJECTED: 'Rejected', RETURNED: 'Returned', WITHDRAWN: 'Withdrawn',
}

const RESOLUTION_TONE: Record<AuthorityResolutionStatus, 'success' | 'warning' | 'danger'> = {
  RESOLVED: 'success', VACANT: 'warning', AMBIGUOUS: 'danger',
}

const AUTHORITY_TYPES: { value: PostAuthorityType; label: string; scope: 'none' | 'department' | 'regionalOffice' | 'dpc' }[] = [
  { value: 'HEAD_OF_ORGANISATION', label: 'Head of Organisation', scope: 'none' },
  { value: 'DIRECTOR', label: 'Director', scope: 'department' },
  { value: 'HOD', label: 'HoD', scope: 'department' },
  { value: 'REGIONAL_MANAGER', label: 'Regional Manager', scope: 'regionalOffice' },
  { value: 'DPC_MANAGER', label: 'DPC Manager', scope: 'dpc' },
]

const emptySubmitForm = () => ({
  departmentId: '', regionalOfficeId: '', dpcId: '', hodPrecedence: '',
  effectiveFrom: '', effectiveTo: '', sourceReference: '', remarks: '',
})

export function PostAuthorityManagementPage() {
  const { me } = useAuth()
  const perms = me?.permissions ?? []
  const queryClient = useQueryClient()

  const canSubmit = perms.includes('POST_AUTHORITY_SUBMIT')
  const canApprove = perms.includes('POST_AUTHORITY_APPROVE')

  const [authorityTypeFilter, setAuthorityTypeFilter] = useState<PostAuthorityType | ''>('')
  const [statusFilter, setStatusFilter] = useState<PostAuthorityConfigurationRequestStatus | ''>('')
  const [pageIndex, setPageIndex] = useState(0)
  const [activeRequest, setActiveRequest] = useState<PostAuthorityConfigurationRequestResponse | null>(null)

  const [showNewDraft, setShowNewDraft] = useState(false)
  const [newAuthorityType, setNewAuthorityType] = useState<PostAuthorityType>('DIRECTOR')
  const [newRequestType, setNewRequestType] = useState<PostAuthorityConfigurationRequestType>('CREATE')
  const [newDraftPost, setNewDraftPost] = useState<PostLookupResult | null>(null)
  const [newTargetConfigurationId, setNewTargetConfigurationId] = useState<number | ''>('')

  const [showSubmitForm, setShowSubmitForm] = useState(false)
  const [submitForm, setSubmitForm] = useState(emptySubmitForm())
  const [approvalRemarks, setApprovalRemarks] = useState('')
  const [pendingAction, setPendingAction] = useState<'approve' | 'reject' | 'return' | null>(null)

  const [showRegister, setShowRegister] = useState(false)
  const [registerAuthorityType, setRegisterAuthorityType] = useState<PostAuthorityType | ''>('')
  const [registerPost, setRegisterPost] = useState<PostLookupResult | null>(null)
  const [registerHolderCode, setRegisterHolderCode] = useState('')
  const [registerPageIndex, setRegisterPageIndex] = useState(0)

  const selectedTypeMeta = AUTHORITY_TYPES.find((t) => t.value === newAuthorityType)!
  const activeTypeMeta = activeRequest ? AUTHORITY_TYPES.find((t) => t.value === activeRequest.authorityType)! : null

  const masterLookup = <T,>(path: string) => async () =>
    (await apiClient.get<T[]>(`/v1/post-management/lookups/${path}`)).data
  const departmentsQuery = useQuery({
    queryKey: ['pm-master-departments'], queryFn: masterLookup<PostMasterDataOption>('departments'), enabled: showNewDraft || showSubmitForm,
  })
  const regionalOfficesQuery = useQuery({
    queryKey: ['pm-master-regional-offices'], queryFn: masterLookup<PostMasterDataOption>('regional-offices'), enabled: showNewDraft || showSubmitForm,
  })
  const dpcsQuery = useQuery({
    queryKey: ['pm-master-dpcs'], queryFn: masterLookup<PostMasterDataOption>('dpcs'), enabled: showNewDraft || showSubmitForm,
  })

  // For a DEASSIGN draft: the post's current open-ended configurations of the chosen authority type.
  const targetConfigurationsQuery = useQuery({
    queryKey: ['pm-authority-target-configs', newDraftPost?.id, newAuthorityType],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostAuthorityConfigurationResponse>>('/v1/authority-configuration-requests/configurations', {
          params: { postId: newDraftPost!.id, authorityType: newAuthorityType, size: 50 },
        })
      ).data.content,
    enabled: newRequestType === 'DEASSIGN' && newDraftPost !== null,
  })

  const registerQuery = useQuery({
    queryKey: ['pm-authority-register', registerAuthorityType, registerPost?.id, registerHolderCode, registerPageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostAuthorityConfigurationResponse>>('/v1/authority-configuration-requests/configurations', {
          params: {
            authorityType: registerAuthorityType || undefined,
            postId: registerPost?.id,
            holderEmployeeCode: registerHolderCode.trim() || undefined,
            page: registerPageIndex, size: 20,
          },
        })
      ).data,
    enabled: showRegister,
  })

  const listQuery = useQuery({
    queryKey: ['pm-authority-requests', authorityTypeFilter, statusFilter, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostAuthorityConfigurationRequestResponse>>('/v1/authority-configuration-requests', {
          params: { authorityType: authorityTypeFilter || undefined, status: statusFilter || undefined, page: pageIndex, size: 20 },
        })
      ).data,
  })

  const createDraftMutation = useMutation({
    mutationFn: async () =>
      (
        await apiClient.post<PostAuthorityConfigurationRequestResponse>(
          '/v1/authority-configuration-requests',
          null,
          {
            params: {
              authorityType: newAuthorityType,
              requestType: newRequestType,
              postId: newDraftPost!.id,
              targetConfigurationId: newRequestType === 'DEASSIGN' ? newTargetConfigurationId || undefined : undefined,
            },
          },
        )
      ).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-authority-requests'] })
      setShowNewDraft(false)
      setNewDraftPost(null)
      setNewTargetConfigurationId('')
      setActiveRequest(data)
      setShowSubmitForm(true)
    },
  })

  const submitMutation = useMutation({
    mutationFn: async (id: number) => {
      const body: PostAuthorityConfigurationSubmitRequest = {
        departmentId: submitForm.departmentId ? Number(submitForm.departmentId) : null,
        regionalOfficeId: submitForm.regionalOfficeId ? Number(submitForm.regionalOfficeId) : null,
        dpcId: submitForm.dpcId ? Number(submitForm.dpcId) : null,
        hodPrecedence: submitForm.hodPrecedence ? Number(submitForm.hodPrecedence) : null,
        effectiveFrom: submitForm.effectiveFrom || null,
        effectiveTo: submitForm.effectiveTo || null,
        sourceReference: submitForm.sourceReference,
        remarks: submitForm.remarks || null,
      }
      return (await apiClient.post<PostAuthorityConfigurationRequestResponse>(`/v1/authority-configuration-requests/${id}/submit`, body)).data
    },
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-authority-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-authority-register'] })
      setActiveRequest(data)
      setShowSubmitForm(false)
      setSubmitForm(emptySubmitForm())
    },
  })

  const withdrawMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<PostAuthorityConfigurationRequestResponse>(`/v1/authority-configuration-requests/${id}/withdraw`)).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-authority-requests'] })
      setActiveRequest(data)
    },
  })

  const decisionMutation = useMutation({
    mutationFn: async ({ id, action, dto }: { id: number; action: 'approve' | 'reject' | 'return'; dto: PostAuthorityConfigurationApprovalRequest }) =>
      (await apiClient.post<PostAuthorityConfigurationRequestResponse>(`/v1/authority-configuration-requests/${id}/${action}`, dto)).data,
    onSuccess: (data) => {
      queryClient.invalidateQueries({ queryKey: ['pm-authority-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-authority-register'] })
      setActiveRequest(data)
      setPendingAction(null)
      setApprovalRemarks('')
    },
  })

  const isSelf = activeRequest?.submittedBy === me?.officialEmail

  function scopeFieldsFor(meta: typeof selectedTypeMeta) {
    if (meta.scope === 'none') return null
    if (meta.scope === 'department') {
      return (
        <>
          <div>
            <label htmlFor="authority-department" className="mb-1 block text-xs text-slate-600">Department *</label>
            <select
              id="authority-department"
              required
              value={submitForm.departmentId}
              onChange={(e) => setSubmitForm({ ...submitForm, departmentId: e.target.value })}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">— Select Department —</option>
              {(departmentsQuery.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.label}</option>)}
            </select>
          </div>
          {meta.value === 'HOD' && (
            <div>
              <label htmlFor="authority-hod-precedence" className="mb-1 block text-xs text-slate-600">HoD Precedence *</label>
              <input
                id="authority-hod-precedence"
                required type="number" min={1}
                value={submitForm.hodPrecedence}
                onChange={(e) => setSubmitForm({ ...submitForm, hodPrecedence: e.target.value })}
                placeholder="Lower number = senior; evaluated first"
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          )}
        </>
      )
    }
    if (meta.scope === 'regionalOffice') {
      return (
        <div>
          <label htmlFor="authority-regional-office" className="mb-1 block text-xs text-slate-600">Regional Office *</label>
          <select
            id="authority-regional-office"
            required
            value={submitForm.regionalOfficeId}
            onChange={(e) => setSubmitForm({ ...submitForm, regionalOfficeId: e.target.value })}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">— Select Regional Office —</option>
            {(regionalOfficesQuery.data ?? []).map((r) => <option key={r.id} value={r.id}>{r.label}</option>)}
          </select>
        </div>
      )
    }
    return (
      <div>
        <label htmlFor="authority-dpc" className="mb-1 block text-xs text-slate-600">DPC *</label>
        <select
          id="authority-dpc"
          required
          value={submitForm.dpcId}
          onChange={(e) => setSubmitForm({ ...submitForm, dpcId: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          <option value="">— Select DPC —</option>
          {(dpcsQuery.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.label}</option>)}
        </select>
      </div>
    )
  }

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Authority Management"
        description="Authority belongs to an occupied sanctioned post; the holder is derived read-only from current post incumbency and never stored or typed in here. The same incumbent may hold multiple authorities."
        actions={canSubmit ? <PrimaryButton onClick={() => setShowNewDraft(true)}>+ New Request</PrimaryButton> : null}
      />

      {showNewDraft && canSubmit && (
        <Card className="mb-4">
          <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">New Authority Request</p>
          <FormErrorBanner
            title="Could not create draft"
            errors={createDraftMutation.isError
              ? describeApiErrorList(createDraftMutation.error, 'Could not create draft.')
              : []}
          />
          <div className="mb-3 grid grid-cols-2 gap-3">
            <div>
              <label htmlFor="authority-new-type" className="mb-1 block text-xs text-slate-600">Authority Type *</label>
              <select
                id="authority-new-type"
                value={newAuthorityType}
                onChange={(e) => { setNewAuthorityType(e.target.value as PostAuthorityType); setNewDraftPost(null); setNewTargetConfigurationId('') }}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                {AUTHORITY_TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
              </select>
            </div>
            <div>
              <label htmlFor="authority-new-action" className="mb-1 block text-xs text-slate-600">Action *</label>
              <select
                id="authority-new-action"
                value={newRequestType}
                onChange={(e) => { setNewRequestType(e.target.value as PostAuthorityConfigurationRequestType); setNewTargetConfigurationId('') }}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="CREATE">Configure (CREATE)</option>
                <option value="DEASSIGN">Deassign existing (end-date)</option>
              </select>
            </div>
          </div>
          <div className="mb-3">
            <PostBusinessSelector label="Post" purpose="AUTHORITY_CONFIGURATION" required value={newDraftPost} onChange={setNewDraftPost} />
          </div>
          {newRequestType === 'DEASSIGN' && newDraftPost && (
            <div className="mb-3">
              <label className="mb-1 block text-xs text-slate-600">Configuration to deassign *</label>
              <select
                required
                value={newTargetConfigurationId}
                onChange={(e) => setNewTargetConfigurationId(e.target.value ? Number(e.target.value) : '')}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">— Select configuration —</option>
                {(targetConfigurationsQuery.data ?? []).map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.departmentName ?? c.regionalOfficeName ?? c.dpcName ?? 'Organisation-wide'}
                    {c.hodPrecedence != null ? ` (precedence ${c.hodPrecedence})` : ''} — effective {c.effectiveFrom}
                  </option>
                ))}
              </select>
              {targetConfigurationsQuery.data?.length === 0 && (
                <p className="mt-1 text-xs text-amber-600">This post has no current effective configuration of this authority type.</p>
              )}
            </div>
          )}
          <div className="flex gap-2">
            <PrimaryButton
              onClick={() => createDraftMutation.mutate()}
              disabled={createDraftMutation.isPending || newDraftPost === null || (newRequestType === 'DEASSIGN' && !newTargetConfigurationId)}
            >
              Create Draft
            </PrimaryButton>
            <SecondaryButton onClick={() => { setShowNewDraft(false); setNewDraftPost(null); setNewTargetConfigurationId('') }}>Cancel</SecondaryButton>
          </div>
          {newDraftPost === null && <p className="mt-2 text-xs text-slate-500">Select an eligible post before creating the draft.</p>}
        </Card>
      )}

      {activeRequest && activeTypeMeta && (
        <Card className="mb-4">
          <div className="mb-3 flex items-center justify-between">
            <div>
              <span className="font-mono text-sm font-semibold text-slate-700">{activeRequest.requestNumber}</span>
              <span className="ml-2"><Badge tone={STATUS_TONE[activeRequest.status]}>{STATUS_LABEL[activeRequest.status]}</Badge></span>
              <span className="ml-2 text-xs text-slate-500">{activeTypeMeta.label} · {activeRequest.requestType}</span>
            </div>
            <SecondaryButton onClick={() => setActiveRequest(null)} className="py-1 text-xs">Close</SecondaryButton>
          </div>

          <div className="mb-3 grid grid-cols-2 gap-3 text-xs sm:grid-cols-3">
            <div>
              <p className="text-slate-500">Post</p>
              <p className="font-medium">{formatPostShort({ title: activeRequest.postTitle, businessPostCode: activeRequest.businessPostCode, postCode: activeRequest.postCode })}</p>
            </div>
            {(activeRequest.departmentName || activeRequest.regionalOfficeName || activeRequest.dpcName) && (
              <div>
                <p className="text-slate-500">Scope</p>
                <p className="font-medium">
                  {activeRequest.departmentName ?? activeRequest.regionalOfficeName ?? activeRequest.dpcName}
                  {activeRequest.hodPrecedence != null ? ` (precedence ${activeRequest.hodPrecedence})` : ''}
                </p>
              </div>
            )}
            {activeRequest.effectiveFrom && <div><p className="text-slate-500">Effective From</p><p className="font-medium">{activeRequest.effectiveFrom}</p></div>}
            {activeRequest.effectiveTo && <div><p className="text-slate-500">Deassign Effective</p><p className="font-medium">{activeRequest.effectiveTo}</p></div>}
            {activeRequest.sourceReference && <div><p className="text-slate-500">Source Order</p><p className="font-medium">{activeRequest.sourceReference}</p></div>}
          </div>

          <div className="mb-3 space-y-1 border-l-2 border-slate-200 pl-3 text-xs">
            {activeRequest.submittedAt && (
              <p><span className="text-slate-400">{formatInstantIST(activeRequest.submittedAt)}</span> — submitted by <span className="font-medium">{activeRequest.submittedBy}</span></p>
            )}
            {activeRequest.reviewedAt && (
              <p>
                <span className="text-slate-400">{formatInstantIST(activeRequest.reviewedAt)}</span>
                {' '}— {STATUS_LABEL[activeRequest.status].toLowerCase()} by <span className="font-medium">{activeRequest.reviewedBy}</span>
                {activeRequest.reviewRemarks && ` · "${activeRequest.reviewRemarks}"`}
              </p>
            )}
          </div>

          {canSubmit && (activeRequest.status === 'DRAFT' || activeRequest.status === 'RETURNED') && (
            <div className="mt-2 space-y-2">
              {!showSubmitForm ? (
                <PrimaryButton onClick={() => setShowSubmitForm(true)} className="text-xs">
                  {activeRequest.status === 'RETURNED' ? 'Revise & Resubmit' : 'Fill & Submit'}
                </PrimaryButton>
              ) : (
                <div className="rounded-md border border-slate-200 p-3">
                  <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    {activeRequest.requestType === 'CREATE' ? 'Configure Authority' : 'Deassign Authority'}
                  </p>
                  {submitMutation.isError && (
                    <FormErrorBanner title="Submission failed" errors={describeApiErrorList(submitMutation.error, 'Submission failed.')} />
                  )}
                  <div className="grid grid-cols-2 gap-3">
                    {activeRequest.requestType === 'CREATE' && (
                      <>
                        {scopeFieldsFor(AUTHORITY_TYPES.find((t) => t.value === activeRequest.authorityType)!)}
                        <div>
                          <label htmlFor="authority-effective-from" className="mb-1 block text-xs text-slate-600">Effective From *</label>
                          <input id="authority-effective-from" required type="date" value={submitForm.effectiveFrom}
                            onChange={(e) => setSubmitForm({ ...submitForm, effectiveFrom: e.target.value })}
                            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                        </div>
                      </>
                    )}
                    {activeRequest.requestType === 'DEASSIGN' && (
                      <div>
                        <label htmlFor="authority-effective-to" className="mb-1 block text-xs text-slate-600">Deassign Effective (end date) *</label>
                        <input id="authority-effective-to" required type="date" value={submitForm.effectiveTo}
                          onChange={(e) => setSubmitForm({ ...submitForm, effectiveTo: e.target.value })}
                          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                      </div>
                    )}
                    <div>
                      <label htmlFor="authority-source-reference" className="mb-1 block text-xs text-slate-600">Source / Order Reference *</label>
                      <input id="authority-source-reference" required value={submitForm.sourceReference}
                        onChange={(e) => setSubmitForm({ ...submitForm, sourceReference: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                    </div>
                    <div className="col-span-2">
                      <label htmlFor="authority-remarks" className="mb-1 block text-xs text-slate-600">Remarks</label>
                      <textarea id="authority-remarks" value={submitForm.remarks} onChange={(e) => setSubmitForm({ ...submitForm, remarks: e.target.value })}
                        rows={2} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                    </div>
                  </div>
                  <div className="mt-3 flex gap-2">
                    <PrimaryButton onClick={() => submitMutation.mutate(activeRequest.id)} disabled={submitMutation.isPending}>
                      Submit for Approval
                    </PrimaryButton>
                    <SecondaryButton onClick={() => setShowSubmitForm(false)}>Cancel</SecondaryButton>
                  </div>
                </div>
              )}
              <SecondaryButton onClick={() => withdrawMutation.mutate(activeRequest.id)} disabled={withdrawMutation.isPending} className="text-xs text-red-600">
                Withdraw
              </SecondaryButton>
            </div>
          )}

          {canSubmit && activeRequest.status === 'SUBMITTED' && !canApprove && (
            <SecondaryButton onClick={() => withdrawMutation.mutate(activeRequest.id)} disabled={withdrawMutation.isPending} className="mt-2 text-xs text-red-600">
              Withdraw
            </SecondaryButton>
          )}

          {canApprove && activeRequest.status === 'SUBMITTED' && (
            isSelf ? (
              <p className="mt-2 text-xs text-amber-600">Self-approval is not permitted. This request was submitted by you.</p>
            ) : (
              <div className="mt-3 space-y-2">
                {!pendingAction && (
                  <div className="flex gap-2">
                    <PrimaryButton onClick={() => setPendingAction('approve')} className="text-xs">Approve</PrimaryButton>
                    <SecondaryButton onClick={() => setPendingAction('return')} className="text-xs">Return to Maker</SecondaryButton>
                    <SecondaryButton onClick={() => setPendingAction('reject')} className="text-xs text-red-600">Reject</SecondaryButton>
                  </div>
                )}
                {pendingAction && (
                  <div className="rounded-md border border-slate-200 p-3">
                    <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                      {pendingAction === 'approve' ? 'Approve' : pendingAction === 'return' ? 'Return to maker' : 'Reject'} — remarks
                      {pendingAction !== 'approve' && ' (required)'}
                    </p>
                    {decisionMutation.isError && (
                      <FormErrorBanner title="Action failed" errors={describeApiErrorList(decisionMutation.error, 'Action failed.')} />
                    )}
                    <textarea value={approvalRemarks} onChange={(e) => setApprovalRemarks(e.target.value)} rows={2}
                      placeholder={pendingAction === 'approve' ? 'Remarks (optional)' : 'Explain what needs to change or why this is rejected'}
                      className="mb-2 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                    <div className="flex gap-2">
                      <PrimaryButton
                        onClick={() => decisionMutation.mutate({ id: activeRequest.id, action: pendingAction, dto: { expectedVersion: activeRequest.version, remarks: approvalRemarks || null } })}
                        disabled={decisionMutation.isPending || (pendingAction !== 'approve' && !approvalRemarks.trim())}
                      >
                        Confirm
                      </PrimaryButton>
                      <SecondaryButton onClick={() => { setPendingAction(null); setApprovalRemarks('') }}>Cancel</SecondaryButton>
                    </div>
                  </div>
                )}
              </div>
            )
          )}
        </Card>
      )}

      <div className="mb-3 flex flex-wrap items-center gap-2">
        <label className="text-xs text-slate-500">Authority type:</label>
        {(['', ...AUTHORITY_TYPES.map((t) => t.value)] as const).map((v) => (
          <button key={v || 'ALL'} onClick={() => { setAuthorityTypeFilter(v); setPageIndex(0) }}
            className={`rounded-full px-3 py-0.5 text-xs font-medium transition-colors ${authorityTypeFilter === v ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'}`}>
            {v || 'All'}
          </button>
        ))}
      </div>
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <label className="text-xs text-slate-500">Status:</label>
        {(['', 'DRAFT', 'SUBMITTED', 'RETURNED', 'APPROVED', 'REJECTED', 'WITHDRAWN'] as const).map((s) => (
          <button key={s || 'ALL'} onClick={() => { setStatusFilter(s); setPageIndex(0) }}
            className={`rounded-full px-3 py-0.5 text-xs font-medium transition-colors ${statusFilter === s ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'}`}>
            {s || 'All'}
          </button>
        ))}
      </div>

      {listQuery.isLoading && <LoadingState />}
      {listQuery.isError && <ErrorState message="Could not load authority requests." retry={() => listQuery.refetch()} />}
      {listQuery.data && listQuery.data.content.length === 0 && <EmptyState message="No authority requests found." />}
      {listQuery.data && listQuery.data.content.length > 0 && (
        <div className="space-y-2">
          {listQuery.data.content.map((req) => (
            <button key={req.id} onClick={() => setActiveRequest(req)}
              className="w-full rounded-md border border-slate-200 bg-white px-4 py-3 text-left hover:border-brand-forest/40 hover:bg-slate-50">
              <div className="flex items-center justify-between">
                <span className="font-mono text-sm font-semibold text-slate-700">{req.requestNumber}</span>
                <Badge tone={STATUS_TONE[req.status]}>{STATUS_LABEL[req.status]}</Badge>
              </div>
              <div className="mt-1 flex flex-wrap gap-x-4 gap-y-0.5 text-xs text-slate-500">
                <span>{AUTHORITY_TYPES.find((t) => t.value === req.authorityType)?.label} · {req.requestType}</span>
                <span>{formatPostShort({ title: req.postTitle, businessPostCode: req.businessPostCode, postCode: req.postCode })}</span>
                {(req.departmentName || req.regionalOfficeName || req.dpcName) && <span>{req.departmentName ?? req.regionalOfficeName ?? req.dpcName}</span>}
                <span>{formatInstantIST(req.createdAt)}</span>
              </div>
            </button>
          ))}
          <div className="flex items-center gap-3 pt-2 text-xs text-slate-500">
            <SecondaryButton onClick={() => setPageIndex((p) => Math.max(0, p - 1))} disabled={pageIndex === 0} className="px-2 py-1 text-xs">← Prev</SecondaryButton>
            <span>Page {pageIndex + 1} of {listQuery.data.totalPages}</span>
            <SecondaryButton onClick={() => setPageIndex((p) => p + 1)} disabled={pageIndex >= listQuery.data.totalPages - 1} className="px-2 py-1 text-xs">Next →</SecondaryButton>
          </div>
        </div>
      )}

      <Card className="mt-6">
        <button onClick={() => setShowRegister((v) => !v)} className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
          {showRegister ? '▾' : '▸'} Current Authority Register (resolution status)
        </button>
        {showRegister && (
          <>
            <div className="mb-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <select
                value={registerAuthorityType}
                onChange={(e) => { setRegisterAuthorityType(e.target.value as PostAuthorityType | ''); setRegisterPageIndex(0) }}
                className="rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">All authority types</option>
                {AUTHORITY_TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
              </select>
              <PostBusinessSelector label="Post" purpose="AUTHORITY_HISTORY" showEligibilityHint={false} value={registerPost} onChange={(p) => { setRegisterPost(p); setRegisterPageIndex(0) }} />
              <input
                value={registerHolderCode}
                onChange={(e) => { setRegisterHolderCode(e.target.value); setRegisterPageIndex(0) }}
                placeholder="Current holder employee code"
                className="rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            {registerQuery.isLoading && <LoadingState />}
            {registerQuery.isError && <ErrorState message="Could not load the authority register." retry={() => registerQuery.refetch()} />}
            {registerQuery.data && registerQuery.data.content.length === 0 && <EmptyState message="No effective authority configurations match these filters." />}
            {registerQuery.data && registerQuery.data.content.length > 0 && (
              <div className="space-y-2">
                {registerQuery.data.content.map((c) => (
                  <div key={c.id} className="rounded-md border border-slate-200 bg-white px-4 py-3 text-xs">
                    <div className="flex items-center justify-between">
                      <span className="font-medium text-slate-700">
                        {AUTHORITY_TYPES.find((t) => t.value === c.authorityType)?.label}
                        {(c.departmentName || c.regionalOfficeName || c.dpcName) && ` — ${c.departmentName ?? c.regionalOfficeName ?? c.dpcName}`}
                        {c.hodPrecedence != null && ` (precedence ${c.hodPrecedence})`}
                      </span>
                      <AuthorityResolutionBadge status={c.resolutionStatus} />
                    </div>
                    <div className="mt-1 flex flex-wrap gap-x-4 gap-y-0.5 text-slate-500">
                      <span>{formatPostShort({ title: c.postTitle, businessPostCode: c.businessPostCode, postCode: c.postCode })}</span>
                      <span>Effective from {c.effectiveFrom}{c.effectiveTo ? ` to ${c.effectiveTo}` : ''}</span>
                      {c.resolutionStatus === 'RESOLVED' ? (
                        <span>Current holder: {c.resolutionHolderEmployeeCode} — {c.resolutionHolderEmployeeName}</span>
                      ) : c.resolutionMessage ? (
                        <span>{c.resolutionMessage}</span>
                      ) : null}
                    </div>
                  </div>
                ))}
                <div className="flex items-center gap-3 pt-2 text-slate-500">
                  <SecondaryButton onClick={() => setRegisterPageIndex((p) => Math.max(0, p - 1))} disabled={registerPageIndex === 0} className="px-2 py-1 text-xs">← Prev</SecondaryButton>
                  <span>Page {registerPageIndex + 1} of {registerQuery.data.totalPages}</span>
                  <SecondaryButton onClick={() => setRegisterPageIndex((p) => p + 1)} disabled={registerPageIndex >= registerQuery.data.totalPages - 1} className="px-2 py-1 text-xs">Next →</SecondaryButton>
                </div>
              </div>
            )}
          </>
        )}
      </Card>
    </PostManagementLayout>
  )
}

/** Read-only badge for a resolution status; never lets a caller silently pick a holder. */
export function AuthorityResolutionBadge({ status }: { status: AuthorityResolutionStatus | null }) {
  if (!status) return null
  return <Badge tone={RESOLUTION_TONE[status]}>{status === 'RESOLVED' ? 'Resolved' : status === 'VACANT' ? 'Vacant' : 'Ambiguous'}</Badge>
}
