import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../common/ui'

type Item = { applicationNumber: string; applicationType: string; startDate: string; endDate: string; submittedAt: string; status: string; pendingWithName?: string; pendingWithDesignation?: string; nonDebit: boolean; cancellable: boolean; departureAt?: string | null; returnAt?: string | null }
type Response = { items: Item[]; total: number }
const tone: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = { APPROVED: 'success', SANCTIONED: 'success', REJECTED: 'danger', CANCELLED: 'neutral', PENDING_APPROVAL: 'warning', PENDING_VERIFICATION: 'warning' }

export function MyApplications({ onOpen }: { onOpen: (id: number) => void }) {
  const queryClient = useQueryClient()
  const [year, setYear] = useState('')
  const [type, setType] = useState('')
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: ['ess-my-applications', year, type, status, page], queryFn: async () => (await apiClient.get<Response>('/leave-applications/mine', { params: { year: year || undefined, type: type || undefined, status: status || undefined, page, size: 20 } })).data })
  const withdraw = useMutation({ mutationFn: async (id: number) => (await apiClient.post(`/leave-applications/${id}/cancel`)).data, onSuccess: () => queryClient.invalidateQueries({ queryKey: ['ess-my-applications'] }) })
  const visibleItems = (query.data?.items ?? []).filter(item => item.status !== 'DRAFT' && item.status !== 'CANCELLED')
  const period = (item: Item) => item.applicationType === 'STATION_LEAVE' && item.departureAt && item.returnAt
    ? `${new Date(item.departureAt).toLocaleString()} to ${new Date(item.returnAt).toLocaleString()}`
    : `${formatDate(item.startDate)} to ${formatDate(item.endDate)}`
  return <Card>
  <div className="mb-3 flex flex-wrap items-end justify-between gap-3"><div><h2 className="text-sm font-semibold text-slate-700">My Applications</h2><p className="text-xs text-slate-500">Latest requests first. Draft and cancelled applications are not shown. Station Leave is non-debit.</p></div><div className="flex flex-wrap gap-2"><input aria-label="Calendar year" className="w-24 rounded border border-slate-300 px-2 py-1 text-xs" placeholder="Year" value={year} onChange={e => { setYear(e.target.value); setPage(0) }} /><select aria-label="Application type" className="rounded border border-slate-300 px-2 py-1 text-xs" value={type} onChange={e => { setType(e.target.value); setPage(0) }}><option value="">All types</option><option value="CL">CL</option><option value="RH">RH</option><option value="STATION_LEAVE">Station Leave</option></select><select aria-label="Status" className="rounded border border-slate-300 px-2 py-1 text-xs" value={status} onChange={e => { setStatus(e.target.value); setPage(0) }}><option value="">All statuses</option><option value="PENDING_APPROVAL">Pending</option><option value="APPROVED">Approved</option><option value="REJECTED">Rejected</option></select></div></div>
    {query.isLoading ? <LoadingState /> : query.isError ? <ErrorState message="Could not load your applications." /> : !visibleItems.length ? <EmptyState message="No applications match these filters." /> : <><div className="space-y-2">{visibleItems.map(item => <div key={item.applicationNumber} className="rounded border border-slate-200 p-3 text-sm sm:flex sm:items-center sm:justify-between"><div><div className="flex flex-wrap items-center gap-2 font-medium text-slate-700"><span>{item.applicationNumber}</span><span>{item.applicationType.replace(/_/g, ' ')}</span>{item.nonDebit && <Badge tone="neutral">NON-DEBIT</Badge>}<Badge tone={tone[item.status] ?? 'neutral'}>{item.status.replace(/_/g, ' ')}</Badge></div><p className="mt-1 text-xs text-slate-500">{period(item)} · submitted {formatDate(item.submittedAt)}</p>{item.pendingWithName && <p className="mt-1 text-xs text-slate-500">Pending with {item.pendingWithName}{item.pendingWithDesignation ? ` (${item.pendingWithDesignation})` : ''}</p>}</div><div className="flex gap-2">{item.applicationNumber.startsWith('LV-') && <SecondaryButton onClick={() => onOpen(Number(item.applicationNumber.slice(3)))}>View details</SecondaryButton>}{item.applicationNumber.startsWith('LV-') && item.cancellable && <SecondaryButton onClick={() => withdraw.mutate(Number(item.applicationNumber.slice(3)))} disabled={withdraw.isPending}>Withdraw</SecondaryButton>}</div></div>)}</div><div className="mt-3 flex items-center justify-between text-xs text-slate-500"><span>{visibleItems.length} request(s)</span><div className="flex gap-2"><SecondaryButton disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</SecondaryButton><SecondaryButton disabled={(page + 1) * 20 >= (query.data?.total ?? 0)} onClick={() => setPage(page + 1)}>Next</SecondaryButton></div></div></>}
  </Card>
}
