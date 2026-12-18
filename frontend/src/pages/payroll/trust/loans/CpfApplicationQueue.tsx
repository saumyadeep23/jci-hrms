import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { Modal } from '../../../../components/common/Modal'
import { Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import { describeApiError } from '../../../../lib/apiError'
import { useDebouncedValue } from '../../../../lib/useDebouncedValue'
import { DatePicker } from '../../../../components/common/DatePicker'
import { CpfSanctionPreviewPanel, formatCpfDate, formatCpfPeriod } from './CpfSanctionPreviewPanel'
import type { CpfSanctionPreview } from './CpfSanctionPreviewPanel'
import type { CpfApplicationResponse, CpfApplicationDocumentSubmission, Page } from '../../../../types/api'

interface QueueItem { application: CpfApplicationResponse; employeeName: string; purposeName: string; refundable: boolean }
const BASE = '/v1/payroll/trust/withdrawal-applications'
const money = (value: number | null) => value == null ? '—' : `₹${Number(value).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`
const date = (value: string) => { const d = new Date(value); return `${String(d.getDate()).padStart(2, '0')}-${String(d.getMonth() + 1).padStart(2, '0')}-${d.getFullYear()}` }

export function CpfApplicationQueue() {
  const { hasPermission } = useAuth()
  const client = useQueryClient()
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<QueueItem | null>(null)
  const [action, setAction] = useState<'review' | 'sanction' | 'disburse' | 'reject'>('review')
  const [amount, setAmount] = useState('')
  const [tenure, setTenure] = useState('')
  const [propertyCost, setPropertyCost] = useState('')
  const [capacity, setCapacity] = useState('')
  const [outstanding, setOutstanding] = useState('')
  const [sanctionDate, setSanctionDate] = useState('')
  const [headDebits, setHeadDebits] = useState<Record<string, string> | null>(null)
  const [downloadError, setDownloadError] = useState<string | null>(null)
  const query = useQuery({ queryKey: ['cpf-application-queue', page], queryFn: async () =>
    (await apiClient.get<Page<QueueItem>>(BASE, { params: { page, size: 25 } })).data })
  const draft = JSON.stringify({
    sanctionedAmount: Number(amount), tenureMonths: tenure ? Number(tenure) : null,
    propertyCost: propertyCost ? Number(propertyCost) : null, payrollDeductionCapacity: capacity ? Number(capacity) : null,
    outstandingLoan: outstanding ? Number(outstanding) : null, sanctionDate: sanctionDate || null,
    headDebits: headDebits ? Object.fromEntries(Object.entries(headDebits).map(([code, value]) => [code, Number(value)])) : null,
  })
  const stableDraft = useDebouncedValue(draft, 300)
  const preview = useQuery({
    queryKey: ['cpf-sanction-preview', selected?.application.id, stableDraft],
    queryFn: async () => (await apiClient.post<CpfSanctionPreview>(`${BASE}/${selected!.application.id}/sanction-preview`, JSON.parse(stableDraft))).data,
    enabled: action === 'sanction' && !!selected && Number(amount) > 0 && draft === stableDraft,
    retry: false,
    placeholderData: (previous, previousQuery) => previousQuery?.queryKey[1] === selected?.application.id ? previous : undefined,
  })
  const sanctionReady = !!preview.data?.canSanction && !preview.isFetching && !preview.isPlaceholderData && !preview.isError && draft === stableDraft
  const mutation = useMutation({ mutationFn: async () => {
    const optional = (value: string) => value.trim() ? Number(value) : null
    return apiClient.put(`${BASE}/${selected!.application.id}/${action}`, action === 'sanction' ? {
      sanctionedAmount: Number(amount), tenureMonths: optional(tenure), propertyCost: optional(propertyCost),
      payrollDeductionCapacity: optional(capacity), outstandingLoan: optional(outstanding),
      sanctionDate: preview.data?.backlogDateEnabled ? sanctionDate || null : null,
      headDebits: headDebits ? Object.fromEntries(Object.entries(headDebits).map(([code, value]) => [code, Number(value)])) : null,
    } : undefined)
  }, onSuccess: () => {
    client.invalidateQueries({ queryKey: ['cpf-application-queue'] })
    client.invalidateQueries({ queryKey: ['cpf-loan-applications-all'] })
    client.invalidateQueries({ queryKey: ['cpf-loan-applications'] })
    setSelected(null)
  } })
  function open(item: QueueItem, next: typeof action) {
    mutation.reset(); setDownloadError(null); setSelected(item); setAction(next)
    setAmount(String(item.application.appliedAmount)); setTenure(item.application.tenureMonths ? String(item.application.tenureMonths) : '')
    setPropertyCost(''); setCapacity(''); setOutstanding('')
    setSanctionDate(item.application.sanctionDate || '')
    setHeadDebits(null)
  }
  function documents(): CpfApplicationDocumentSubmission[] {
    try { const value = JSON.parse(selected?.application.submittedDocuments || '[]'); return Array.isArray(value) ? value : [] } catch { return [] }
  }
  async function download(index: number, filename: string) {
    try {
      setDownloadError(null)
      const response = await apiClient.get(`${BASE}/${selected!.application.id}/documents/${index}`, { responseType: 'blob' })
      const url = URL.createObjectURL(response.data)
      const link = document.createElement('a'); link.href = url; link.download = filename; link.click(); URL.revokeObjectURL(url)
    } catch { setDownloadError('Could not download the supporting document.') }
  }
  return <Card className="mb-6">
    <div className="mb-3 flex items-center justify-between gap-3"><div>
      <h2 className="font-semibold text-slate-800">Loan &amp; Withdrawal Applications</h2>
      <p className="text-xs text-slate-500">Review submitted applications, sanction eligible amounts, and disburse sanctioned applications.</p>
    </div><SecondaryButton onClick={() => client.invalidateQueries({ queryKey: ['cpf-application-queue'] })}>Refresh applications</SecondaryButton></div>
    {query.isLoading && <LoadingState label="Loading applications..." />}
    {query.isError && <ErrorState message={describeApiError(query.error, 'Could not load submitted applications.')} />}
    {query.data && query.data.content.length === 0 && <EmptyState message="No submitted loan or withdrawal applications." />}
    {!!query.data?.content.length && <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b text-xs text-slate-500">
      {['Application / Date', 'Employee', 'Purpose / Type', 'Applied', 'Sanctioned', 'Status', 'Actions'].map(label => <th key={label} className="p-2">{label}</th>)}
    </tr></thead><tbody>{query.data.content.map(item => { const app = item.application; return <tr key={app.id} className="border-b">
      <td className="p-2">{app.applicationNumber}<div className="text-xs text-slate-500">{date(app.createdAt)}</div></td>
      <td className="p-2">{item.employeeName}<div className="text-xs text-slate-500">{app.employeeCode}</div></td>
      <td className="p-2">{item.purposeName}<div className="text-xs text-slate-500">{item.refundable ? 'Loan' : 'Withdrawal'}</div></td>
      <td className="p-2">{money(app.appliedAmount)}</td><td className="p-2">{money(app.sanctionedAmount)}</td><td className="p-2">{app.status}</td>
      <td className="p-2"><div className="flex flex-wrap gap-2">
        <SecondaryButton onClick={() => open(item, 'review')}>Review</SecondaryButton>
        {app.status === 'APPLIED' && hasPermission('CPF_SANCTION') && <SecondaryButton onClick={() => open(item, 'sanction')}>Sanction</SecondaryButton>}
        {app.status === 'APPLIED' && hasPermission('CPF_REJECT') && <SecondaryButton onClick={() => open(item, 'reject')}>Reject</SecondaryButton>}
        {app.status === 'SANCTIONED' && hasPermission('CPF_DISBURSE') && <PrimaryButton onClick={() => open(item, 'disburse')}>Disburse</PrimaryButton>}
      </div></td></tr> })}</tbody></table></div>}
    {query.data && query.data.totalPages > 1 && <div className="mt-3 flex items-center gap-3">
      <SecondaryButton disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</SecondaryButton>
      <span className="text-xs">Page {page + 1} of {query.data.totalPages}</span>
      <SecondaryButton disabled={page + 1 >= query.data.totalPages} onClick={() => setPage(page + 1)}>Next</SecondaryButton>
    </div>}
    {selected && <Modal maxWidthClassName={action === 'sanction' ? 'max-w-5xl' : 'max-w-lg'} title={`${action === 'review' ? 'Review application' : action === 'sanction' ? 'Sanction application' : action === 'disburse' ? 'Disburse application' : 'Reject application'} — ${selected.application.applicationNumber}`} onClose={() => { if (!mutation.isPending) setSelected(null) }}>
      <form className="space-y-4" onSubmit={event => { event.preventDefault(); if (action !== 'sanction' || sanctionReady) mutation.mutate() }}>
        <p>{selected.employeeName} ({selected.application.employeeCode}) · {selected.purposeName}</p>
        <p className="text-sm">Applied: {money(selected.application.appliedAmount)} · Eligible at submission: {money(selected.application.eligibleAmount)} · Sanctioned: {money(selected.application.sanctionedAmount)}</p>
        <div><h3 className="mb-2 text-sm font-medium">Supporting documents</h3>{documents().map((doc, index) => <div key={`${doc.documentName}-${index}`} className="mb-2 flex items-center justify-between gap-2 text-sm"><span>{doc.documentName}</span><SecondaryButton onClick={() => download(index, doc.originalFilename)}>Download {doc.originalFilename}</SecondaryButton></div>)}{documents().length === 0 && <p className="text-xs text-slate-500">No supporting documents submitted.</p>}{downloadError && <ErrorState message={downloadError} />}</div>
        {selected.refundable && selected.application.recoveryCommencementPeriod && <p className="text-sm font-medium">Recovery commencement: {formatCpfPeriod(selected.application.recoveryCommencementPeriod)}</p>}
        {action === 'sanction' && <>
          <div className="grid gap-4 md:grid-cols-2">
          <div><label className="block text-sm">Sanction date<DatePicker value={sanctionDate || preview.data?.sanctionDate || ''} onChange={setSanctionDate} max={preview.data?.serverDate} disabled={!preview.data?.backlogDateEnabled} /></label>
            <p className="mt-1 text-xs text-slate-500">{preview.data?.backlogDateEnabled ? 'Backlog entry: choose the original sanction date. The actual action timestamp is recorded separately.' : `Server action date${preview.data ? ': ' + formatCpfDate(preview.data.serverDate) : ''}.`}</p>
          </div>
          <label className="block text-sm">Sanctioned amount<input className="mt-1 block w-full rounded border p-2" type="number" min="0.01" step="0.01" required value={amount} onChange={e => setAmount(e.target.value)} /></label>
          {selected.refundable && <label className="block text-sm">Tenure (months)<input className="mt-1 block w-full rounded border p-2" type="number" min={preview.data?.eligibility.minTenureMonths ?? 1} max={preview.data?.eligibility.maxTenureMonths ?? undefined} placeholder={preview.data?.eligibility.defaultTenureMonths ? `Default: ${preview.data.eligibility.defaultTenureMonths}` : ''} step="1" value={tenure} onChange={e => setTenure(e.target.value)} /></label>}
          </div>
          <details><summary className="cursor-pointer text-sm">Purpose-specific eligibility inputs (where applicable)</summary><div className="mt-2 space-y-2">
            {([{ label: 'Property cost', value: propertyCost, set: setPropertyCost }, { label: 'Payroll deduction capacity', value: capacity, set: setCapacity }, { label: 'Outstanding loan', value: outstanding, set: setOutstanding }]).map(field => <label key={field.label} className="block text-sm">{field.label}<input className="mt-1 block w-full rounded border p-2" type="number" min="0" step="0.01" value={field.value} onChange={e => field.set(e.target.value)} /></label>)}
          </div></details><p className="text-xs text-slate-500">Eligibility and repayment terms are revalidated when sanction is confirmed.</p>
          <CpfSanctionPreviewPanel data={preview.data} loading={preview.isFetching || draft !== stableDraft}
            headDebits={headDebits} onHeadDebitChange={(code, value) => setHeadDebits(previous => ({
              ...(previous ?? Object.fromEntries((preview.data?.headBalances ?? []).map(head => [head.headCode, String(head.proposedDebit)]))), [code]: value,
            }))} onResetDebits={() => setHeadDebits(null)}
            error={preview.isError ? describeApiError(preview.error, 'Could not load sanction preview.') : undefined} />
        </>}
        {action === 'disburse' && <p className="text-sm">Confirm disbursement of {money(selected.application.sanctionedAmount)}. This posts the CPF ledger debit and starts the loan recovery record where applicable.</p>}
        {action === 'reject' && <p className="text-sm">Confirm rejection of this application.</p>}
        {mutation.isError && <ErrorState message={describeApiError(mutation.error, 'Could not complete the action.')} />}
        <div className="flex justify-end gap-2"><SecondaryButton disabled={mutation.isPending} onClick={() => setSelected(null)}>Close</SecondaryButton>
          {action !== 'review' && <PrimaryButton type="submit" disabled={mutation.isPending || (action === 'sanction' && !sanctionReady)}>{mutation.isPending ? 'Processing...' : action === 'sanction' ? 'Confirm Sanction' : action === 'disburse' ? 'Confirm Disbursement' : 'Confirm Rejection'}</PrimaryButton>}
        </div>
      </form>
    </Modal>}
  </Card>
}
