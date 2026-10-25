import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { Modal } from '../../../components/common/Modal'
import { describeApiError } from '../../../lib/apiError'
import { formatDate } from '../../../lib/date'
import type { JciEccsLoanRequestResponse, JciEccsLoanRequestStatus } from '../../../types/api'

const today = () => new Date().toISOString().slice(0, 10)

const STATUS_TONE: Record<JciEccsLoanRequestStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
}
const TYPE_LABEL: Record<string, string> = { NEW_LOAN: 'New Loan', RESTRUCTURE: 'Restructure', TOPUP: 'Top-up' }

/**
 * Route: /jcieccs/loans/requests - the review queue for employee-submitted JCIECCS loan/restructure/
 * top-up requests (JciEccsLoanRequestController, section 5/6 of the merged Loans & Advances dashboard
 * spec). Approve/reject require JCIECCS_APPROVE (or the legacy COOP_ADMIN role) - the checker-tier
 * permission V94 grants to JCIECCS_ADMIN, not JCIECCS_PREPARE (maker-tier, JCIECCS_MAKER only), so a
 * maker who can prepare/initiate cannot also approve what someone else submitted here. An employee can
 * never approve their own request - neither via role (EMPLOYEE never holds JCIECCS_APPROVE/COOP_ADMIN)
 * nor, if they separately hold admin authority, by being the request's own submitter (the backend
 * additionally rejects that self-review case regardless of what this button shows).
 */
