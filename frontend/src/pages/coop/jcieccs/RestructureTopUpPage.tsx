import { useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { Card, ErrorState, PageHeader, PrimaryButton } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'
import type { JciEccsLoanResponse, JciEccsMemberResponse, JciEccsRestructureRequest, JciEccsTopUpRequest } from '../../../types/api'

const today = () => new Date().toISOString().slice(0, 10)

/** Route: /jcieccs/loans/restructure - POST /{loanId}/restructure and POST /{loanId}/top-up
 * (JciEccsRestructureController). Both archive the current loan and generate a new one; top-up is
 * additionally gated server-side on >= 60.00% of the loan's own sanctioned amount already repaid and
 * the product's ceiling - this page surfaces whatever rejection reason the API returns rather than
 * duplicating that business rule client-side. */
export function RestructureTopUpPage() {
  return (
    <div className="space-y-6">
      <PageHeader title="Restructure & Top-up" description="Archive the current loan and generate a new schedule against the outstanding balance (or an increased one, for top-up)" />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <RestructureCard />
        <TopUpCard />
      </div>
    </div>
  )
}

function RestructureCard() {
  const [memberId, setMemberId] = useState('')
  const [loanId, setLoanId] = useState('')
  const [tenureMonths, setTenureMonths] = useState('')
  const [effectiveDate, setEffectiveDate] = useState(today())
  const loansQuery = useQuery({
    queryKey: ['jcieccs-loans', 'ACTIVE'],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans', { params: { status: 'ACTIVE' } })).data,
  })
  const selectedLoan = (loansQuery.data ?? []).find((loan) => loan.id === Number(loanId))

  const mutation = useMutation({
    mutationFn: async () => {
      const payload: JciEccsRestructureRequest = { tenureMonths: Number(tenureMonths), effectiveDate }
      return (await apiClient.post<JciEccsLoanResponse>(`/jcieccs/loans/${loanId}/restructure`, payload)).data
    },
  })

  return (
    <Card>
      <p className="mb-3 text-sm font-medium text-slate-700">Restructure</p>
      <div className="space-y-3">
        <MemberAndLoanFields memberId={memberId} loanId={loanId} onMemberChange={setMemberId} onLoanChange={setLoanId} />
        <Field label="New Tenure (months)" value={tenureMonths} onChange={setTenureMonths} type="number" />
        <EmiPreview loan={selectedLoan} tenureMonths={tenureMonths} effectiveDate={effectiveDate} />
        <Field label="Effective Date" value={effectiveDate} onChange={setEffectiveDate} type="date" />
        <PrimaryButton
          className="w-full justify-center"
          disabled={!loanId || !tenureMonths || mutation.isPending}
          onClick={() => mutation.mutate()}
        >
          {mutation.isPending ? 'Restructuring...' : 'Restructure Loan'}
        </PrimaryButton>
        {mutation.isError && <ErrorState message={describeApiError(mutation.error, 'Could not restructure this loan.')} />}
        {mutation.isSuccess && (
          <div className="rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">
            New loan <strong>{mutation.data.loanIssueId}</strong> created (parent: loan #{mutation.data.parentLoanId}),
            sanctioned ₹{mutation.data.sanctionedAmount.toFixed(2)}.
          </div>
        )}
      </div>
    </Card>
  )
}

function TopUpCard() {
  const [memberId, setMemberId] = useState('')
  const [loanId, setLoanId] = useState('')
  const [topUpAmount, setTopUpAmount] = useState('')
  const [tenureMonths, setTenureMonths] = useState('')
  const [effectiveDate, setEffectiveDate] = useState(today())
  const loansQuery = useQuery({
    queryKey: ['jcieccs-loans', 'ACTIVE'],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans', { params: { status: 'ACTIVE' } })).data,
  })
  const selectedLoan = (loansQuery.data ?? []).find((loan) => loan.id === Number(loanId))

  const mutation = useMutation({
    mutationFn: async () => {
      const payload: JciEccsTopUpRequest = { topUpAmount: Number(topUpAmount), tenureMonths: Number(tenureMonths), effectiveDate }
      return (await apiClient.post<JciEccsLoanResponse>(`/jcieccs/loans/${loanId}/top-up`, payload)).data
    },
  })

  return (
    <Card>
      <p className="mb-3 text-sm font-medium text-slate-700">Top-up</p>
      <p className="mb-3 text-xs text-slate-400">
        Allowed only once ≥ 60.00% of the loan's own sanctioned amount is repaid, and only for products with
        top-up enabled (Term Loan). The 60.00% boundary and product ceiling are enforced server-side.
      </p>
      <div className="space-y-3">
        <MemberAndLoanFields memberId={memberId} loanId={loanId} onMemberChange={setMemberId} onLoanChange={setLoanId} />
        <Field label="Top-up Amount" value={topUpAmount} onChange={setTopUpAmount} type="number" />
        <Field label="New Tenure (months)" value={tenureMonths} onChange={setTenureMonths} type="number" />
        <EmiPreview loan={selectedLoan} tenureMonths={tenureMonths} topUpAmount={Number(topUpAmount)} effectiveDate={effectiveDate} />
        <Field label="Effective Date" value={effectiveDate} onChange={setEffectiveDate} type="date" />
        <PrimaryButton
          className="w-full justify-center"
          disabled={!loanId || !topUpAmount || !tenureMonths || mutation.isPending}
          onClick={() => mutation.mutate()}
        >
          {mutation.isPending ? 'Topping up...' : 'Top Up Loan'}
        </PrimaryButton>
        {mutation.isError && <ErrorState message={describeApiError(mutation.error, 'Could not top up this loan.')} />}
        {mutation.isSuccess && (
          <div className="rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">
            New loan <strong>{mutation.data.loanIssueId}</strong> created, sanctioned ₹{mutation.data.sanctionedAmount.toFixed(2)}.
          </div>
        )}
      </div>
    </Card>
  )
}

function Field({
  label,
  value,
  onChange,
  type,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  type: 'text' | 'number' | 'date'
}) {
  return (
    <div>
      <label className="mb-1 block text-xs font-medium text-slate-600">{label}</label>
      <input
        type={type}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
      />
    </div>
  )
}

function MemberAndLoanFields({
  memberId,
  loanId,
  onMemberChange,
  onLoanChange,
}: {
  memberId: string
  loanId: string
  onMemberChange: (value: string) => void
  onLoanChange: (value: string) => void
}) {
  const membersQuery = useQuery({
    queryKey: ['jcieccs-members'],
    queryFn: async () => (await apiClient.get<JciEccsMemberResponse[]>('/jcieccs/members')).data,
  })
  const loansQuery = useQuery({
    queryKey: ['jcieccs-loans', 'ACTIVE'],
    queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans', { params: { status: 'ACTIVE' } })).data,
  })
  const memberLoans = useMemo(
    () => (loansQuery.data ?? []).filter((loan) => loan.memberId === Number(memberId)),
    [loansQuery.data, memberId],
  )

  return (
    <>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Member</label>
        <select
          value={memberId}
          onChange={(e) => { onMemberChange(e.target.value); onLoanChange('') }}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          <option value="">Select a JCIECCS member</option>
          {(membersQuery.data ?? []).filter((member) => member.membershipStatus === 'ACTIVE').map((member) => (
            <option key={member.id} value={member.id}>
              {member.membershipCode} — {member.memberName ?? member.employeeCode ?? `Member #${member.id}`}
              {member.employeeCode ? ` (${member.employeeCode})` : ''}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Active Loan</label>
        <select value={loanId} disabled={!memberId} onChange={(e) => onLoanChange(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm disabled:bg-slate-50">
          <option value="">{memberId ? 'Select an active loan' : 'Select a member first'}</option>
          {memberLoans.map((loan) => <option key={loan.id} value={loan.id}>{loan.loanIssueId} · {loan.productCode} · Outstanding ₹{loan.outstandingPrincipal.toFixed(2)}</option>)}
        </select>
        {memberId && !loansQuery.isFetching && memberLoans.length === 0 && <p className="mt-1 text-xs text-amber-700">This member has no active JCIECCS loan.</p>}
      </div>
    </>
  )
}

function EmiPreview({ loan, tenureMonths, topUpAmount = 0, effectiveDate }: { loan: JciEccsLoanResponse | undefined; tenureMonths: string; topUpAmount?: number; effectiveDate: string }) {
  const principal = loan ? loan.outstandingPrincipal + topUpAmount : 0
  const months = Number(tenureMonths)
  if (!loan || !principal || !months) return null
  // This exactly mirrors JciEccsAmortizationService: the standard principal component is a whole-
  // rupee nearest ₹10 multiple; interest is calculated on the opening balance and rounded to rupees.
  const roundedPrincipal = Math.max(10, Math.round(Math.round(principal / months) / 10) * 10)
  const ordinaryFirstInterest = Math.round(principal * loan.annualInterestRate / 1200)
  const firstInterest = loan.productCode === 'EMERGENCY' ? ordinaryFirstInterest * 2 : ordinaryFirstInterest
  const start = firstDeductionCycle(effectiveDate, loan.productCode)
  return (
    <div className="rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-900">
      <p className="font-medium">Proposed repayment schedule</p>
      <div className="mt-2 grid gap-2 sm:grid-cols-3"><PreviewMetric label="Monthly principal EMI" value={`₹${roundedPrincipal.toLocaleString('en-IN')}`} /><PreviewMetric label="First interest EMI" value={`₹${firstInterest.toLocaleString('en-IN')}`} /><PreviewMetric label="First deduction period" value={start} /></div>
      <span className="mt-2 block text-xs text-emerald-800">Opening principal ₹{principal.toLocaleString('en-IN', { minimumFractionDigits: 2 })} · {loan.annualInterestRate}% reducing balance · final installment may vary to clear the exact balance.{loan.productCode === 'EMERGENCY' ? ' Emergency first-interest rule is included.' : ''}</span>
    </div>
  )
}

function PreviewMetric({ label, value }: { label: string; value: string }) { return <div className="rounded border border-emerald-200 bg-white/70 px-2 py-1.5"><span className="block text-[11px] text-emerald-800">{label}</span><strong>{value}</strong></div> }

/** 26th–month-end belongs to the next payroll cycle; Emergency loans begin one cycle later. */
function firstDeductionCycle(value: string, productCode: string) {
  const date = new Date(`${value}T00:00:00`); let year = date.getFullYear(); let month = date.getMonth() + 1
  if (date.getDate() > 25) { month++; if (month === 13) { month = 1; year++ } }
  if (productCode === 'EMERGENCY') { month++; if (month === 13) { month = 1; year++ } }
  return new Intl.DateTimeFormat('en-IN', { month: 'long', year: 'numeric' }).format(new Date(year, month - 1, 1))
}
