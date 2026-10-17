import { useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { ErrorState, PageHeader, PrimaryButton } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'
import type { JciEccsLoanCreateRequest, JciEccsLoanProductCode, JciEccsLoanResponse, JciEccsMemberResponse } from '../../../types/api'

const today = () => new Date().toISOString().slice(0, 10)

/** Route: /jcieccs/loans/apply - POST /api/jcieccs/loans (JciEccsLoanController.createLoan). Records an
 * already-sanctioned-and-disbursed loan in one step - there is no separate sanction/disburse step in
 * this module. */
export function ApplyLoanPage() {
  const [member, setMember] = useState<JciEccsMemberResponse | null>(null)
  const [memberSearch, setMemberSearch] = useState('')
  const [memberPickerOpen, setMemberPickerOpen] = useState(false)
  const [productCode, setProductCode] = useState<JciEccsLoanProductCode>('TERM')
  const [sanctionedAmount, setSanctionedAmount] = useState('')
  const [tenureMonths, setTenureMonths] = useState('')
  const [disbursementDate, setDisbursementDate] = useState(today())

  const membersQuery = useQuery({
    queryKey: ['jcieccs-members'],
    queryFn: async () => (await apiClient.get<JciEccsMemberResponse[]>('/jcieccs/members')).data,
  })
  const memberLoansQuery = useQuery({
    queryKey: ['jcieccs-member-loans', member?.id],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans', { params: { status: 'ALL' } })).data,
    enabled: member !== null,
  })
  const memberLoans = useMemo(() => (memberLoansQuery.data ?? []).filter((loan) => loan.memberId === member?.id), [memberLoansQuery.data, member])
  const sameProductActiveLoan = memberLoans.find((loan) => loan.status === 'ACTIVE' && loan.productCode === productCode)

  const matchingMembers = useMemo(() => {
    const search = memberSearch.trim().toLowerCase()
    return (membersQuery.data ?? [])
      .filter((candidate) => candidate.membershipStatus === 'ACTIVE' && candidate.employeeCode)
      .filter((candidate) => !search || `${candidate.memberName ?? ''} ${candidate.employeeCode} ${candidate.membershipCode}`.toLowerCase().includes(search))
      .slice(0, 10)
  }, [membersQuery.data, memberSearch])

  const submitMutation = useMutation({
    mutationFn: async () => {
      const payload: JciEccsLoanCreateRequest = {
        employeeCode: member!.employeeCode!,
        productCode,
        sanctionedAmount: Number(sanctionedAmount),
        tenureMonths: tenureMonths ? Number(tenureMonths) : null,
        applicationDate: disbursementDate,
        sanctionDate: disbursementDate,
        disbursementDate,
      }
      return (await apiClient.post<JciEccsLoanResponse>('/jcieccs/loans', payload)).data
    },
  })

  const canSubmit = member !== null && Number(sanctionedAmount) > 0 && !sameProductActiveLoan

  return (
    <div>
      <PageHeader title="New Loan Application & Disbursal" description="Term (TE-) or Emergency (EM-) loan - sanctioned and disbursed in one step" />

      <form
        className="max-w-xl space-y-4 rounded-md border border-slate-200 bg-white p-4"
        onSubmit={(e) => {
          e.preventDefault()
          submitMutation.mutate()
        }}
      >
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Member (Employee)</label>
          {member ? (
            <div className="flex items-center justify-between rounded-md border border-slate-300 bg-slate-50 px-3 py-2 text-sm">
              <span><span className="font-medium text-slate-800">{member.memberName}</span> <span className="text-slate-400">({member.employeeCode})</span></span>
              <button type="button" onClick={() => setMember(null)} className="text-slate-400 hover:text-slate-600" aria-label="Clear selected member">×</button>
            </div>
          ) : (
            <div className="relative">
              <input
                value={memberSearch}
                onChange={(e) => { setMemberSearch(e.target.value); setMemberPickerOpen(true) }}
                onFocus={() => setMemberPickerOpen(true)}
                placeholder="Search active JCIECCS members by name or employee code..."
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              {memberPickerOpen && memberSearch.trim().length >= 2 && (
                <div className="absolute z-10 mt-1 max-h-64 w-full overflow-y-auto rounded-md border border-slate-200 bg-white shadow-lg">
                  {membersQuery.isFetching && <p className="px-3 py-2 text-xs text-slate-400">Loading members...</p>}
                  {!membersQuery.isFetching && matchingMembers.length === 0 && <p className="px-3 py-2 text-xs text-slate-400">No active JCIECCS members match.</p>}
                  {matchingMembers.map((candidate) => (
                    <button key={candidate.id} type="button" onClick={() => { setMember(candidate); setMemberSearch(''); setMemberPickerOpen(false) }} className="block w-full px-3 py-2 text-left text-sm hover:bg-slate-50">
                      <span className="font-medium text-slate-800">{candidate.memberName}</span> <span className="text-slate-400">({candidate.employeeCode})</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>

        {member && (
          <div className="rounded-md border border-slate-200 bg-slate-50 p-3">
            <div className="flex items-center justify-between"><p className="text-sm font-medium text-slate-700">Member loan history</p><span className="text-xs text-slate-500">{member.membershipCode} · Emp. {member.employeeCode}</span></div>
            {memberLoansQuery.isFetching && <p className="mt-2 text-xs text-slate-500">Loading loan history...</p>}
            {!memberLoansQuery.isFetching && memberLoans.length === 0 && <p className="mt-2 text-xs text-slate-500">No previous JCIECCS loan is recorded for this member.</p>}
            {memberLoans.length > 0 && <div className="mt-2 overflow-x-auto"><table className="w-full text-left text-xs"><thead className="text-slate-500"><tr><th className="py-1">Loan</th><th>Type</th><th>Disbursed</th><th className="text-right">Outstanding</th><th className="text-right">Status</th></tr></thead><tbody>{memberLoans.map((loan) => <tr key={loan.id} className="border-t border-slate-200"><td className="py-1.5 font-medium">{loan.loanIssueId}</td><td>{loan.productCode}</td><td>{loan.disbursementDate}</td><td className="text-right">₹{loan.outstandingPrincipal.toLocaleString('en-IN')}</td><td className="text-right">{loan.status}</td></tr>)}</tbody></table></div>}
          </div>
        )}

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Product</label>
            <select
              value={productCode}
              onChange={(e) => setProductCode(e.target.value as JciEccsLoanProductCode)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="TERM">Term Loan (max ₹5,00,000 / 60 months)</option>
              <option value="EMERGENCY">Emergency Loan (max ₹70,000 / 10 months)</option>
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Sanctioned Amount</label>
            <input
              type="number"
              min={0}
              step="0.01"
              value={sanctionedAmount}
              onChange={(e) => setSanctionedAmount(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Tenure (months, optional - defaults to product max)</label>
            <input
              type="number"
              min={1}
              value={tenureMonths}
              onChange={(e) => setTenureMonths(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Disbursement Date</label>
            <input
              type="date"
              value={disbursementDate}
              onChange={(e) => setDisbursementDate(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>

        {sameProductActiveLoan && <div className="rounded-md border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900">This member already has active {productCode === 'TERM' ? 'Term' : 'Emergency'} loan <strong>{sameProductActiveLoan.loanIssueId}</strong>. A second loan of the same type cannot be sanctioned until the existing loan is closed or replaced through restructure/top-up.</div>}

        <PrimaryButton type="submit" disabled={!canSubmit || submitMutation.isPending} className="w-full justify-center">
          {submitMutation.isPending ? 'Submitting...' : 'Disburse Loan'}
        </PrimaryButton>

        {submitMutation.isError && <ErrorState message={describeApiError(submitMutation.error, 'Could not create this loan.')} />}
        {submitMutation.isSuccess && (
          <div className="rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">
            Loan <strong>{submitMutation.data.loanIssueId}</strong> disbursed - monthly principal
            installment ₹{submitMutation.data.monthlyPrincipalInstallment}, disbursement cycle{' '}
            {submitMutation.data.disbursementCycleCode}.
          </div>
        )}
      </form>
    </div>
  )
}
