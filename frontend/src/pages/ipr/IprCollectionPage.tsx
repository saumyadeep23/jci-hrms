import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, Mail, Plus, Users } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'
import { Field } from './IprDetails'
import { input, label } from './ipr'

interface Cycle { reportingYear: number; deadline: string; emailSubject: string; emailBody: string; notifiedAt?: string }
interface Compliance { employeeId: number; employeeCode: string; name: string; department: string | null; posting: string | null; returnId?: number; revision?: number; submittedAt?: string; status: string }
export function IprCollectionPage() {
  const qc = useQueryClient()
  const cycles = useQuery({ queryKey: ['ipr', 'collection'], queryFn: async () => (await apiClient.get<Cycle[]>('/ipr/collection')).data })
  const [chosen, setChosen] = useState<number | null>(null)
  const year = chosen ?? cycles.data?.[0]?.reportingYear
  const compliance = useQuery({ queryKey: ['ipr', 'compliance', year], queryFn: async () => (await apiClient.get<Compliance[]>(`/ipr/collection/${year}/compliance`)).data, enabled: year != null })
  const mail = useQuery({ queryKey: ['ipr', 'mail-status'], queryFn: async () => (await apiClient.get<{ status: string; count: number }[]>('/ipr/collection/mail-status')).data })
  const [creating, setCreating] = useState(false)
  const [reportingYear, setReportingYear] = useState(Number(new Intl.DateTimeFormat('en', { timeZone: 'Asia/Kolkata', year: 'numeric' }).format(new Date())))
  const [deadline, setDeadline] = useState('')
  const [subject, setSubject] = useState('')
  const [body, setBody] = useState('')
  const [confirm, setConfirm] = useState<Cycle | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('ALL')
  const [department, setDepartment] = useState('ALL')
  async function command(action: 'create' | 'notify' | 'retry') {
    setBusy(true); setError(''); setNotice('')
    try {
      if (action === 'create') {
        if (!deadline || !subject.trim() || !body.includes('{year}') || !body.includes('{deadline}')) throw new Error('Enter the subject, deadline and email body containing {year} and {deadline}.')
        await apiClient.post('/ipr/collection', { reportingYear, deadline: new Date(`${deadline}+05:30`).toISOString(), emailSubject: subject, emailBody: body })
        setChosen(reportingYear); setCreating(false); setNotice('Annual collection created for all active employees. Review the email and select Send notification when ready.')
      } else if (action === 'notify' && confirm) {
        await apiClient.post(`/ipr/collection/${confirm.reportingYear}/notify`); setConfirm(null); setNotice('Collection notification queued for employees. Delivery status appears below.')
      } else if (action === 'retry') { await apiClient.post('/ipr/collection/retry-mail'); setNotice('Failed emails queued for another delivery attempt.') }
      await qc.invalidateQueries({ queryKey: ['ipr'] })
    } catch (e) { setError(e instanceof Error && !('response' in e) ? e.message : describeApiError(e, 'Could not complete IPR collection action.')) } finally { setBusy(false) }
  }
  const rows = (compliance.data ?? []).filter(r => (status === 'ALL' || r.status === status) && (department === 'ALL' || r.department === department) && `${r.employeeCode} ${r.name} ${r.posting}`.toLowerCase().includes(search.toLowerCase()))
  const cycle = cycles.data?.find(c => c.reportingYear === year)
  return <div className="space-y-5"><PageHeader title="IPR Collection & Compliance" description="Open annual collections, notify employees and monitor submission against the HR deadline." actions={<PrimaryButton onClick={() => setCreating(true)}><Plus size={16} />New annual collection</PrimaryButton>} />
    {notice && <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-800">{notice}</div>}{error && <div role="alert"><ErrorState message={error} /></div>}
    {cycles.isLoading ? <LoadingState /> : cycles.isError ? <ErrorState message={describeApiError(cycles.error, 'Could not load annual collections.')} retry={cycles.refetch} /> : !cycles.data?.length ? <Card><EmptyState message="No annual IPR collection exists. Create a collection to begin." /></Card> : <>
      <Card><div className="flex flex-wrap items-end justify-between gap-4"><Field title="Reporting year"><select className={input} value={year} onChange={e => setChosen(Number(e.target.value))}>{cycles.data.map(c => <option key={c.reportingYear}>{c.reportingYear}</option>)}</select></Field><div className="text-sm"><span className="text-slate-500">Deadline (IST)</span><p className="mt-1 font-semibold">{formatInstantIST(cycle?.deadline)}</p></div>{cycle && <PrimaryButton disabled={busy || !!cycle.notifiedAt || new Date(cycle.deadline).getTime() < Date.now()} onClick={() => setConfirm(cycle)}><Mail size={16} />{cycle.notifiedAt ? 'Notification queued' : 'Review & send notification'}</PrimaryButton>}</div></Card>
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">{['TOTAL', 'SUBMITTED', 'PENDING', 'DEFAULTED'].map(s => <button key={s} type="button" onClick={() => setStatus(s === 'TOTAL' ? 'ALL' : s)} className="rounded-xl border border-slate-200 bg-white p-5 text-left shadow-sm hover:border-brand-forest"><div className="flex items-center justify-between text-slate-500"><span className="text-sm">{label(s)}</span>{s === 'SUBMITTED' ? <CheckCircle2 size={18} /> : <Users size={18} />}</div><strong className="mt-3 block text-3xl text-brand-forest">{(compliance.data ?? []).filter(r => s === 'TOTAL' || (s === 'PENDING' ? ['PENDING', 'DRAFT'].includes(r.status) : r.status === s)).length}</strong></button>)}</div>
      <Card><div className="mb-4 flex flex-wrap gap-3"><input aria-label="Search employee" className={`${input} max-w-sm`} value={search} onChange={e => setSearch(e.target.value)} placeholder="Employee code, name or posting" /><select aria-label="Submission status" className={`${input} max-w-48`} value={status} onChange={e => setStatus(e.target.value)}>{['ALL', 'SUBMITTED', 'DRAFT', 'PENDING', 'DEFAULTED'].map(s => <option key={s} value={s}>{label(s)}</option>)}</select><select aria-label="Department" className={`${input} max-w-60`} value={department} onChange={e => setDepartment(e.target.value)}><option value="ALL">All departments</option>{[...new Set((compliance.data ?? []).map(r => r.department).filter(Boolean))].map(d => <option key={d!}>{d}</option>)}</select><SecondaryButton onClick={() => void compliance.refetch()}>Refresh</SecondaryButton></div>
        {compliance.isLoading ? <LoadingState /> : compliance.isError ? <ErrorState message="Could not load compliance records." retry={compliance.refetch} /> : !rows.length ? <EmptyState message="No employees match these filters." /> : <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead className="bg-slate-50 text-slate-500"><tr>{['Employee', 'Department / posting', 'Status', 'Received in HRMS (IST)'].map(h => <th key={h} className="p-3">{h}</th>)}</tr></thead><tbody>{rows.map(r => <tr key={r.employeeId} className="border-t border-slate-100"><td className="p-3"><strong>{r.name}</strong><p className="text-xs text-slate-500">{r.employeeCode}</p></td><td className="p-3">{r.department}<p className="text-xs text-slate-500">{r.posting}</p></td><td className="p-3"><Badge tone={r.status === 'SUBMITTED' ? 'success' : r.status === 'DEFAULTED' ? 'danger' : 'warning'}>{label(r.status)}</Badge></td><td className="p-3">{formatInstantIST(r.submittedAt)}</td></tr>)}</tbody></table></div>}
      </Card></>}
    <Card><div className="mb-3 flex items-center justify-between"><h3 className="font-semibold text-slate-800">Email delivery</h3><div className="flex gap-2"><SecondaryButton disabled={busy} onClick={() => void command('retry')}>Retry failed</SecondaryButton><SecondaryButton onClick={() => void mail.refetch()}>Refresh</SecondaryButton></div></div>{mail.isLoading ? <LoadingState /> : mail.isError ? <ErrorState message="Could not load email delivery status." retry={mail.refetch} /> : <div className="flex flex-wrap gap-3">{mail.data?.length ? mail.data.map(m => <Badge key={m.status} tone={m.status === 'SENT' ? 'success' : m.status === 'FAILED' || m.status === 'NO_ADDRESS' ? 'danger' : 'warning'}>{label(m.status)}: {m.count}</Badge>) : <p className="text-sm text-slate-500">No IPR emails queued.</p>}</div>}</Card>
    {creating && <Modal title="New annual IPR collection" onClose={() => !busy && setCreating(false)} maxWidthClassName="max-w-3xl"><div className="space-y-4"><div className="grid gap-4 sm:grid-cols-2"><Field title="IPR reporting year"><input className={input} type="number" min={2000} max={2200} value={reportingYear} onChange={e => setReportingYear(Number(e.target.value))} /></Field><Field title="Submission deadline — IST"><input className={input} type="datetime-local" value={deadline} onChange={e => setDeadline(e.target.value)} /></Field></div><p className="text-sm text-slate-500">All active employees will be included. The reporting year is the year ending 31 December; submission may take place in the following year.</p><Field title="Email subject — use the approved wording"><input className={input} maxLength={250} value={subject} onChange={e => setSubject(e.target.value)} /></Field><Field title="Email body — include {year} and {deadline}"><textarea rows={8} className={input} maxLength={20000} value={body} onChange={e => setBody(e.target.value)} /></Field><PrimaryButton disabled={busy || !deadline || !subject || !body} onClick={() => void command('create')}>{busy ? 'Creating…' : 'Create collection'}</PrimaryButton></div>{error && <div className="mt-3" role="alert"><ErrorState message={error} /></div>}</Modal>}
    {confirm && <Modal title="Send collection email to all covered employees?" onClose={() => !busy && setConfirm(null)} maxWidthClassName="max-w-3xl"><div className="space-y-4"><p className="text-sm text-slate-500">IPR {confirm.reportingYear} · Deadline: {formatInstantIST(confirm.deadline)} IST</p><h3 className="font-semibold">{confirm.emailSubject.replaceAll('{year}', String(confirm.reportingYear))}</h3><div className="whitespace-pre-wrap rounded-lg bg-slate-50 p-4 text-sm">{confirm.emailBody.replaceAll('{year}', String(confirm.reportingYear)).replaceAll('{deadline}', `${formatInstantIST(confirm.deadline)} IST`)}</div><PrimaryButton disabled={busy} onClick={() => void command('notify')}><Mail size={16} />{busy ? 'Queuing…' : 'Send notification'}</PrimaryButton></div>{error && <div className="mt-3" role="alert"><ErrorState message={error} /></div>}</Modal>}
  </div>
}