export function LoanRequestsAdminPage() {
  const { hasPermission, hasRole } = useAuth()
  const canReview = hasPermission('JCIECCS_APPROVE') || hasRole('COOP_ADMIN')
  const queryClient = useQueryClient()
  const [statusFilter, setStatusFilter] = useState<JciEccsLoanRequestStatus | 'ALL'>('PENDING')
  const [reviewing, setReviewing] = useState<{ request: JciEccsLoanRequestResponse; action: 'approve' | 'reject' } | null>(null)

  const requestsQuery = useQuery({
    queryKey: ['jcieccs-loan-requests-admin', statusFilter],
    queryFn: async () =>
      (
        await apiClient.get<JciEccsLoanRequestResponse[]>('/jcieccs/loan-requests', {
          params: statusFilter === 'ALL' ? undefined : { status: statusFilter },
        })
      ).data,
  })

  function closeReview() {
    setReviewing(null)
    queryClient.invalidateQueries({ queryKey: ['jcieccs-loan-requests-admin'] })
  }

  return (
    <div>
      <PageHeader
        title="JCIECCS Loan Requests"
        description="Review employee-submitted new loan, restructure, and top-up requests. Approving executes the real loan action; rejecting leaves everything unchanged."
      />

      <div className="mb-4 flex gap-2">
        {(['PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'ALL'] as const).map((s) => (
          <button
            key={s}
            type="button"
            onClick={() => setStatusFilter(s)}
            className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              statusFilter === s ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {s}
          </button>
        ))}
      </div>

      {requestsQuery.isLoading && <LoadingState label="Loading requests..." />}
      {requestsQuery.isError && <ErrorState message={describeApiError(requestsQuery.error, 'Could not load loan requests.')} />}
      {requestsQuery.data && requestsQuery.data.length === 0 && <EmptyState message="No requests under this filter." />}

      {requestsQuery.data && requestsQuery.data.length > 0 && (
        <Card className="overflow-x-auto p-0">
          <table aria-label="JCIECCS loan requests" className="w-full min-w-[760px] border-collapse text-sm">
            <thead>
              <tr className="border-b border-slate-200 bg-slate-50 text-left text-xs text-slate-500">
                <th className="py-2 px-4">Reference</th>
                <th className="py-2 px-4">Employee</th>
                <th className="py-2 px-4">Type</th>
                <th className="py-2 px-4">Product / Loan</th>
                <th className="py-2 px-4 text-right">Amount</th>
                <th className="py-2 px-4">Submitted</th>
                <th className="py-2 px-4">Status</th>
                <th className="py-2 px-4"></th>
              </tr>
            </thead>
            <tbody>
              {requestsQuery.data.map((r) => (
                <tr key={r.id} className="border-b border-slate-100">
                  <td className="py-2 px-4 font-medium text-slate-700">{r.requestNo}</td>
                  <td className="py-2 px-4 text-slate-600">
                    {r.employeeName ?? '-'} <span className="text-slate-400">{r.employeeCode}</span>
                  </td>
                  <td className="py-2 px-4 text-slate-600">{TYPE_LABEL[r.requestType] ?? r.requestType}</td>
                  <td className="py-2 px-4 text-slate-600">{r.productCode ?? r.targetLoanIssueId ?? '-'}</td>
                  <td className="py-2 px-4 text-right tabular-nums">{r.requestedAmount != null ? `₹${r.requestedAmount.toLocaleString('en-IN')}` : '-'}</td>
                  <td className="py-2 px-4 text-xs text-slate-500">{formatDate(r.submittedAt)}</td>
                  <td className="py-2 px-4">
                    <Badge tone={STATUS_TONE[r.status]}>{r.status}</Badge>
                  </td>
                  <td className="py-2 px-4">
                    {r.status === 'PENDING' && canReview && (
                      <div className="flex gap-1">
                        <SecondaryButton onClick={() => setReviewing({ request: r, action: 'approve' })}>Approve</SecondaryButton>
                        <SecondaryButton onClick={() => setReviewing({ request: r, action: 'reject' })}>Reject</SecondaryButton>
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {reviewing && <ReviewModal request={reviewing.request} action={reviewing.action} onClose={closeReview} />}
    </div>
  )
}

function ReviewModal({
  request,
  action,
  onClose,
}: {
  request: JciEccsLoanRequestResponse
  action: 'approve' | 'reject'
  onClose: () => void
}) {
  const [effectiveDate, setEffectiveDate] = useState(today())
  const [remarks, setRemarks] = useState('')

  const mutation = useMutation({
    mutationFn: async () => {
      if (action === 'approve') {
        return (
          await apiClient.post(`/jcieccs/loan-requests/${request.id}/approve`, {
            effectiveDate,
            remarks: remarks.trim() === '' ? null : remarks,
            expectedVersion: request.version,
          })
        ).data
      }
      return (
        await apiClient.post(`/jcieccs/loan-requests/${request.id}/reject`, {
          remarks: remarks.trim() === '' ? null : remarks,
          expectedVersion: request.version,
        })
      ).data
    },
    onSuccess: onClose,
  })

  return (
    <Modal title={`${action === 'approve' ? 'Approve' : 'Reject'} ${request.requestNo}`} onClose={onClose}>
      <div className="space-y-3">
        <p className="text-sm text-slate-600">
          {TYPE_LABEL[request.requestType] ?? request.requestType} for {request.employeeName} ({request.employeeCode})
          {request.requestedAmount != null && <> - ₹{request.requestedAmount.toLocaleString('en-IN')}</>}
          {request.requestedTenureMonths != null && <>, {request.requestedTenureMonths} months</>}
        </p>
        {request.reason && <p className="text-xs text-slate-400">Reason: {request.reason}</p>}

        {action === 'approve' && (
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Effective / Sanction Date</label>
            <input
              type="date"
              value={effectiveDate}
              onChange={(e) => setEffectiveDate(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        )}
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Remarks</label>
          <textarea
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            rows={2}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>

        {mutation.isError && (
          <ErrorState message={describeApiError(mutation.error, action === 'approve' ? 'Could not approve this request.' : 'Could not reject this request.')} />
        )}

        <div className="flex gap-2 border-t border-slate-100 pt-3">
          <SecondaryButton onClick={onClose} className="flex-1 justify-center">
            Cancel
          </SecondaryButton>
          <PrimaryButton onClick={() => mutation.mutate()} disabled={mutation.isPending} className="flex-1 justify-center">
            {mutation.isPending ? 'Saving...' : action === 'approve' ? 'Approve & Execute' : 'Reject'}
          </PrimaryButton>
        </div>
      </div>
    </Modal>
  )
}
