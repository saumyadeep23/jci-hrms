import { useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { ErrorState, PageHeader, PrimaryButton } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'
import type { JciEccsCashRepaymentRequest, JciEccsLoanResponse, JciEccsMemberResponse } from '../../../types/api'

const today = () => new Date().toISOString().slice(0, 10)

/** Route: /jcieccs/loans/cash-repayment - POST /{loanId}/repayments, source = CASH
 * (JciEccsLoanController.postRepayment). An outside-payroll counter deposit; the backend transactionally
 * recalculates the loan's remaining schedule tenure against the new, lower outstanding balance.
 * idempotencyKey (JCIECCS Lifecycle Engine Phase 1) is generated once per form session and only
 * regenerated after a successful post - a double-click/network-retry of the SAME submission reuses the
 * same key (backend returns the original result instead of posting twice); a genuinely new deposit after
 * a successful one gets a fresh key. */
export function CashRepaymentPage() {
  const [memberId, setMemberId] = useState('')
  const [loanId, setLoanId] = useState('')
  const [mode, setMode] = useState<'PARTIAL' | 'FULL'>('PARTIAL')
  const [installments, setInstallments] = useState('1')
  const [principalAmount, setPrincipalAmount] = useState('0')
  const [interestAmount, setInterestAmount] = useState('0')
  const [repaymentDate, setRepaymentDate] = useState(today())
  const [referenceId, setReferenceId] = useState('')
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())
  const members = useQuery({ queryKey: ['jcieccs-members'], queryFn: async () => (await apiClient.get<JciEccsMemberResponse[]>('/jcieccs/members')).data })
  const loans = useQuery({ queryKey: ['jcieccs-loans','ACTIVE'], queryFn: async () => (await apiClient.get<JciEccsLoanResponse[]>('/jcieccs/loans',{params:{status:'ACTIVE'}})).data })
  const memberLoans = useMemo(() => (loans.data ?? []).filter(l => l.memberId === Number(memberId)), [loans.data, memberId])
  const selectedLoan = memberLoans.find(l => l.id === Number(loanId))
  const schedule = useQuery({ queryKey: ['jcieccs-schedule', loanId], queryFn: async () => (await apiClient.get<any[]>(`/jcieccs/loans/${loanId}/schedule`)).data, enabled: !!loanId })
  const pending = (schedule.data ?? []).filter(s => s.status !== 'PAID')
  const selectedEmis = pending.slice(0, Number(installments))
  const repaymentMonth = repaymentDate.slice(0, 7)
  const dueInterest = pending.filter(s => s.cycleCode <= repaymentMonth).reduce((sum, s) => sum + Math.max(0, s.interestDue - s.interestPaid), 0)
  const scheduledPrincipal = selectedEmis.reduce((sum, s) => sum + Math.max(0, s.principalDue - s.principalPaid), 0)
  const scheduledInterest = selectedEmis.reduce((sum, s) => sum + Math.max(0, s.interestDue - s.interestPaid), 0)
  const computedPrincipal = mode === 'FULL' ? selectedLoan?.outstandingPrincipal ?? 0 : scheduledPrincipal
  const computedInterest = mode === 'FULL' ? dueInterest : scheduledInterest

  const submitMutation = useMutation({
    mutationFn: async () => {
      const payload: JciEccsCashRepaymentRequest = {
        principalAmount: computedPrincipal,
        interestAmount: computedInterest,
        repaymentDate,
        referenceId: referenceId || null,
        idempotencyKey,
      }
      return (await apiClient.post<JciEccsLoanResponse>(`/jcieccs/loans/${loanId}/repayments`, payload)).data
    },
    onSuccess: () => setIdempotencyKey(crypto.randomUUID()),
  })

  const canSubmit = loanId !== '' && computedPrincipal > 0

  return (
    <div>
      <PageHeader title="Cash Repayments" description="Clear all or part of a member's active loan before the current payroll demand is prepared" />

      <form
        className="max-w-lg space-y-4 rounded-md border border-slate-200 bg-white p-4"
        onSubmit={(e) => {
          e.preventDefault()
          submitMutation.mutate()
        }}
      >
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Employee / Member</label><select value={memberId} onChange={e=>{setMemberId(e.target.value);setLoanId('')}} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"><option value="">Select member</option>{(members.data??[]).filter(m=>m.membershipStatus==='ACTIVE').map(m=><option key={m.id} value={m.id}>{m.membershipCode} — {m.memberName} ({m.employeeCode})</option>)}</select></div>
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Active Loan</label><select value={loanId} disabled={!memberId} onChange={e=>setLoanId(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"><option value="">Select active loan</option>{memberLoans.map(l=><option key={l.id} value={l.id}>{l.loanIssueId} · {l.productCode} · Outstanding ₹{l.outstandingPrincipal.toLocaleString('en-IN')}</option>)}</select></div>
        {selectedLoan && <div className="rounded-md border border-slate-200 bg-slate-50 p-3 text-sm"><div className="grid grid-cols-2 gap-2"><span>Outstanding principal <strong>₹{selectedLoan.outstandingPrincipal.toLocaleString('en-IN')}</strong></span><span>Principal EMI <strong>₹{selectedLoan.monthlyPrincipalInstallment.toLocaleString('en-IN')}</strong></span></div><p className="mt-2 text-xs text-amber-800">For the current salary month, post this repayment before the demand schedule is prepared. After demand preparation, the change applies to a later batch or requires reconciliation.</p></div>}
        <div className="flex gap-2"><button type="button" onClick={()=>setMode('PARTIAL')} className={`rounded border px-3 py-2 text-sm ${mode==='PARTIAL'?'bg-brand-forest text-white':'bg-white'}`}>Clear selected EMIs</button><button type="button" onClick={()=>setMode('FULL')} className={`rounded border px-3 py-2 text-sm ${mode==='FULL'?'bg-brand-forest text-white':'bg-white'}`}>Full loan clearance</button></div>
        {mode==='PARTIAL' && <div><label className="mb-1 block text-xs font-medium text-slate-600">Number of upcoming EMIs to clear</label><select value={installments} onChange={e=>setInstallments(e.target.value)} className="w-full rounded border border-slate-300 p-2">{pending.map((_,i)=><option key={i} value={i+1}>{i+1} EMI{i?'s':''} · ₹{(pending.slice(0,i+1).reduce((sum,s)=>sum+s.principalDue+s.interestDue,0)).toLocaleString('en-IN')}</option>)}</select></div>}
        {selectedLoan && <div className="grid grid-cols-2 gap-3 rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm"><span>Principal to clear <strong>₹{computedPrincipal.toLocaleString('en-IN')}</strong></span><span>Interest due through {repaymentMonth} <strong>₹{computedInterest.toLocaleString('en-IN')}</strong></span></div>}
        <div className="grid grid-cols-2 gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Repayment Date</label>
            <input
              type="date"
              value={repaymentDate}
              onChange={(e) => setRepaymentDate(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Reference / Receipt No.</label>
            <input
              value={referenceId}
              onChange={(e) => setReferenceId(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>

        <PrimaryButton type="submit" disabled={!canSubmit || submitMutation.isPending} className="w-full justify-center">
          {submitMutation.isPending ? 'Posting...' : 'Post Cash Deposit'}
        </PrimaryButton>

        {submitMutation.isError && <ErrorState message={describeApiError(submitMutation.error, 'Could not post this repayment.')} />}
        {submitMutation.isSuccess && (
          <div className="rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">
            Posted. Loan <strong>{submitMutation.data.loanIssueId}</strong> outstanding principal is now ₹
            {submitMutation.data.outstandingPrincipal.toFixed(2)} (status: {submitMutation.data.status}).
          </div>
        )}
      </form>
    </div>
  )
}
