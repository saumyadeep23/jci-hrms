import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { describeApiError } from '../../../lib/apiError'
import { formatDate } from '../../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../../../components/common/ui'
import { inr } from '../../payroll/trust/loans/cpfEligibilityUi'
import type { CpfApplicationResponse, EmployeeResponse, JciEccsLoanRequestResponse } from '../../../types/api'

const CPF_STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  APPLIED: 'warning',
  SANCTIONED: 'warning',
  DISBURSED: 'success',
  CLOSED: 'neutral',
  REJECTED: 'danger',
}
const REQUEST_STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
}
const REQUEST_TYPE_LABEL: Record<string, string> = { NEW_LOAN: 'New Loan', RESTRUCTURE: 'Restructure', TOPUP: 'Top-up' }

interface UnifiedApplicationRow {
  scheme: 'CPF' | 'JCIECCS'
  key: string
  reference: string
  type: string
  amount: number | null
  submittedAt: string
  status: string
  remarks: string | null
  pendingRequest: JciEccsLoanRequestResponse | null
}

/**
 * My Applications (merged Loans & Advances dashboard) - the employee's own CPF withdrawal/loan
 * applications (cpf_application, any status - CpfApplicationController's self-scoped
 * /employee/{employeeCode}) and JCIECCS new-loan/restructure/top-up requests (jcieccs_loan_request,
 * JciEccsLoanRequestController's /mine). JCIECCS PENDING requests can be withdrawn here; CPF applications
 * have no such endpoint in CpfApplicationController today, so no withdraw action is offered for them.
 */
export function MyApplicationsTab() {
  const { employeeId } = useAuth()
  const queryClient = useQueryClient()
  const [withdrawingId, setWithdrawingId] = useState<number | null>(null)

  const meQuery = useQuery({
    queryKey: ['employee', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${employeeId}`)).data,
    enabled: employeeId !== null,
  })

  const cpfQuery = useQuery({
    queryKey: ['my-cpf-applications', meQuery.data?.employeeCode],
    queryFn: async () =>
      (await apiClient.get<CpfApplicationResponse[]>(`/v1/payroll/trust/withdrawal-applications/employee/${meQuery.data!.employeeCode}`)).data,
    enabled: meQuery.data != null,
  })

  const jciEccsQuery = useQuery({
    queryKey: ['jcieccs-loan-requests-mine'],
    queryFn: async () => (await apiClient.get<JciEccsLoanRequestResponse[]>('/jcieccs/loan-requests/mine')).data,
    enabled: employeeId !== null,
  })

  const withdrawMutation = useMutation({
    mutationFn: async (request: JciEccsLoanRequestResponse) =>
      (await apiClient.post(`/jcieccs/loan-requests/${request.id}/withdraw`, null, { params: { expectedVersion: request.version } })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['jcieccs-loan-requests-mine'] })
      setWithdrawingId(null)
    },
    onError: () => setWithdrawingId(null),
  })

  const rows: UnifiedApplicationRow[] = useMemo(() => {
    const cpfRows: UnifiedApplicationRow[] = (cpfQuery.data ?? []).map((a) => ({
      scheme: 'CPF',
      key: `cpf-${a.id}`,
      reference: a.applicationNumber,
      type: a.purposeCode,
      amount: a.sanctionedAmount ?? a.appliedAmount,
      submittedAt: a.createdAt,
      status: a.status,
      remarks: null,
      pendingRequest: null,
    }))
    const jciEccsRows: UnifiedApplicationRow[] = (jciEccsQuery.data ?? []).map((r) => ({
      scheme: 'JCIECCS',
      key: `jcieccs-${r.id}`,
      reference: r.requestNo,
      type: REQUEST_TYPE_LABEL[r.requestType] ?? r.requestType,
      amount: r.requestedAmount,
      submittedAt: r.submittedAt,
      status: r.status,
      remarks: r.reviewRemarks,
      pendingRequest: r.status === 'PENDING' ? r : null,
    }))
    return [...cpfRows, ...jciEccsRows].sort((a, b) => new Date(b.submittedAt).getTime() - new Date(a.submittedAt).getTime())
  }, [cpfQuery.data, jciEccsQuery.data])

  const isLoading = meQuery.isLoading || (cpfQuery.isLoading && meQuery.data != null) || jciEccsQuery.isLoading
  const isError = cpfQuery.isError || jciEccsQuery.isError

  if (isLoading) return <LoadingState label="Loading your applications..." />
  if (isError) return <ErrorState message={describeApiError(cpfQuery.error ?? jciEccsQuery.error, 'Could not load your applications.')} />
  if (rows.length === 0) return <EmptyState message="You have not submitted any CPF or JCIECCS applications yet." />

  return (
    <Card className="overflow-x-auto p-0">
      <table aria-label="My applications" className="w-full min-w-[680px] border-collapse text-sm">
        <thead>
          <tr className="border-b border-slate-200 bg-slate-50 text-left text-xs text-slate-500">
            <th className="py-2 px-4">Scheme</th>
            <th className="py-2 px-4">Reference</th>
            <th className="py-2 px-4">Type / Purpose</th>
            <th className="py-2 px-4 text-right">Amount</th>
            <th className="py-2 px-4">Submitted</th>
            <th className="py-2 px-4">Status</th>
            <th className="py-2 px-4">Remarks</th>
            <th className="py-2 px-4"></th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.key} className="border-b border-slate-100">
              <td className="py-2 px-4 text-xs font-medium text-slate-500">{row.scheme}</td>
              <td className="py-2 px-4 font-medium text-slate-700">{row.reference}</td>
              <td className="py-2 px-4 text-slate-600">{row.type}</td>
              <td className="py-2 px-4 text-right tabular-nums">{row.amount != null ? `₹${inr(row.amount)}` : '-'}</td>
              <td className="py-2 px-4 text-xs text-slate-500">{formatDate(row.submittedAt)}</td>
              <td className="py-2 px-4">
                <Badge tone={(row.scheme === 'CPF' ? CPF_STATUS_TONE : REQUEST_STATUS_TONE)[row.status] ?? 'neutral'}>{row.status}</Badge>
              </td>
              <td className="py-2 px-4 text-xs text-slate-500">{row.remarks ?? '-'}</td>
              <td className="py-2 px-4">
                {row.pendingRequest && (
                  <SecondaryButton
                    onClick={() => {
                      setWithdrawingId(row.pendingRequest!.id)
                      withdrawMutation.mutate(row.pendingRequest!)
                    }}
                    disabled={withdrawMutation.isPending && withdrawingId === row.pendingRequest.id}
                  >
                    {withdrawMutation.isPending && withdrawingId === row.pendingRequest.id ? 'Withdrawing...' : 'Withdraw'}
                  </SecondaryButton>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {withdrawMutation.isError && (
        <div className="p-4">
          <ErrorState message={describeApiError(withdrawMutation.error, 'Could not withdraw the request.')} />
        </div>
      )}
    </Card>
  )
}
