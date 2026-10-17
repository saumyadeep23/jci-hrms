import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { ErrorState, LoadingState, PageHeader } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'

/**
 * Route: /jcieccs/members/thrift-ledger. Per-member thrift transaction history
 * (jcieccs_thrift_transaction: CONTRIBUTION/ADJUSTMENT/REFUND/OPENING_BALANCE, ₹500-₹5,000 monthly
 * subscription tracking) has no read endpoint on the backend yet - JciEccsThriftTransactionRepository
 * exists but is only consumed internally by JciEccsDebitConfirmationService, not exposed via any
 * controller. This page is a placeholder until a GET /api/jcieccs/members/{employeeId}/thrift-ledger
 * (or similar) endpoint is added.
 */
export function ThriftLedgerPage() {
  const [memberId, setMemberId] = useState('')
  const members = useQuery({ queryKey: ['jcieccs-members'], queryFn: async () => (await apiClient.get<any[]>('/jcieccs/members')).data })
  const ledger = useQuery({ queryKey: ['jcieccs-thrift', memberId], queryFn: async () => (await apiClient.get<any[]>(`/jcieccs/members/${memberId}/thrift-ledger`)).data, enabled: !!memberId })
  return (
    <div>
      <PageHeader title="Thrift Fund Ledger" description="Monthly thrift subscription (₹500-₹5,000) contribution history per member" />
      <select value={memberId} onChange={e => setMemberId(e.target.value)} className="mb-4 w-full max-w-xl rounded border border-slate-300 p-2 text-sm"><option value="">Select a member</option>{(members.data ?? []).map(m => <option key={m.id} value={m.id}>{m.membershipCode} — {m.memberName ?? m.employeeCode}</option>)}</select>
      {ledger.isLoading && <LoadingState label="Loading thrift ledger..." />}{ledger.isError && <ErrorState message={describeApiError(ledger.error, 'Could not load thrift ledger.')} />}
      {ledger.data && <div className="overflow-x-auto rounded border border-slate-200 bg-white"><table className="w-full text-sm"><thead className="bg-slate-50 text-left text-xs uppercase text-slate-500"><tr><th className="p-3">Date</th><th>Cycle</th><th>Type</th><th className="text-right">Amount</th><th className="text-right">Balance</th><th>Source</th><th>Remarks</th></tr></thead><tbody>{ledger.data.map(t => <tr key={t.id} className="border-t"><td className="p-3">{t.transactionDate}</td><td>{t.cycleCode}</td><td>{t.transactionType}</td><td className="text-right">₹{t.amount.toLocaleString('en-IN')}</td><td className="text-right">₹{t.balanceAfter.toLocaleString('en-IN')}</td><td>{t.source}</td><td>{t.remarks ?? '—'}</td></tr>)}{ledger.data.length===0&&<tr><td className="p-6 text-center text-slate-500" colSpan={7}>No thrift transactions are recorded for this member.</td></tr>}</tbody></table></div>}
    </div>
  )
}
