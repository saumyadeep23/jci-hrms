import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle } from 'lucide-react'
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
import { describeApiErrorList } from '../../../lib/apiError'
import type { Page, PostCreationRequestResponse, ReconciliationRequestResponse } from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'
import { postCodeOf } from '../../../lib/postManagementLabels'

type QueueTab = 'creation' | 'recon'

export function PostApprovalsPage() {
  const { me } = useAuth()
  const queryClient = useQueryClient()
  const subject = me?.officialEmail

  const [tab, setTab] = useState<QueueTab>('creation')
  const [actionTarget, setActionTarget] = useState<{ id: number; requestNumber: string; type: 'creation' | 'recon'; action: 'approve' | 'reject'; subAction?: string } | null>(null)
  const [remarks, setRemarks] = useState('')
  const [expectedVersion, setExpectedVersion] = useState<number | undefined>()

  // Creation requests awaiting approval
  const creationQuery = useQuery({
    queryKey: ['pm-approvals-creation'],
    queryFn: async () =>
      (
        await apiClient.get<Page<PostCreationRequestResponse>>('/v1/post-requests', {
          params: { status: 'PENDING_APPROVAL', size: 50 },
        })
      ).data.content,
    enabled: tab === 'creation',
  })

  // Recon requests awaiting approval (SUBMITTED or CLEARANCE_SUBMITTED)
  const reconQuery = useQuery({
    queryKey: ['pm-approvals-recon'],
    queryFn: async () => {
      const [submitted, clearance] = await Promise.all([
        apiClient.get<Page<ReconciliationRequestResponse>>('/v1/recon-requests', {
          params: { status: 'SUBMITTED', size: 50 },
        }),
        apiClient.get<Page<ReconciliationRequestResponse>>('/v1/recon-requests', {
          params: { status: 'CLEARANCE_SUBMITTED', size: 50 },
        }),
      ])
      return [...submitted.data.content, ...clearance.data.content]
    },
    enabled: tab === 'recon',
  })

  const approveCreationMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<PostCreationRequestResponse>(`/v1/post-requests/${id}/approve`, { expectedVersion, remarks })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-creation'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setActionTarget(null)
      setRemarks('')
      setExpectedVersion(undefined)
    },
  })

  const rejectCreationMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<PostCreationRequestResponse>(`/v1/post-requests/${id}/reject`, { expectedVersion, remarks })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-creation'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setActionTarget(null)
      setRemarks('')
      setExpectedVersion(undefined)
    },
  })

  const approveHoldMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/approve-hold`, {
        expectedVersion,
        remarks,
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-recon'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      queryClient.invalidateQueries({ queryKey: ['pm-frozen-seats'] })
      setActionTarget(null)
      setRemarks('')
    },
  })

  const rejectHoldMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/reject-hold`, {
        expectedVersion,
        remarks,
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-recon'] })
      setActionTarget(null)
      setRemarks('')
    },
  })

  const approveClearanceMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/approve-clearance`, {
        expectedVersion,
        remarks,
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-recon'] })
      queryClient.invalidateQueries({ queryKey: ['pm-dashboard'] })
      setActionTarget(null)
      setRemarks('')
    },
  })

  const rejectClearanceMutation = useMutation({
    mutationFn: async (id: number) =>
      (await apiClient.post<ReconciliationRequestResponse>(`/v1/recon-requests/${id}/reject-clearance`, {
        expectedVersion,
        remarks,
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['pm-approvals-recon'] })
      setActionTarget(null)
      setRemarks('')
    },
  })

  const activeMutation =
    actionTarget?.type === 'creation'
      ? actionTarget.action === 'approve' ? approveCreationMutation : rejectCreationMutation
      : actionTarget?.subAction === 'approve-hold'
      ? approveHoldMutation
      : actionTarget?.subAction === 'reject-hold'
      ? rejectHoldMutation
      : actionTarget?.subAction === 'approve-clearance'
      ? approveClearanceMutation
      : rejectClearanceMutation

  function isSelfApproval(submittedBy: string | null | undefined) {
    return submittedBy === subject
  }

  return (
    <PostManagementLayout>
      <PageHeader
        title="Approvals"
        description="Unified work queue — post creation requests and reconciliation hold/clearance approvals. Self-approval is prohibited."
      />

      {/* Tab selector */}
      <div className="mb-4 flex gap-2">
        <button
          type="button"
          onClick={() => setTab('creation')}
          className={`rounded-md border px-3 py-1.5 text-sm font-medium ${
            tab === 'creation'
              ? 'border-brand-forest bg-brand-forest/5 text-brand-forest'
              : 'border-slate-200 text-slate-500 hover:text-slate-700'
          }`}
        >
          Post Creation Requests
          {(creationQuery.data?.length ?? 0) > 0 && (
            <span className="ml-1.5 rounded-full bg-amber-100 px-1.5 py-0.5 text-xs text-amber-700">
              {creationQuery.data?.length}
            </span>
          )}
        </button>
        <button
          type="button"
          onClick={() => setTab('recon')}
          className={`rounded-md border px-3 py-1.5 text-sm font-medium ${
            tab === 'recon'
              ? 'border-brand-forest bg-brand-forest/5 text-brand-forest'
              : 'border-slate-200 text-slate-500 hover:text-slate-700'
          }`}
        >
          Reconciliation / Hold
          {(reconQuery.data?.length ?? 0) > 0 && (
            <span className="ml-1.5 rounded-full bg-amber-100 px-1.5 py-0.5 text-xs text-amber-700">
              {reconQuery.data?.length}
            </span>
          )}
        </button>
      </div>

      {/* Action confirmation panel */}
      {actionTarget && (
        <Card className="mb-4 border-brand-forest/20 bg-brand-forest/5">
          <p className="mb-2 text-sm font-semibold text-slate-700">
            Confirm: {actionTarget.action === 'approve' ? 'Approve' : 'Reject'} request {actionTarget.requestNumber}
          </p>
          {activeMutation.isError && (
            <FormErrorBanner
              title="Action failed"
              errors={describeApiErrorList(activeMutation.error, 'Could not process.')}
            />
          )}
          <div className="space-y-2">
            <div>
              <label className="mb-1 block text-xs text-slate-600">Remarks</label>
              <input
                value={remarks}
                onChange={(e) => setRemarks(e.target.value)}
                placeholder={actionTarget.action === 'reject' ? 'Required: reason for rejection' : 'Optional remarks'}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            {actionTarget.type === 'recon' && (
              <div>
                <label className="mb-1 block text-xs text-slate-600">Expected Version (optimistic lock)</label>
                <input
                  type="number"
                  value={expectedVersion ?? ''}
                  onChange={(e) => setExpectedVersion(e.target.value ? Number(e.target.value) : undefined)}
                  className="w-40 rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
            )}
          </div>
          <div className="mt-3 flex gap-2">
            <PrimaryButton
              onClick={() => {
                if (actionTarget.type === 'creation') {
                  if (actionTarget.action === 'approve') approveCreationMutation.mutate(actionTarget.id)
                  else rejectCreationMutation.mutate(actionTarget.id)
                } else {
                  if (actionTarget.subAction === 'approve-hold') approveHoldMutation.mutate(actionTarget.id)
                  else if (actionTarget.subAction === 'reject-hold') rejectHoldMutation.mutate(actionTarget.id)
                  else if (actionTarget.subAction === 'approve-clearance') approveClearanceMutation.mutate(actionTarget.id)
                  else rejectClearanceMutation.mutate(actionTarget.id)
                }
              }}
              disabled={activeMutation.isPending || (actionTarget.action === 'reject' && !remarks)}
              className={actionTarget.action === 'reject' ? 'bg-red-600 hover:bg-red-700' : ''}
            >
              {activeMutation.isPending ? 'Processing…' : actionTarget.action === 'approve' ? 'Confirm Approve' : 'Confirm Reject'}
            </PrimaryButton>
            <SecondaryButton onClick={() => { setActionTarget(null); setRemarks('') }}>
              Cancel
            </SecondaryButton>
          </div>
        </Card>
      )}

      {/* Creation requests queue */}
      {tab === 'creation' && (
        <Card>
          {creationQuery.isLoading && <LoadingState label="Loading pending requests..." />}
          {creationQuery.isError && <ErrorState message="Could not load pending creation requests." />}
          {creationQuery.data?.length === 0 && <EmptyState message="No pending post creation requests." />}

          {(creationQuery.data?.length ?? 0) > 0 && (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[700px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-xs text-slate-500">
                    <th className="py-2 pr-3">Request Number</th>
                    <th className="py-2 pr-3">Type</th>
                    <th className="py-2 pr-3">Proposed Title</th>
                    <th className="py-2 pr-3">Submitted By</th>
                    <th className="py-2 pr-3">Submitted At (IST)</th>
                    <th className="py-2 pl-2">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {creationQuery.data!.map((req) => {
                    const selfApproval = isSelfApproval(req.submittedBy)
                    return (
                      <tr key={req.id} className="border-b border-slate-100">
                        <td className="py-2 pr-3 font-mono text-xs">{req.requestNumber}</td>
                        <td className="py-2 pr-3 text-xs text-slate-500">{req.requestType}</td>
                        <td className="py-2 pr-3">{req.proposedTitle ?? '—'}</td>
                        <td className="py-2 pr-3 text-xs text-slate-500">
                          {req.submittedBy ?? '—'}
                          {selfApproval && (
                            <span className="ml-1 text-amber-600" title="Self-approval prohibited">
                              <AlertTriangle size={11} className="inline" />
                            </span>
                          )}
                        </td>
                        <td className="py-2 pr-3 text-xs text-slate-400">
                          {formatInstantIST(req.submittedAt)}
                        </td>
                        <td className="py-2 pl-2">
                          {selfApproval ? (
                            <span className="text-xs text-amber-600">Self-approval not permitted</span>
                          ) : (
                            <div className="flex gap-1">
                              <PrimaryButton
                                onClick={() => { setExpectedVersion(req.version); setActionTarget({ id: req.id, requestNumber: req.requestNumber, type: 'creation', action: 'approve' }) }}
                                className="py-1 text-xs"
                              >
                                Approve
                              </PrimaryButton>
                              <SecondaryButton
                                onClick={() => { setExpectedVersion(req.version); setActionTarget({ id: req.id, requestNumber: req.requestNumber, type: 'creation', action: 'reject' }) }}
                                className="py-1 text-xs text-red-600 hover:bg-red-50"
                              >
                                Reject
                              </SecondaryButton>
                            </div>
                          )}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}

      {/* Reconciliation approvals queue */}
      {tab === 'recon' && (
        <Card>
          {reconQuery.isLoading && <LoadingState label="Loading pending reconciliation approvals..." />}
          {reconQuery.isError && <ErrorState message="Could not load reconciliation approvals. V143 may not be applied." />}
          {reconQuery.data?.length === 0 && <EmptyState message="No pending reconciliation approvals." />}

          {(reconQuery.data?.length ?? 0) > 0 && (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[760px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-xs text-slate-500">
                    <th className="py-2 pr-3">Request Number</th>
                    <th className="py-2 pr-3">Post</th>
                    <th className="py-2 pr-3">Stage</th>
                    <th className="py-2 pr-3">Submitted By</th>
                    <th className="py-2 pr-3">Submitted At (IST)</th>
                    <th className="py-2 pl-2">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {reconQuery.data!.map((req) => {
                    const isHoldStage = req.status === 'SUBMITTED'
                    const selfApproval = isSelfApproval(req.submittedBy)
                    return (
                      <tr key={req.id} className="border-b border-slate-100">
                        <td className="py-2 pr-3 font-mono text-xs">{req.requestNumber}</td>
                        <td className="py-2 pr-3">
                          <span className="font-semibold text-slate-800">{req.targetPostTitle}</span>
                          <span className="ml-1 font-mono text-xs text-slate-500">
                            {postCodeOf({ businessPostCode: req.targetBusinessPostCode, postCode: req.targetPostCode })}
                          </span>
                        </td>
                        <td className="py-2 pr-3">
                          <Badge tone={isHoldStage ? 'warning' : 'brand'}>
                            {isHoldStage ? 'Hold Approval' : 'Clearance Approval'}
                          </Badge>
                        </td>
                        <td className="py-2 pr-3 text-xs text-slate-500">
                          {req.submittedBy ?? '—'}
                          {selfApproval && (
                            <span className="ml-1 text-amber-600" title="Self-approval prohibited">
                              <AlertTriangle size={11} className="inline" />
                            </span>
                          )}
                        </td>
                        <td className="py-2 pr-3 text-xs text-slate-400">
                          {formatInstantIST(req.submittedAt)}
                        </td>
                        <td className="py-2 pl-2">
                          {selfApproval ? (
                            <span className="text-xs text-amber-600">Self-approval not permitted</span>
                          ) : (
                            <div className="flex gap-1">
                              <PrimaryButton
                                onClick={() => {
                                  setExpectedVersion(req.version)
                                  setActionTarget({
                                    id: req.id,
                                    requestNumber: req.requestNumber,
                                    type: 'recon',
                                    action: 'approve',
                                    subAction: isHoldStage ? 'approve-hold' : 'approve-clearance',
                                  })
                                }}
                                className="py-1 text-xs"
                              >
                                Approve
                              </PrimaryButton>
                              <SecondaryButton
                                onClick={() => {
                                  setExpectedVersion(req.version)
                                  setActionTarget({
                                    id: req.id,
                                    requestNumber: req.requestNumber,
                                    type: 'recon',
                                    action: 'reject',
                                    subAction: isHoldStage ? 'reject-hold' : 'reject-clearance',
                                  })
                                }}
                                className="py-1 text-xs text-red-600 hover:bg-red-50"
                              >
                                Reject
                              </SecondaryButton>
                            </div>
                          )}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}
    </PostManagementLayout>
  )
}
