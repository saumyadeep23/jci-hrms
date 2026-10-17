import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { Badge, ErrorState, LoadingState, PageHeader } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'
import type { JciEccsLoanResponse, JciEccsLoanScheduleResponse, JciEccsMemberResponse } from '../../../types/api'

const inr = (n: number) => `₹${n.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

/** Route: /jcieccs/loans/active - GET /api/jcieccs/loans (Phase 4; previously no list-all endpoint
 * existed). Defaults to ACTIVE; click a row to load its installment schedule below. */
export function ActiveLoansPage() {
  const [loanId, setLoanId] = useState<number | null>(null)
  const [search, setSearch] = useState('')
  const [product, setProduct] = useState<'ALL' | 'TERM' | 'EMERGENCY'>('ALL')
  const [sortBy, setSortBy] = useState<'loanIssueId' | 'disbursementDate' | 'sanctionedAmount' | 'outstandingPrincipal'>('disbursementDate')
  const [ascending, setAscending] = useState(false)

  const loansQuery = useQuery({
    queryKey: ['jcieccs-loans', 'ACTIVE'],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans', { params: { status: 'ACTIVE' } })).data,
  })

  const scheduleQuery = useQuery({
    queryKey: ['jcieccs-loan-schedule', loanId],
    queryFn: async () => (await apiClient.get<JciEccsLoanScheduleResponse[]>(`/jcieccs/loans/${loanId}/schedule`)).data,
    enabled: loanId !== null,
  })
  const membersQuery = useQuery({
    queryKey: ['jcieccs-members'],
    queryFn: async () => (await apiClient.get<JciEccsMemberResponse[]>('/jcieccs/members')).data,
  })
  const members = useMemo(() => new Map((membersQuery.data ?? []).map((member) => [member.id, member])), [membersQuery.data])
  const visibleLoans = useMemo(() => {
    const needle = search.trim().toLowerCase()
    return (loansQuery.data ?? []).filter((loan) => {
      const member = members.get(loan.memberId)
      return (product === 'ALL' || loan.productCode === product) && (!needle || [loan.loanIssueId, loan.productCode, member?.membershipCode, member?.memberName, String(member?.employeeId ?? '')]
        .some((value) => value?.toLowerCase().includes(needle)))
    }).sort((left, right) => {
      const a = left[sortBy]; const b = right[sortBy]
      const comparison = typeof a === 'number' && typeof b === 'number' ? a - b : String(a).localeCompare(String(b))
      return ascending ? comparison : -comparison
    })
  }, [ascending, loansQuery.data, members, product, search, sortBy])
  const selectedLoan = (loansQuery.data ?? []).find((loan) => loan.id === loanId)
  const selectedMember = selectedLoan ? members.get(selectedLoan.memberId) : null
  const interestArrears = (scheduleQuery.data ?? []).filter((row) => row.status === 'OVERDUE' || row.status === 'PARTIAL')
    .reduce((sum, row) => sum + Math.max(0, row.interestDue - row.interestPaid), 0)

  return (
    <div>
      <PageHeader title="Active Loans" description="Term (TE-) & Emergency (EM-) loans - click a row to view its installment schedule" />

      <div className="mb-3 grid gap-3 rounded-md border border-slate-200 bg-slate-50 p-3 lg:grid-cols-[1fr_auto_auto_auto]">
        <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search loan, member, membership or employee code" className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm" />
        <select value={product} onChange={(e) => setProduct(e.target.value as typeof product)} className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm"><option value="ALL">All loan types</option><option value="TERM">Term loans</option><option value="EMERGENCY">Emergency loans</option></select>
        <select value={sortBy} onChange={(e) => setSortBy(e.target.value as typeof sortBy)} className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm"><option value="disbursementDate">Sort: Latest disbursal</option><option value="loanIssueId">Sort: Loan number</option><option value="sanctionedAmount">Sort: Original amount</option><option value="outstandingPrincipal">Sort: Outstanding</option></select>
        <button onClick={() => setAscending(!ascending)} className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm font-medium text-slate-700">{ascending ? 'Ascending ↑' : 'Descending ↓'}</button>
      </div>
      {loansQuery.data && <p className="mb-2 text-xs text-slate-500">Showing {visibleLoans.length} of {loansQuery.data.length} active loans</p>}

      {loansQuery.isLoading && <LoadingState label="Loading active loans..." />}
      {loansQuery.isError && <ErrorState message={describeApiError(loansQuery.error, 'Could not load active loans.')} />}

      {loansQuery.data && (
        <div className="mb-6 overflow-x-auto rounded-md border border-slate-200 bg-white">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2">Loan No</th>
                <th className="px-3 py-2">Member</th>
                <th className="px-3 py-2">Type</th>
                <th className="px-3 py-2">Disbursement Date</th>
                <th className="px-3 py-2 text-right">Original Principal</th>
                <th className="px-3 py-2 text-right">Interest Rate</th>
                <th className="px-3 py-2 text-right">Tenure</th>
                <th className="px-3 py-2 text-right">Outstanding Principal</th>
                <th className="px-3 py-2 text-right">Principal Recovered</th>
                <th className="px-3 py-2">Status</th>
              </tr>
            </thead>
            <tbody>
              {visibleLoans.map((l) => {
                const member = members.get(l.memberId)
                const recovered = l.disbursedAmount - l.outstandingPrincipal
                return (
                <tr
                  key={l.id}
                  onClick={() => setLoanId(l.id)}
                  className={`cursor-pointer border-b border-slate-100 last:border-0 hover:bg-slate-50 ${loanId === l.id ? 'bg-brand-forest/5' : ''}`}
                >
                  <td className="px-3 py-2 font-medium text-slate-800">{l.loanIssueId}</td>
                  <td className="px-3 py-2"><div className="font-medium text-slate-700">{member?.memberName ?? '--'}</div><div className="text-xs text-slate-500">{member?.membershipCode ?? '--'} · Emp. {member?.employeeId ?? '--'}</div></td>
                  <td className="px-3 py-2">{l.productCode}</td>
                  <td className="px-3 py-2">{l.disbursementDate}</td>
                  <td className="px-3 py-2 text-right">{inr(l.sanctionedAmount)}</td>
                  <td className="px-3 py-2 text-right">{l.annualInterestRate.toFixed(2)}%</td>
                  <td className="px-3 py-2 text-right">{l.tenureMonths} mo<div className="text-xs text-slate-500">EMI P {inr(l.monthlyPrincipalInstallment)}</div></td>
                  <td className="px-3 py-2 text-right">{inr(l.outstandingPrincipal)}</td>
                  <td className="px-3 py-2 text-right">{inr(recovered)}<div className="text-xs text-slate-500">{l.disbursedAmount ? ((recovered / l.disbursedAmount) * 100).toFixed(1) : '0.0'}%</div></td>
                  <td className="px-3 py-2">
                    <Badge tone={l.status === 'ACTIVE' ? 'success' : l.status === 'CLOSED' ? 'neutral' : 'warning'}>{l.status}</Badge>
                  </td>
                </tr>
              )})}
              {visibleLoans.length === 0 && (
                <tr>
                  <td colSpan={10} className="px-3 py-6 text-center text-sm text-slate-400">
                    No loans match these filters.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {loanId && (
        <>
          {selectedLoan && (
            <div className="mb-4 rounded-md border border-slate-200 bg-white p-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div><p className="text-lg font-semibold text-slate-800">{selectedLoan.loanIssueId} · {selectedLoan.productCode}</p><p className="text-sm text-slate-500">{selectedMember?.memberName ?? '--'} · {selectedMember?.membershipCode ?? '--'} · Employee {selectedMember?.employeeId ?? '--'}</p></div>
                <Badge tone="success">{selectedLoan.status}</Badge>
              </div>
              <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
                <LoanMetric label="Original principal" value={inr(selectedLoan.disbursedAmount)} />
                <LoanMetric label="Outstanding principal" value={inr(selectedLoan.outstandingPrincipal)} />
                <LoanMetric label="Principal recovered" value={inr(selectedLoan.disbursedAmount - selectedLoan.outstandingPrincipal)} />
                <LoanMetric label="Principal EMI" value={inr(selectedLoan.monthlyPrincipalInstallment)} />
                <LoanMetric label="Total outstanding incl. interest arrears" value={inr(selectedLoan.outstandingPrincipal + interestArrears)} />
              </div>
              <p className="mt-3 text-xs text-slate-500">Sanctioned {selectedLoan.sanctionDate} · Disbursed {selectedLoan.disbursementDate} · Payroll cycle {selectedLoan.disbursementCycleCode} · {selectedLoan.tenureMonths} months · {selectedLoan.annualInterestRate.toFixed(2)}% reducing balance · Interest arrears {inr(interestArrears)}</p>
            </div>
          )}
          <p className="mb-2 text-xs font-medium text-slate-600">Installment schedule</p>
          {scheduleQuery.isLoading && <LoadingState label="Loading schedule..." />}
          {scheduleQuery.isError && <ErrorState message={describeApiError(scheduleQuery.error, "Could not load this loan's schedule.")} />}
          {scheduleQuery.data && (
            <div className="overflow-x-auto rounded-md border border-slate-200 bg-white">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                  <tr>
                    <th className="px-3 py-2">#</th>
                    <th className="px-3 py-2">Cycle</th>
                    <th className="px-3 py-2 text-right">Opening Principal</th>
                    <th className="px-3 py-2 text-right">Principal Due</th>
                    <th className="px-3 py-2 text-right">Interest Due</th>
                    <th className="px-3 py-2 text-right">Paid</th>
                    <th className="px-3 py-2 text-right">Outstanding</th>
                    <th className="px-3 py-2">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {scheduleQuery.data.map((s) => (
                    <tr key={s.id} className="border-b border-slate-100 last:border-0">
                      <td className="px-3 py-2">{s.installmentNo}</td>
                      <td className="px-3 py-2">{s.cycleCode}</td>
                      <td className="px-3 py-2 text-right">{inr(s.openingPrincipal)}</td>
                      <td className="px-3 py-2 text-right">{inr(s.principalDue)}</td>
                      <td className="px-3 py-2 text-right">{inr(s.interestDue)}</td>
                      <td className="px-3 py-2 text-right">{inr(s.totalPaid ?? 0)}</td>
                      <td className="px-3 py-2 text-right">{inr(s.principalOutstanding)}</td>
                      <td className="px-3 py-2">
                        <Badge tone={s.status === 'PAID' ? 'success' : s.status === 'OVERDUE' ? 'danger' : 'neutral'}>{s.status}</Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </div>
  )
}

function LoanMetric({ label, value }: { label: string; value: string }) {
  return <div className="rounded-md border border-slate-200 bg-slate-50 p-3"><p className="text-xs text-slate-500">{label}</p><p className="mt-1 font-semibold text-slate-800">{value}</p></div>
}
