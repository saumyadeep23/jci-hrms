import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../../../components/common/ui'
import { inr } from '../../payroll/trust/loans/cpfEligibilityUi'
import { CpfLoanDetailDrawer } from '../../payroll/trust/loans/CpfLoanDetailDrawer'
import { JciEccsLoanDetailDrawer } from './JciEccsLoanDetailDrawer'
import type { CpfLoanApplicationResponse, JciEccsLoanResponse } from '../../../types/api'

type SchemeFilter = 'ALL' | 'CPF' | 'JCIECCS'

interface UnifiedLoanRow {
  scheme: 'CPF' | 'JCIECCS'
  key: string
  reference: string
  product: string
  status: string
  sanctioned: number
  outstanding: number
  installment: number
}

const CPF_STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  APPLIED: 'warning',
  SANCTIONED: 'warning',
  DISBURSED: 'success',
  CLOSED: 'neutral',
  REJECTED: 'danger',
}
const JCIECCS_STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  ACTIVE: 'success',
  PENDING: 'warning',
  RESTRUCTURED: 'neutral',
  CLOSED: 'neutral',
  DEFAULTED: 'danger',
  WRITTEN_OFF: 'danger',
}

/**
 * My Loans (merged Loans & Advances dashboard) - the authenticated employee's own CPF Trust loans
 * (cpf_loan_applications, any status) and JCIECCS loans (jcieccs_loan, any status), side by side with an
 * All/CPF/JCIECCS filter. Both lists come from newly self-widened endpoints (@cpfLoanSec.isSelf /
 * @jciEccsSec.isSelf) - never the admin "all employees" listings. A migrated/legacy loan surfaces exactly
 * the same way an ordinary one does; there is no separate "migrated" flag to render specially for either
 * scheme today, so none is invented here.
 */
export function MyLoansTab() {
  const { employeeId } = useAuth()
  const [filter, setFilter] = useState<SchemeFilter>('ALL')
  const [openCpfLoan, setOpenCpfLoan] = useState<CpfLoanApplicationResponse | null>(null)
  const [openJciEccsLoan, setOpenJciEccsLoan] = useState<JciEccsLoanResponse | null>(null)

  const cpfQuery = useQuery({
    queryKey: ['my-cpf-loans', employeeId],
    queryFn: async () => (await apiClient.get<CpfLoanApplicationResponse[]>(`/v1/payroll/trust/loans/employee/${employeeId}`)).data,
    enabled: employeeId !== null,
  })
  const jciEccsQuery = useQuery({
    queryKey: ['my-jcieccs-loans', employeeId],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>(`/jcieccs/loans/employee/${employeeId}`)).data,
    enabled: employeeId !== null,
  })

  const rows: UnifiedLoanRow[] = useMemo(() => {
    const cpfRows: UnifiedLoanRow[] = (cpfQuery.data ?? []).map((l) => ({
      scheme: 'CPF',
      key: `cpf-${l.id}`,
      reference: l.loanApplicationNo,
      product: l.loanType === 'REFUNDABLE_LOAN' ? l.purpose : `${l.purpose} (Withdrawal)`,
      status: l.status,
      sanctioned: l.sanctionedAmount || l.appliedAmount,
      outstanding: l.outstandingBalance,
      installment: l.monthlyRecoveryPrincipal + l.monthlyRecoveryInterest,
    }))
    const jciEccsRows: UnifiedLoanRow[] = (jciEccsQuery.data ?? []).map((l) => ({
      scheme: 'JCIECCS',
      key: `jcieccs-${l.id}`,
      reference: l.loanIssueId,
      product: l.productCode === 'TERM' ? 'Term Loan' : 'Emergency Loan',
      status: l.status,
      sanctioned: l.sanctionedAmount,
      outstanding: l.outstandingPrincipal,
      installment: l.monthlyPrincipalInstallment,
    }))
    return [...cpfRows, ...jciEccsRows]
  }, [cpfQuery.data, jciEccsQuery.data])

  const filteredRows = filter === 'ALL' ? rows : rows.filter((r) => r.scheme === filter)
  const isLoading = (cpfQuery.isLoading && employeeId !== null) || (jciEccsQuery.isLoading && employeeId !== null)
  const isError = cpfQuery.isError || jciEccsQuery.isError

  function openRow(row: UnifiedLoanRow) {
    if (row.scheme === 'CPF') {
      const loan = (cpfQuery.data ?? []).find((l) => `cpf-${l.id}` === row.key)
      if (loan) setOpenCpfLoan(loan)
    } else {
      const loan = (jciEccsQuery.data ?? []).find((l) => `jcieccs-${l.id}` === row.key)
      if (loan) setOpenJciEccsLoan(loan)
    }
  }

  return (
    <div>
      <div className="mb-4 flex gap-2">
        {(['ALL', 'CPF', 'JCIECCS'] as const).map((f) => (
          <button
            key={f}
            type="button"
            onClick={() => setFilter(f)}
            className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              filter === f ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {f === 'ALL' ? 'All' : f === 'CPF' ? 'CPF Trust' : 'JCIECCS'}
          </button>
        ))}
      </div>

      {isLoading && <LoadingState label="Loading your loans..." />}
      {isError && <ErrorState message={describeApiError(cpfQuery.error ?? jciEccsQuery.error, 'Could not load your loans.')} />}
      {!isLoading && !isError && filteredRows.length === 0 && <EmptyState message="You have no loans under this filter yet." />}

      {!isLoading && !isError && filteredRows.length > 0 && (
        <Card className="overflow-x-auto p-0">
          <table aria-label="My loans" className="w-full min-w-[640px] border-collapse text-sm">
            <thead>
              <tr className="border-b border-slate-200 bg-slate-50 text-left text-xs text-slate-500">
                <th className="py-2 px-4">Scheme</th>
                <th className="py-2 px-4">Reference</th>
                <th className="py-2 px-4">Product / Purpose</th>
                <th className="py-2 px-4 text-right">Sanctioned</th>
                <th className="py-2 px-4 text-right">Outstanding</th>
                <th className="py-2 px-4 text-right">Installment</th>
                <th className="py-2 px-4">Status</th>
              </tr>
            </thead>
            <tbody>
              {filteredRows.map((row) => (
                <tr
                  key={row.key}
                  onClick={() => openRow(row)}
                  className="cursor-pointer border-b border-slate-100 hover:bg-slate-50"
                >
                  <td className="py-2 px-4 text-xs font-medium text-slate-500">{row.scheme}</td>
                  <td className="py-2 px-4 font-medium text-slate-700">{row.reference}</td>
                  <td className="py-2 px-4 text-slate-600">{row.product}</td>
                  <td className="py-2 px-4 text-right tabular-nums">₹{inr(row.sanctioned)}</td>
                  <td className="py-2 px-4 text-right tabular-nums">₹{inr(row.outstanding)}</td>
                  <td className="py-2 px-4 text-right tabular-nums">₹{inr(row.installment)}</td>
                  <td className="py-2 px-4">
                    <Badge tone={(row.scheme === 'CPF' ? CPF_STATUS_TONE : JCIECCS_STATUS_TONE)[row.status] ?? 'neutral'}>{row.status}</Badge>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {openCpfLoan && (
        <CpfLoanDetailDrawer loan={openCpfLoan} onClose={() => setOpenCpfLoan(null)} onSettle={() => {}} hideTabs={['settlement', 'audit']} />
      )}
      {openJciEccsLoan && <JciEccsLoanDetailDrawer loan={openJciEccsLoan} onClose={() => setOpenJciEccsLoan(null)} />}
    </div>
  )
}
