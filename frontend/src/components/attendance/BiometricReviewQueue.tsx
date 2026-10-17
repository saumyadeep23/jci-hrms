import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, UserCheck, X } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { useToast } from '../common/ToastProvider'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../common/ui'
import type { BiometricQueueRow, BiometricReviewDecisionRequest, BiometricReviewStatus } from '../../types/api'

const STATUS_TONE: Record<BiometricReviewStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PENDING_REVIEW: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  SUSPENDED: 'danger',
  RE_REGISTRATION_REQUIRED: 'warning',
}
const STATUS_LABELS: Record<BiometricReviewStatus, string> = {
  PENDING_REVIEW: 'Pending Review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  SUSPENDED: 'Suspended',
  RE_REGISTRATION_REQUIRED: 'Re-registration Required',
}
const MODE_LABELS = { STANDARD: 'Standard (in-person)', REMOTE: 'Remote' } as const

/** Admin review queue for biometric enrolments - the "Biometric Review" tab on EmployeeOnboardingPage, restricted server-side to SYSTEM_ADMIN/HR_ADMIN (BIOMETRIC_REVIEW_VIEW/BIOMETRIC_REVIEW_APPROVE). */
export function BiometricReviewQueue() {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [actingOnId, setActingOnId] = useState<number | null>(null)

  const { data, isLoading, isError } = useQuery({
    queryKey: ['biometric-review-queue'],
    queryFn: async () => (await apiClient.get<BiometricQueueRow[]>('/v1/admin/biometric')).data,
  })

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['biometric-review-queue'] })

  const decideMutation = useMutation({
    mutationFn: async ({ employeeId, status, reason }: { employeeId: number; status: BiometricReviewStatus; reason?: string }) => {
      const payload: BiometricReviewDecisionRequest = { status, reason }
      await apiClient.patch(`/v1/admin/biometric/${employeeId}/status`, payload)
    },
    onMutate: ({ employeeId }) => setActingOnId(employeeId),
    onSuccess: (_data, { status }) => {
      show({ tone: 'success', message: `Biometric enrolment ${STATUS_LABELS[status].toLowerCase()}.` })
      invalidate()
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not update this enrolment.') }),
    onSettled: () => setActingOnId(null),
  })

  const claimMutation = useMutation({
    mutationFn: async (employeeId: number) => apiClient.post(`/v1/admin/biometric/${employeeId}/claim`),
    onMutate: (employeeId) => setActingOnId(employeeId),
    onSuccess: () => {
      show({ tone: 'success', message: 'Remote review claimed - you can now decide it.' })
      invalidate()
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not claim this review.') }),
    onSettled: () => setActingOnId(null),
  })

  const decide = (employeeId: number, status: BiometricReviewStatus) => {
    let reason: string | undefined
    if (status === 'REJECTED' || status === 'SUSPENDED') {
      const entered = window.prompt(`Reason to ${status === 'REJECTED' ? 'reject' : 'suspend'} this enrolment:`)
      if (!entered || !entered.trim()) return
      reason = entered.trim()
    }
    decideMutation.mutate({ employeeId, status, reason })
  }

  if (isLoading) return <LoadingState label="Loading biometric enrolments..." />
  if (isError) return <ErrorState message="Could not load the biometric review queue." />

  const rows = data ?? []

  return (
    <Card>
      {rows.length === 0 && <EmptyState message="No biometric enrolments yet." />}
      {rows.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[960px] border-collapse text-sm">
            <thead>
              <tr className="border-b border-slate-300 text-left text-slate-500">
                <th className="py-2 pr-3">Employee</th>
                <th className="py-2 pr-3">Mode</th>
                <th className="py-2 pr-3">Version</th>
                <th className="py-2 pr-3">Enrolled</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2 pl-3">Actions</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.employeeId} className="border-b border-slate-100">
                  <td className="py-2 pr-3 font-medium">
                    {row.employeeCode} - {row.employeeName}
                  </td>
                  <td className="py-2 pr-3 text-xs text-slate-500">{MODE_LABELS[row.enrollmentMode]}</td>
                  <td className="py-2 pr-3 text-xs text-slate-500">v{row.templateVersion}</td>
                  <td className="py-2 pr-3 text-slate-500">{formatDate(row.enrolledAt)}</td>
                  <td className="py-2 pr-3">
                    <Badge tone={STATUS_TONE[row.reviewStatus]}>{STATUS_LABELS[row.reviewStatus]}</Badge>
                    {row.enrollmentMode === 'REMOTE' && (
                      <p className="mt-0.5 text-xs text-slate-400">
                        {row.assignedReviewerId ? `Claimed by reviewer #${row.assignedReviewerId}` : 'Unclaimed'}
                      </p>
                    )}
                  </td>
                  <td className="py-2 pl-3">
                    <div className="flex flex-wrap gap-1.5">
                      {row.enrollmentMode === 'REMOTE' && row.reviewStatus === 'PENDING_REVIEW' && !row.assignedReviewerId && (
                        <button
                          type="button"
                          disabled={actingOnId === row.employeeId}
                          onClick={() => claimMutation.mutate(row.employeeId)}
                          className="inline-flex items-center gap-1 rounded-md border border-brand-forest px-2 py-1 text-xs font-medium text-brand-forest hover:bg-emerald-50 disabled:opacity-50"
                        >
                          <UserCheck size={12} /> Claim
                        </button>
                      )}
                      {(row.reviewStatus === 'PENDING_REVIEW' || row.reviewStatus === 'SUSPENDED') && (
                        <button
                          type="button"
                          disabled={actingOnId === row.employeeId}
                          onClick={() => decide(row.employeeId, 'APPROVED')}
                          className="inline-flex items-center gap-1 rounded-md border border-emerald-300 bg-emerald-50 px-2 py-1 text-xs font-medium text-emerald-700 hover:bg-emerald-100 disabled:opacity-50"
                        >
                          <Check size={12} /> Approve
                        </button>
                      )}
                      {row.reviewStatus === 'PENDING_REVIEW' && (
                        <button
                          type="button"
                          disabled={actingOnId === row.employeeId}
                          onClick={() => decide(row.employeeId, 'REJECTED')}
                          className="inline-flex items-center gap-1 rounded-md border border-red-300 bg-red-50 px-2 py-1 text-xs font-medium text-red-700 hover:bg-red-100 disabled:opacity-50"
                        >
                          <X size={12} /> Reject
                        </button>
                      )}
                      {row.reviewStatus === 'APPROVED' && (
                        <button
                          type="button"
                          disabled={actingOnId === row.employeeId}
                          onClick={() => decide(row.employeeId, 'SUSPENDED')}
                          className="inline-flex items-center gap-1 rounded-md border border-amber-300 bg-amber-50 px-2 py-1 text-xs font-medium text-amber-700 hover:bg-amber-100 disabled:opacity-50"
                        >
                          <X size={12} /> Suspend
                        </button>
                      )}
                      {row.reviewStatus !== 'RE_REGISTRATION_REQUIRED' && (
                        <button
                          type="button"
                          disabled={actingOnId === row.employeeId}
                          onClick={() => decide(row.employeeId, 'RE_REGISTRATION_REQUIRED')}
                          className="inline-flex items-center gap-1 rounded-md border border-slate-300 px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-100 disabled:opacity-50"
                        >
                          Require Re-registration
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}
