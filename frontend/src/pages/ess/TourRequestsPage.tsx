import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { Plus, Plane, ClipboardCheck } from 'lucide-react'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import { describeApiError } from '../../lib/apiError'
import { formatDate, formatInstantIST } from '../../lib/date'
import type { EmployeeResponse } from '../../types/api'
import { istToday, label, type TourView } from '../../components/tours/types'
import { TourEditor } from '../../components/tours/TourEditor'
import { RoutePanel, TourSummary, TourField as Field, tourInput as input, tourTone as tone } from '../../components/tours/TourSummary'

export function TourRequestsPage({ approval = false }: { approval?: boolean }) {
  const { employeeId, me } = useAuth()
  const actor = me?.employeeId ?? employeeId
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [editing, setEditing] = useState<TourView | 'new' | null>(null)
  const [selected, setSelected] = useState<TourView | null>(null)
  const [status, setStatus] = useState('ALL')
  const [workbenchTab, setWorkbenchTab] = useState<'inbox' | 'participated'>('inbox')
  const [search, setSearch] = useState('')
  const [remarks, setRemarks] = useState('')
  const [error, setError] = useState('')
  const [confirm, setConfirm] = useState<string | null>(null)
  const list = useQuery({ queryKey: ['tours', approval ? workbenchTab : 'mine', actor], queryFn: async () => (await apiClient.get<TourView[]>(`/tours/${approval ? workbenchTab : 'mine'}`)).data, enabled: actor != null })
  const profile = useQuery({ queryKey: ['employee', actor], queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${actor}`)).data, enabled: actor != null && !approval })
  const refresh = () => { void qc.invalidateQueries({ queryKey: ['tours'] }); void qc.invalidateQueries({ queryKey: ['travel-claims'] }) }
  const command = useMutation({ mutationFn: async (action: string) => {
    if (!selected) return
    setError('')
    if (action === 'CLAIM') { const { data } = await apiClient.post<{ claimId: number }>(`/tours/${selected.id}/travel-claim`); navigate(`/self-service/travel-claims?claimId=${data.claimId}`); return }
    const endpoint = action === 'WITHDRAW' ? 'withdraw' : 'decision'
    const { data } = await apiClient.post<TourView>(`/tours/${selected.id}/${endpoint}`, { action, remarks, version: selected.version })
    setSelected(data); setRemarks(''); setConfirm(null); refresh()
  }, onError: e => { setConfirm(null); setError(describeApiError(e, 'Tour action failed. Refresh the request and retry.')) } })
  async function download(doc: string, name: string) {
    if (!selected) return
    try { const { data } = await apiClient.get(`/tours/${selected.id}/documents/${doc}`, { responseType: 'blob' }); const url = URL.createObjectURL(data); const link = document.createElement('a'); link.href = url; link.download = name; link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000) }
    catch (e) { setError(describeApiError(e, 'Could not download document.')) }
  }
  async function open(t: TourView) {
    setError(''); setRemarks('')
    try { setSelected((await apiClient.get<TourView>(`/tours/${t.id}`)).data) } catch (e) { setError(describeApiError(e, 'Could not load tour.')) }
  }
  const rows = (list.data ?? []).filter(t => (status === 'ALL' || t.status === status) && `${t.reference} ${t.employeeName} ${t.form?.destination ?? ''}`.toLowerCase().includes(search.toLowerCase()))
  const isAssignee = selected?.status === 'PENDING_APPROVAL' && selected.currentAssigneeId === actor
  return <div className="space-y-5"><PageHeader title={approval ? 'Tour Approval & Forwarding' : 'Tour Requests'} description={approval ? 'Review official tours routed to you through the existing leave approval hierarchy.' : 'Apply for local and outstation tours, track approval, and create linked TA/DA claims.'} actions={!approval && !editing ? <PrimaryButton onClick={() => { setEditing('new'); setError('') }}><Plus size={16} />Apply for Tour</PrimaryButton> : undefined} />
    {!approval && profile.data && <Card><div className="grid gap-3 text-sm sm:grid-cols-4"><div><p className="text-xs text-slate-400">Employee</p><strong>{profile.data.employeeCode}</strong></div><div><p className="text-xs text-slate-400">Name</p><strong>{profile.data.fullName}</strong></div><div><p className="text-xs text-slate-400">Designation</p><strong>{profile.data.designationTitle ?? '—'}</strong></div><div><p className="text-xs text-slate-400">Place of posting</p><strong>{profile.data.dpcName ?? profile.data.roName ?? '—'}</strong></div></div></Card>}
    {editing ? <TourEditor key={editing === 'new' ? 'new' : editing.id} initial={editing === 'new' ? null : editing} origin={profile.data?.dpcName ?? profile.data?.roName ?? ''} onSaved={refresh} onClose={() => setEditing(null)} /> : <>
      <Card>{approval && <div className="mb-4 flex gap-3"><SecondaryButton onClick={() => setWorkbenchTab('inbox')} disabled={workbenchTab === 'inbox'}>Awaiting My Action</SecondaryButton><SecondaryButton onClick={() => setWorkbenchTab('participated')} disabled={workbenchTab === 'participated'}>All Routed Requests</SecondaryButton></div>}<div className="mb-4 flex flex-wrap gap-3"><input aria-label="Search tours" className={`${input} max-w-sm`} placeholder="Search reference, official or destination" value={search} onChange={e => setSearch(e.target.value)} /><select aria-label="Filter tour status" className={`${input} max-w-xs`} value={status} onChange={e => setStatus(e.target.value)}>{['ALL', 'DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'RETURNED', 'REJECTED', 'WITHDRAWN'].map(s => <option key={s} value={s}>{s === 'ALL' ? 'All statuses' : label(s)}</option>)}</select><SecondaryButton onClick={() => void list.refetch()}>Refresh</SecondaryButton></div>
        {list.isLoading ? <LoadingState /> : list.isError ? <ErrorState message={describeApiError(list.error, 'Could not load tours.')} retry={list.refetch} /> : !rows.length ? <EmptyState message={approval ? 'No tour requests are currently awaiting your action.' : 'No tour requests found. Select Apply for Tour to begin.'} /> : <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead className="bg-slate-50 text-slate-600"><tr>{['Reference / official', 'Tour / destination', 'Period', 'Status / pending with', 'Actions'].map(h => <th key={h} className="p-3 font-medium">{h}</th>)}</tr></thead><tbody>{rows.map(t => <tr key={t.id} className="border-t border-slate-100"><td className="p-3"><p className="font-semibold text-brand-forest">{t.reference}</p><p className="text-xs text-slate-500">{t.employeeName}</p>{t.postFacto && <Badge tone="warning">Post Facto</Badge>}</td><td className="p-3">{t.form ? <>{label(t.form.tourType)}<p className="text-slate-500">{t.form.destination}</p></> : 'Legacy record'}</td><td className="p-3">{t.form ? <>{formatDate(t.form.startDate)}<p className="text-xs text-slate-500">to {formatDate(t.form.endDate)} · {label(t.form.duration)}</p></> : '—'}</td><td className="p-3"><Badge tone={tone(t.status)}>{label(t.status)}</Badge>{t.currentAssigneeId && <p className="mt-1 text-xs text-slate-500">{t.route[t.routePosition]?.name}</p>}</td><td className="p-3"><SecondaryButton onClick={() => void open(t)}>{approval ? 'Review' : 'View'}</SecondaryButton></td></tr>)}</tbody></table></div>}
      </Card>
      {error && <div role="alert"><ErrorState message={error} /></div>}
    </>}
    {selected && <Modal title={approval ? 'Review tour request' : selected.reference} onClose={() => { if (!command.isPending) { setSelected(null); setConfirm(null) } }} maxWidthClassName="max-w-6xl"><div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_280px]"><div>{selected.form ? <TourSummary tour={selected} form={selected.form} download={(id, name) => void download(id, name)} /> : <p>Legacy tour record. Native tour application details are unavailable.</p>}
      <section className="mt-6"><h3 className="mb-3 font-semibold text-slate-800">Approval / action history</h3><ol className="space-y-3">{selected.history.map((h, i) => <li key={i} className="border-l-2 border-brand-forest/20 pl-3 text-sm"><p className="font-medium text-slate-700">{label(h.action)} · {h.actorName}</p><p className="text-xs text-slate-400">{formatInstantIST(h.at)}</p>{h.remarks && <p className="mt-1 whitespace-pre-wrap text-slate-600">{h.remarks}</p>}</li>)}</ol></section></div><aside><RoutePanel route={selected.route} position={selected.status === 'PENDING_APPROVAL' ? selected.routePosition : undefined} />{selected.approvedAt && <p className="mt-3 text-xs text-slate-500">Approved: {formatInstantIST(selected.approvedAt)}</p>}</aside></div>
      {isAssignee && <div className="mt-6 rounded-lg border border-slate-200 bg-slate-50 p-4"><h3 className="mb-2 font-semibold text-slate-800">Approval / forwarding decision</h3><Field title="Remarks (mandatory for return or rejection)"><textarea className={input} rows={3} maxLength={2000} value={remarks} onChange={e => setRemarks(e.target.value)} /></Field><div className="mt-3 flex flex-wrap gap-3"><PrimaryButton disabled={command.isPending} onClick={() => setConfirm(selected.routePosition === selected.route.length - 1 ? 'APPROVE' : 'FORWARD')}><ClipboardCheck size={16} />{selected.routePosition === selected.route.length - 1 ? 'Approve Tour' : 'Recommend & Forward'}</PrimaryButton><SecondaryButton disabled={command.isPending || !remarks.trim()} onClick={() => setConfirm('RETURN')}>Return for Correction</SecondaryButton><SecondaryButton disabled={command.isPending || !remarks.trim()} onClick={() => setConfirm('REJECT')}>Reject</SecondaryButton></div></div>}
      {!approval && selected.employeeId === actor && <div className="mt-5 flex flex-wrap gap-3">{['DRAFT', 'RETURNED'].includes(selected.status) && selected.form && <PrimaryButton onClick={() => { setEditing(selected); setSelected(null) }}>Edit / Submit</PrimaryButton>}{['DRAFT', 'RETURNED', 'PENDING_APPROVAL'].includes(selected.status) && <SecondaryButton disabled={command.isPending} onClick={() => setConfirm('WITHDRAW')}>Withdraw Request</SecondaryButton>}{selected.status === 'APPROVED' && <PrimaryButton disabled={command.isPending || (!selected.travelClaimId && !!selected.form && selected.form.endDate > istToday())} onClick={() => command.mutate('CLAIM')}><Plane size={16} />{selected.travelClaimId ? 'Open TA/DA Claim' : 'Create TA/DA Claim'}</PrimaryButton>}</div>}
      {error && <div role="alert" className="mt-3"><ErrorState message={error} /></div>}
      {confirm && <div role="alertdialog" aria-label="Confirm tour action" className="mt-4 rounded-lg border border-amber-200 bg-amber-50 p-4"><p className="mb-3 text-sm text-slate-700">Confirm {label(confirm).toLowerCase()} for {selected.reference}?</p><div className="flex gap-3"><PrimaryButton disabled={command.isPending} onClick={() => command.mutate(confirm)}>{command.isPending ? 'Processing…' : 'Confirm'}</PrimaryButton><SecondaryButton disabled={command.isPending} onClick={() => setConfirm(null)}>Go back</SecondaryButton></div></div>}
    </Modal>}
  </div>
}
