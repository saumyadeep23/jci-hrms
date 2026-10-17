import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useSearchParams } from 'react-router-dom'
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
import type {
  Page,
  PostCreationRequestResponse,
  PostCreationRequestType,
  PostGradeScaleOption,
  PostLookupResult,
  PostMasterDataOption,
  SanctionedStrengthGroupResponse,
} from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'

const STATUS_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  PENDING_APPROVAL: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
}

const emptyForm = () => ({
  requestType: 'CREATE_POST' as PostCreationRequestType,
  proposedTitle: '',
  proposedDepartmentId: '',
  proposedDesignationId: '',
  proposedRoId: '',
  proposedDpcId: '',
  proposedGradeSegment: '',
  proposedBudgeted: 'true',
  effectiveFrom: '',
  orderReference: '',
  reason: '',
  proposedSanctionedGroupId: '',
  unmappedReasonCode: '',
  unmappedJustification: '',
})

export function PostRequestsPage() {
  const { me } = useAuth()
  const perms = me?.permissions ?? []
  const queryClient = useQueryClient()
  const [searchParams] = useSearchParams()
  const actionParam = searchParams.get('action')

  const [showNewForm, setShowNewForm] = useState(actionParam === 'new' || actionParam === 'identity-change')
  const [statusFilter, setStatusFilter] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [form, setForm] = useState(emptyForm)
  const [targetPost, setTargetPost] = useState<PostLookupResult | null>(null)
  const [operationalReportingPost, setOperationalReportingPost] = useState<PostLookupResult | null>(null)
  const [administrativeReportingPost, setAdministrativeReportingPost] = useState<PostLookupResult | null>(null)
  const [acceptingAuthorityPost, setAcceptingAuthorityPost] = useState<PostLookupResult | null>(null)

  useEffect(() => {
    if (actionParam !== 'identity-change' || !searchParams.get('postId')) return
    const postId = Number(searchParams.get('postId'))
    const title = searchParams.get('title') ?? ''
    const departmentId = searchParams.get('departmentId') ?? ''
    const designationId = searchParams.get('designationId') ?? ''
    const grade = searchParams.get('grade') ?? ''
    setForm((current) => ({ ...current, requestType: 'IDENTITY_CHANGE', proposedTitle: title,
      proposedDepartmentId: departmentId, proposedDesignationId: designationId,
      proposedRoId: searchParams.get('roId') ?? '', proposedDpcId: searchParams.get('dpcId') ?? '',
      proposedGradeSegment: grade }))
    setTargetPost({ id: postId, title, departmentName: '', designationTitle: '',
      postNumber: null, businessPostCode: searchParams.get('code'), legacyPostCode: null,
      vacancyStatus: (searchParams.get('vacancy') as PostLookupResult['vacancyStatus']) ?? 'VACANT', incumbent: null })
  }, [actionParam, searchParams])

  const canSubmit = perms.includes('POST_REQUEST_SUBMIT')

  // Master data for form dropdowns — loaded only when the form is open, from the Post Management lookups
  // (POST_REQUEST_SUBMIT), not the HR_ADMIN-only master-data administration endpoints (AG-01).
  const masterLookup = <T,>(path: string) => async () =>
    (await apiClient.get<T[]>(`/v1/post-management/lookups/${path}`)).data
  const departmentsQuery = useQuery({
    queryKey: ['pm-master-departments'],
    queryFn: masterLookup<PostMasterDataOption>('departments'),
    enabled: showNewForm,
  })
  const designationsQuery = useQuery({
    queryKey: ['pm-master-designations'],
    queryFn: masterLookup<PostMasterDataOption>('designations'),
    enabled: showNewForm,
  })
  const gradeScalesQuery = useQuery({
    queryKey: ['pm-master-grade-scales'],
    queryFn: masterLookup<PostGradeScaleOption>('grade-scales'),
    enabled: showNewForm,
  })
  const rosQuery = useQuery({
    queryKey: ['pm-master-regional-offices'],
    queryFn: masterLookup<PostMasterDataOption>('regional-offices'),
    enabled: showNewForm,
  })
  const dpcsQuery = useQuery({
    queryKey: ['pm-master-dpcs'],
    queryFn: masterLookup<PostMasterDataOption>('dpcs'),
    enabled: showNewForm,
  })
  const groupsQuery = useQuery({
    queryKey: ['sanctioned-groups-for-post-request'],
    queryFn: async () => (await apiClient.get<Page<SanctionedStrengthGroupResponse>>(
      '/v1/post-management/sanctioned-strength/groups', { params: { status: 'ACTIVE', size: 200 } }
    )).data,
    enabled: showNewForm,
  })

  const listQuery = useQuery({
    queryKey: ['pm-requests', statusFilter, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostCreationRequestResponse>>('/v1/post-requests', {
          params: {
            status: statusFilter || undefined,
            page: pageIndex,
            size: 20,
          },
        })
      ).data,
  })

  const createMutation = useMutation({
    mutationFn: async () =>
      (
        await apiClient.post<PostCreationRequestResponse>('/v1/post-requests', {
          requestType: form.requestType,
          // The internal id comes only from the seat the user picked in the business selector.
          targetPostId: form.requestType === 'IDENTITY_CHANGE' && targetPost ? targetPost.id : null,
          proposedTitle: form.proposedTitle,
          proposedDepartmentId: Number(form.proposedDepartmentId),
          proposedDesignationId: Number(form.proposedDesignationId),
          proposedRoId: form.proposedRoId ? Number(form.proposedRoId) : null,
          proposedDpcId: form.proposedDpcId ? Number(form.proposedDpcId) : null,
          proposedGradeSegment: form.proposedGradeSegment,
          proposedBudgeted: form.proposedBudgeted === 'true',
          effectiveFrom: form.effectiveFrom,
          orderReference: form.orderReference || null,
          reason: form.reason,
          proposedOperationalReportingPostId: operationalReportingPost?.id ?? null,
          proposedAdministrativeReportingPostId: administrativeReportingPost?.id ?? null,
          proposedAcceptingAuthorityPostId: acceptingAuthorityPost?.id ?? null,
          proposedSanctionedGroupId: form.proposedSanctionedGroupId ? Number(form.proposedSanctionedGroupId) : null,
          unmappedReasonCode: form.proposedSanctionedGroupId ? null : form.unmappedReasonCode,
          unmappedJustification: form.proposedSanctionedGroupId ? null : form.unmappedJustification,
        })
      ).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setShowNewForm(false)
      setForm(emptyForm())
      setTargetPost(null)
      setOperationalReportingPost(null)
      setAdministrativeReportingPost(null)
      setAcceptingAuthorityPost(null)
    },
  })

  const withdrawMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<PostCreationRequestResponse>(`/v1/post-requests/${id}/withdraw`)).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-requests'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
    },
  })

  // Operational Reporting Post is mandatory for CREATE_POST.
  // For IDENTITY_CHANGE it is mandatory unless the target post is the Head of Organisation
  // (which cannot be determined client-side — the backend enforces this at approval time).
  const isFormReady =
    !!form.proposedTitle &&
    !!form.proposedDepartmentId &&
    !!form.proposedDesignationId &&
    !!form.proposedGradeSegment &&
    !!form.effectiveFrom &&
    !!form.reason &&
    (!!form.proposedSanctionedGroupId || (!!form.unmappedReasonCode && !!form.unmappedJustification)) &&
    (form.requestType !== 'IDENTITY_CHANGE' || targetPost !== null) &&
    (form.requestType === 'IDENTITY_CHANGE' || operationalReportingPost !== null)

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Requests"
        description="Post creation and identity-change requests — maker submission and withdrawal only."
        actions={
          canSubmit ? (
            <PrimaryButton onClick={() => setShowNewForm(true)}>+ New Request</PrimaryButton>
          ) : null
        }
      />

      {showNewForm && canSubmit && (
        <Card className="mb-4">
          <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
            New Post Request
          </p>
          <form
            className="space-y-3"
            onSubmit={(e) => {
              e.preventDefault()
              createMutation.mutate()
            }}
          >
            {createMutation.isError && (
              <FormErrorBanner
                title="Could not submit request"
                errors={describeApiErrorList(createMutation.error, 'Validation failed — check all required fields.')}
              />
            )}
            <div className="grid grid-cols-2 gap-3">
              {/* Request type */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Request Type *</label>
                <select
                  value={form.requestType}
                  onChange={(e) => {
                    setForm({ ...form, requestType: e.target.value as PostCreationRequestType })
                    setTargetPost(null)
                  }}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="CREATE_POST">New Post Creation</option>
                  <option value="IDENTITY_CHANGE">Identity Change</option>
                </select>
              </div>

              {/* Effective from — required */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Effective From *</label>
                <input
                  required
                  type="date"
                  value={form.effectiveFrom}
                  onChange={(e) => setForm({ ...form, effectiveFrom: e.target.value })}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>

              {/* Target post — only for IDENTITY_CHANGE */}
              {form.requestType === 'IDENTITY_CHANGE' && (
                <div className="col-span-2">
                  <PostBusinessSelector
                    label="Target Post"
                    purpose="IDENTITY_CHANGE"
                    required
                    value={targetPost}
                    onChange={setTargetPost}
                    helpText="The existing seat whose identity is being changed."
                  />
                </div>
              )}

              {/* Proposed title */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Proposed Title *</label>
                <input
                  required
                  value={form.proposedTitle}
                  onChange={(e) => setForm({ ...form, proposedTitle: e.target.value })}
                  placeholder="Proposed post title (max 150 chars)"
                  maxLength={150}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>

              {/* Department */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Department *</label>
                {departmentsQuery.isLoading ? (
                  <p className="py-2 text-xs text-slate-400">Loading…</p>
                ) : departmentsQuery.isError ? (
                  <p className="py-2 text-xs text-red-500">Could not load departments (check permissions).</p>
                ) : (
                  <select
                    required
                    value={form.proposedDepartmentId}
                    onChange={(e) => setForm({ ...form, proposedDepartmentId: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">— Select Department —</option>
                    {(departmentsQuery.data ?? []).map((d) => (
                      <option key={d.id} value={d.id}>{d.label}</option>
                    ))}
                  </select>
                )}
              </div>

              {/* Designation */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Designation *</label>
                {designationsQuery.isLoading ? (
                  <p className="py-2 text-xs text-slate-400">Loading…</p>
                ) : designationsQuery.isError ? (
                  <p className="py-2 text-xs text-red-500">Could not load designations (check permissions).</p>
                ) : (
                  <select
                    required
                    value={form.proposedDesignationId}
                    onChange={(e) => setForm({ ...form, proposedDesignationId: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">— Select Designation —</option>
                    {(designationsQuery.data ?? []).map((d) => (
                      <option key={d.id} value={d.id}>{d.label}</option>
                    ))}
                  </select>
                )}
              </div>

              {/* Grade segment */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Grade Segment *</label>
                {gradeScalesQuery.isLoading ? (
                  <p className="py-2 text-xs text-slate-400">Loading…</p>
                ) : gradeScalesQuery.isError ? (
                  <p className="py-2 text-xs text-red-500">Could not load grade scales.</p>
                ) : (
                  <select
                    required
                    value={form.proposedGradeSegment}
                    onChange={(e) => setForm({ ...form, proposedGradeSegment: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">— Select Grade —</option>
                    {(gradeScalesQuery.data ?? []).map((g) => (
                      <option key={g.scaleCode} value={g.scaleCode}>{g.label}</option>
                    ))}
                  </select>
                )}
              </div>

              {/* Budgeted */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Budgeted *</label>
                <select
                  value={form.proposedBudgeted}
                  onChange={(e) => setForm({ ...form, proposedBudgeted: e.target.value })}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="true">Yes — Budgeted</option>
                  <option value="false">No — Unbudgeted</option>
                </select>
              </div>

              {/* Regional Office (optional) */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Regional Office</label>
                <select
                  value={form.proposedRoId}
                  onChange={(e) => setForm({ ...form, proposedRoId: e.target.value, proposedDpcId: '' })}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="">Head Office</option>
                  {(rosQuery.data ?? []).map((r) => (
                    <option key={r.id} value={r.id}>{r.label}</option>
                  ))}
                </select>
              </div>

              {/* DPC (optional) */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">DPC Office</label>
                <select
                  value={form.proposedDpcId}
                  onChange={(e) => setForm({ ...form, proposedDpcId: e.target.value })}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="">None</option>
                  {(dpcsQuery.data ?? []).map((d) => (
                    <option key={d.id} value={d.id}>{d.label}</option>
                  ))}
                </select>
              </div>

              {/* Hierarchy links */}
              <div className="col-span-2">
                <PostBusinessSelector
                  label={`Operational Reporting Post${form.requestType === 'CREATE_POST' ? ' *' : ' (required unless Head of Organisation)'}`}
                  purpose="HIERARCHY_LINK"
                  required={form.requestType === 'CREATE_POST'}
                  value={operationalReportingPost}
                  onChange={setOperationalReportingPost}
                  helpText="The post this seat reports to operationally. Mandatory for every post except the Head of Organisation, which is the hierarchy terminus and must have no parent links."
                />
              </div>

              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Sanctioned Scale Group *</label>
                <select
                  value={form.proposedSanctionedGroupId}
                  onChange={(e) => setForm({ ...form, proposedSanctionedGroupId: e.target.value })}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="">— Explicitly unmapped —</option>
                  {(groupsQuery.data?.content ?? []).map((group) => (
                    <option key={group.id} value={group.id}>{group.groupCode} — {group.title}</option>
                  ))}
                </select>
                <p className="mt-1 text-xs text-slate-500">Select an active group, or record an approved unmapped reason below.</p>
              </div>
              {!form.proposedSanctionedGroupId && (
                <>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Unmapped Reason *</label>
                    <select
                      required
                      value={form.unmappedReasonCode}
                      onChange={(e) => setForm({ ...form, unmappedReasonCode: e.target.value })}
                      className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                    >
                      <option value="">— Select reason —</option>
                      <option value="LEGACY_PENDING">Legacy reconciliation pending</option>
                      <option value="TEMPORARY_UNALLOCATED">Temporary unallocated post</option>
                      <option value="EXEMPT_CADRE">Exempt cadre</option>
                    </select>
                  </div>
                  <div className="col-span-2">
                    <label className="mb-1 block text-xs font-medium text-slate-600">Unmapped Justification *</label>
                    <textarea required rows={2} value={form.unmappedJustification}
                      onChange={(e) => setForm({ ...form, unmappedJustification: e.target.value })}
                      placeholder="Explain why this post is not yet mapped to a sanctioned group."
                      className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                  </div>
                </>
              )}
              <div className="col-span-2">
                <PostBusinessSelector
                  label="Administrative Reporting Post"
                  purpose="HIERARCHY_LINK"
                  value={administrativeReportingPost}
                  onChange={setAdministrativeReportingPost}
                  helpText="Optional. The post this seat reports to for administrative matters (leave sanction, APAR etc.) when different from the operational chain."
                />
              </div>
              <div className="col-span-2">
                <PostBusinessSelector
                  label="Accepting Authority Post"
                  purpose="HIERARCHY_LINK"
                  value={acceptingAuthorityPost}
                  onChange={setAcceptingAuthorityPost}
                  helpText="Optional. The post whose incumbent accepts the APAR for this seat."
                />
              </div>

              {/* Order reference */}
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Order Reference</label>
                <input
                  value={form.orderReference}
                  onChange={(e) => setForm({ ...form, orderReference: e.target.value })}
                  placeholder="Order / file reference (max 200 chars)"
                  maxLength={200}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>

              {/* Reason */}
              <div className="col-span-2">
                <label className="mb-1 block text-xs font-medium text-slate-600">Reason *</label>
                <textarea
                  required
                  value={form.reason}
                  onChange={(e) => setForm({ ...form, reason: e.target.value })}
                  rows={3}
                  placeholder="Justification for this request"
                  className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
            </div>
            <div className="flex gap-2">
              <PrimaryButton type="submit" disabled={createMutation.isPending || !isFormReady}>
                Submit Request
              </PrimaryButton>
              <SecondaryButton onClick={() => {
                setShowNewForm(false)
                setForm(emptyForm())
                setTargetPost(null)
                setOperationalReportingPost(null)
                setAdministrativeReportingPost(null)
                setAcceptingAuthorityPost(null)
              }}>Cancel</SecondaryButton>
            </div>
          </form>
        </Card>
      )}

      <Card className="mb-4">
        <div className="flex items-center gap-2">
          <label className="text-xs text-slate-500">Filter status:</label>
          <select
            value={statusFilter}
            onChange={(e) => {
              setStatusFilter(e.target.value)
              setPageIndex(0)
            }}
            className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
          >
            <option value="">All</option>
            <option value="PENDING_APPROVAL">Pending Approval</option>
            <option value="APPROVED">Approved</option>
            <option value="REJECTED">Rejected</option>
            <option value="WITHDRAWN">Withdrawn</option>
          </select>
        </div>
      </Card>

      <Card>
        {listQuery.isLoading && <LoadingState label="Loading requests..." />}
        {listQuery.isError && <ErrorState message="Could not load post requests." />}
        {listQuery.data?.content.length === 0 && <EmptyState message="No requests found." />}

        {(listQuery.data?.content.length ?? 0) > 0 && (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[700px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-xs text-slate-500">
                    <th className="py-2 pr-3">Request Number</th>
                    <th className="py-2 pr-3">Type</th>
                    <th className="py-2 pr-3">Proposed Title</th>
                    <th className="py-2 pr-3">Op. Reporting</th>
                    <th className="py-2 pr-3">Status</th>
                    <th className="py-2 pr-3">Submitted By</th>
                    <th className="py-2 pr-3">Submitted At (IST)</th>
                    <th className="py-2 pr-3">Decision By</th>
                    <th className="py-2 pr-3">Remarks</th>
                    <th className="py-2 pl-2" />
                  </tr>
                </thead>
                <tbody>
                  {listQuery.data!.content.map((req) => (
                    <tr key={req.id} className="border-b border-slate-100">
                      <td className="py-2 pr-3 font-mono text-xs">{req.requestNumber}</td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{req.requestType}</td>
                      <td className="py-2 pr-3">{req.proposedTitle ?? '—'}</td>
                      <td className="py-2 pr-3 text-xs text-slate-500">
                        {req.proposedOperationalReportingPostTitle ?? <span className="text-slate-300">—</span>}
                      </td>
                      <td className="py-2 pr-3">
                        <Badge tone={STATUS_TONE[req.status] ?? 'neutral'}>{req.status}</Badge>
                      </td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{req.submittedBy ?? '—'}</td>
                      <td className="py-2 pr-3 text-xs text-slate-400">
                        {formatInstantIST(req.submittedAt)}
                      </td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{req.reviewedBy ?? '—'}</td>
                      <td className="py-2 pr-3 text-xs text-slate-400">{req.reviewRemarks ?? '—'}</td>
                      <td className="py-2 pl-2">
                        {req.status === 'PENDING_APPROVAL' &&
                          canSubmit &&
                          req.submittedBy === me?.officialEmail && (
                            <SecondaryButton
                              onClick={() => {
                                if (confirm('Withdraw this request?')) {
                                  withdrawMutation.mutate(req.id)
                                }
                              }}
                              disabled={withdrawMutation.isPending}
                              className="py-1 text-xs text-red-600 hover:bg-red-50"
                            >
                              Withdraw
                            </SecondaryButton>
                          )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {listQuery.data!.number + 1} of {Math.max(1, listQuery.data!.totalPages)} (
                {listQuery.data!.totalElements} total)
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
