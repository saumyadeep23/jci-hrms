import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { Card, EmptyState, ErrorState, LoadingState } from '../common/ui'
import type { LeaveRecordCardResponse } from '../../types/api'

export function LeaveRecordCard() {
  const [year, setYear] = useState(new Date().getFullYear())
  const query = useQuery({
    queryKey: ['leave-record-card-mine', year],
    queryFn: async () => (await apiClient.get<LeaveRecordCardResponse[]>('/leave-record-card/mine', { params: { year } })).data,
  })
  return (
    <Card className="mt-6">
      <div className="mb-4 flex items-center justify-between">
        <div><h2 className="text-sm font-semibold text-slate-700">CL / RH Leave Record Card</h2><p className="text-xs text-slate-500">Approved leave and late-attendance debit/reversal entries</p></div>
        <input type="number" value={year} onChange={(event) => setYear(Number(event.target.value))} className="w-24 rounded-md border border-slate-300 px-2 py-1 text-sm" />
      </div>
      {query.isLoading ? <LoadingState /> : query.isError ? <ErrorState message="Could not load the leave record card." /> : (
        <div className="space-y-5">
          {(query.data ?? []).map((card) => (
            <div key={card.leaveTypeId}>
              <div className="mb-2 flex justify-between text-sm font-medium text-slate-700"><span>{card.leaveTypeCode} — {card.leaveTypeName}</span><span>Opening {card.openingBalance} · Closing {card.closingBalance}</span></div>
              {card.entries.length === 0 ? <EmptyState message="No finalized transactions for this year." /> : (
                <div className="overflow-x-auto"><table className="min-w-full text-left text-xs"><thead className="bg-slate-50 text-slate-500"><tr><th className="px-3 py-2">Date</th><th className="px-3 py-2">Transaction</th><th className="px-3 py-2">Debit / credit</th><th className="px-3 py-2">Reason</th><th className="px-3 py-2">Authority</th><th className="px-3 py-2">Closing</th></tr></thead><tbody>{card.entries.map((entry) => <tr key={`${entry.leaveApplicationId ?? 'L'}-${entry.ledgerEntryId ?? entry.date}`} className="border-t border-slate-100"><td className="px-3 py-2">{formatDate(entry.date)}</td><td className="px-3 py-2">{entry.transactionType.replace(/_/g, ' ')}</td><td className={`px-3 py-2 font-medium ${entry.deltaDays < 0 ? 'text-red-700' : 'text-emerald-700'}`}>{entry.deltaDays > 0 ? '+' : ''}{entry.deltaDays}</td><td className="px-3 py-2">{entry.reason}</td><td className="px-3 py-2">{entry.sanctioningAuthority}</td><td className="px-3 py-2 font-medium">{entry.closingBalance}</td></tr>)}</tbody></table></div>
              )}
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}
