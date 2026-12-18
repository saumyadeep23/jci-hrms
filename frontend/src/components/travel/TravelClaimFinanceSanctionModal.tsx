import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import type { TravelClaimDocumentResponse, TravelClaimFinanceWorkspaceItem, TravelRoadActualOption } from '../../types/api'
import type { HrAssessment } from './TravelClaimHrAssessmentModal'
import { Modal } from '../common/Modal'
import { ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { useToast } from '../common/ToastProvider'
import { formatInstantIST } from '../../lib/date'
import { describeApiError } from '../../lib/apiError'

const BASE = '/v1/travel-claims/finance'
const field = 'w-full rounded border border-slate-300 px-2 py-1.5 text-sm disabled:bg-slate-100'
const money = (n: number) => Number.isFinite(n) ? `₹${n.toFixed(2)}` : 'Invalid amount'
export const FINANCE_DECLARATION = 'I have checked the bill, all line items and supporting documents, and found them correct for sanction.'
interface SavedSanction { lines: { key: string; sanctionedAmount: number; remarks: string | null; actualFareSanctioned: boolean }[]; deductionAmount: number; deductionReason: string | null; remarks: string | null; netPayable: number; checkedAt: string }
type Edit = { key: string; amount: string; remarks: string; actualFareSanctioned: boolean }

export function TravelClaimFinanceSanctionModal({ item, onClose, canReturn }: {
  item: TravelClaimFinanceWorkspaceItem; onClose: () => void; canReturn: boolean
}) {
  const { show } = useToast()
  const cache = useQueryClient()
  const readOnly = item.financeBillStatus === 'APPROVED' || item.status === 'FINANCIALLY_APPROVED'
  const [sanctionPending, setSanctionPending] = useState(false)
  const [returnComments, setReturnComments] = useState('')
  const [selectedDocumentId, setSelectedDocumentId] = useState<number | null>(null)
  const assessment = useQuery({ queryKey: ['travel-claim-hr-assessment', item.claimId], refetchOnWindowFocus: false,
    queryFn: async () => (await apiClient.get<HrAssessment>(`/v1/travel-claims/hr/claims/${item.claimId}/hr-assessment`)).data })
  const road = useQuery({ queryKey: ['travel-road-actual-options', item.claimId], refetchOnWindowFocus: false,
    queryFn: async () => (await apiClient.get<TravelRoadActualOption[]>(`${BASE}/${item.claimId}/actual-road-options`)).data })
  const documents = useQuery({ queryKey: ['travel-finance-documents', item.claimId],
    queryFn: async () => (await apiClient.get<TravelClaimDocumentResponse[]>(`${BASE}/${item.claimId}/documents`)).data })
  const saved = useQuery({ queryKey: ['travel-finance-sanction-detail', item.claimId], enabled: readOnly,
    queryFn: async () => (await apiClient.get<SavedSanction | null>(`${BASE}/${item.claimId}/sanction-detail`)).data })
  const returned = useMutation({ mutationFn: async () => apiClient.post(`${BASE}/${item.claimId}/return-to-hr`, { reason: returnComments.trim() }),
    onSuccess: () => { cache.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] }); show({ tone: 'success', message: 'Bill returned to HR with comments.' }); onClose() },
    onError: error => show({ tone: 'error', message: describeApiError(error, 'Could not return this bill to HR.') }) })
  const docs = Array.isArray(documents.data) ? documents.data : []
  return <Modal title={`Finance Sanction - ${item.claimRef ?? item.claimId}`} onClose={onClose} maxWidthClassName="max-w-[96vw]">
    <div className="mb-4 text-sm text-slate-600">{item.employeeName} ({item.employeeCode}) · Review every claim line and its evidence before sanction.</div>
    <div className="grid gap-5 xl:grid-cols-[minmax(0,1.6fr)_minmax(340px,1fr)]">
      <div className="min-w-0">
        {assessment.isLoading && <LoadingState label="Loading verified bill lines." />}
        {(assessment.isError || road.isError) && <ErrorState message="Could not load verified lines and sanction limits. Reload or return the bill to HR with comments." />}
        {readOnly && saved.isLoading && <LoadingState label="Loading recorded Finance sanction." />}
        {readOnly && !saved.isLoading && !saved.data && <ErrorState message="No line-wise sanction was recorded for this legacy bill. The aggregate sanction remains in the bill details." />}
        {assessment.data && Array.isArray(assessment.data.lines) && road.isSuccess && (!readOnly || !!saved.data) && <SanctionLines key={`${assessment.data.snapshotVersion}-${assessment.data.assessedAt}`}
          claimId={item.claimId} assessment={assessment.data} actualOptions={Array.isArray(road.data) ? road.data : []}
          readOnly={readOnly} saved={saved.data ?? null} onPending={setSanctionPending} docs={docs} evidenceReady={documents.isSuccess} returnPending={returned.isPending} onView={setSelectedDocumentId} onClose={onClose} />}
        {canReturn && !readOnly && <section className="mt-5 rounded border border-amber-200 bg-amber-50 p-3">
          <label className="block text-sm font-medium">Comments for return to HR (mandatory)<textarea aria-label="Comments for return to HR" maxLength={4000} rows={2} className={`${field} mt-2`} value={returnComments} onChange={e => setReturnComments(e.target.value)} /></label>
          <div className="mt-2 flex justify-end"><SecondaryButton disabled={!returnComments.trim() || returned.isPending || sanctionPending} onClick={() => returned.mutate()}>Return to HR with comments</SecondaryButton></div>
        </section>}
      </div>
      <aside className="min-w-0 rounded border border-slate-200 bg-slate-50 p-3 xl:sticky xl:top-0 xl:self-start">
        <h3 className="font-semibold">Supporting documents</h3>
        {documents.isLoading && <LoadingState label="Loading supporting documents." />}
        {documents.isError && <ErrorState message="Could not load supporting evidence. Reload or return to HR before sanctioning." />}
        <select aria-label="Supporting document" className={`${field} my-3 bg-white`} value={selectedDocumentId ?? ''} onChange={e => setSelectedDocumentId(e.target.value ? Number(e.target.value) : null)}>
          <option value="">Select a document to view alongside</option>
          {docs.map(doc => <option key={doc.id} value={doc.id}>{doc.legSequenceNo ? `Leg ${doc.legSequenceNo} - ` : doc.staySequenceNo ? `Stay ${doc.staySequenceNo} - ` : ''}{doc.originalFilename ?? doc.category}</option>)}
        </select>
        <EvidencePreview claimId={item.claimId} document={docs.find(d => d.id === selectedDocumentId) ?? null} />
        {!documents.isLoading && docs.length === 0 && <p className="mt-2 text-sm text-slate-500">No uploaded supporting documents are listed for this bill.</p>}
      </aside>
    </div>
    <div className="mt-4 flex justify-end"><SecondaryButton onClick={onClose}>Close</SecondaryButton></div>
  </Modal>
}

function EvidencePreview({ claimId, document }: { claimId: number; document: TravelClaimDocumentResponse | null }) {
  const [state, setState] = useState<{ url: string | null; mime: string; error: string | null; loading: boolean }>({ url: null, mime: '', error: null, loading: false })
  useEffect(() => {
    let disposed = false, url: string | null = null
    setState({ url: null, mime: '', error: null, loading: !!document })
    if (document) {
      const mime = document.mimeType ?? ''
      if (!['application/pdf', 'image/png', 'image/jpeg', 'image/webp', 'image/gif'].includes(mime)) {
        setState({ url: null, mime, error: 'Inline preview supports PDF and image evidence. Return to HR if a readable document is required.', loading: false })
      } else apiClient.get<Blob>(`${BASE}/${claimId}/documents/${document.id}/view`, { responseType: 'blob' }).then(response => {
        if (disposed) return
        url = URL.createObjectURL(new Blob([response.data], { type: mime }))
        setState({ url, mime, error: null, loading: false })
      }).catch(error => { if (!disposed) setState({ url: null, mime, error: describeApiError(error, 'Could not open the supporting document.'), loading: false }) })
    }
    return () => { disposed = true; if (url) URL.revokeObjectURL(url) }
  }, [claimId, document?.id, document?.mimeType])
  return <div className="flex h-[65vh] items-center justify-center overflow-auto rounded border bg-white">
    {state.loading && <LoadingState label="Opening supporting evidence." />}
    {state.error && <div className="p-3"><ErrorState message={state.error} /></div>}
    {state.url && (state.mime === 'application/pdf' ? <iframe title="Supporting document preview" className="h-full w-full" src={`${state.url}#toolbar=0&navpanes=0`} /> : <img alt={document?.originalFilename ?? 'Supporting evidence'} className="max-h-full max-w-full object-contain" src={state.url} />)}
    {!document && <p className="p-5 text-center text-sm text-slate-500">Use a line's View evidence button or select an uploaded document above.</p>}
  </div>
}

function SanctionLines({ claimId, assessment, actualOptions, docs, evidenceReady, returnPending, readOnly, saved, onPending, onView, onClose }: {
  claimId: number; assessment: HrAssessment; actualOptions: TravelRoadActualOption[]; docs: TravelClaimDocumentResponse[]
  evidenceReady: boolean; returnPending: boolean; readOnly: boolean; saved: SavedSanction | null; onPending: (pending: boolean) => void; onView: (id: number) => void; onClose: () => void
}) {
  const { show } = useToast()
  const cache = useQueryClient()
  const [rows, setRows] = useState<Edit[]>(assessment.lines.map(line => ({ key: line.key, amount: String(saved?.lines.find(l => l.key === line.key)?.sanctionedAmount ?? line.recommendedAmount), remarks: saved?.lines.find(l => l.key === line.key)?.remarks ?? line.remarks ?? '', actualFareSanctioned: saved?.lines.find(l => l.key === line.key)?.actualFareSanctioned ?? false })))
  const [checked, setChecked] = useState(readOnly)
  const [deduction, setDeduction] = useState(saved ? String(saved.deductionAmount) : '')
  const [deductionReason, setDeductionReason] = useState(saved?.deductionReason ?? '')
  const [remarks, setRemarks] = useState(saved?.remarks ?? '')
  const update = (i: number, change: Partial<Edit>) => { setRows(old => old.map((r, index) => index === i ? { ...r, ...change } : r)); setChecked(false) }
  const option = (key: string) => actualOptions.find(o => key === `LEG:${o.legId}` && o.requested && o.billProvided && o.claimedAmount != null)
  const cents = (n: number) => Math.round(n * 100)
  const amounts = rows.map(row => row.amount.trim() === '' ? NaN : Number(row.amount))
  const grossCents = amounts.reduce((sum, amount) => sum + (Number.isFinite(amount) ? cents(amount) : 0), 0)
  const netCents = Math.max(0, grossCents - cents(assessment.totals.advance))
  const deductionValue = deduction.trim() ? Number(deduction) : 0
  const unroundedCents = netCents - cents(deductionValue)
  const payable = Math.floor((unroundedCents + 50) / 100)
  const invalid = !assessment.assessedAt || !evidenceReady || returnPending || rows.some((row, i) => {
    const amount = amounts[i], source = assessment.lines[i]
    const max = row.actualFareSanctioned ? option(row.key)?.claimedAmount ?? -1 : source.defaultAmount
    return !Number.isFinite(amount) || amount < 0 || amount > max + 0.000001 || Math.abs(amount * 100 - cents(amount)) > 0.000001 ||
      ((Math.abs(amount - source.claimedAmount) > 0.000001 || row.actualFareSanctioned) && !row.remarks.trim())
  }) || !Number.isFinite(deductionValue) || deductionValue < 0 || cents(deductionValue) > netCents ||
    Math.abs(deductionValue * 100 - cents(deductionValue)) > 0.000001 || (deductionValue > 0 && !deductionReason.trim())
  const sanction = useMutation({ onMutate: () => onPending(true), onSettled: () => onPending(false), mutationFn: async () => apiClient.post(`${BASE}/${claimId}/sanction`, {
    snapshotVersion: assessment.snapshotVersion, hrAssessedAt: assessment.assessedAt, checkedAndFoundCorrect: checked,
    lines: rows.map((row, i) => ({ key: row.key, amount: amounts[i], remarks: row.remarks.trim() || null, actualFareSanctioned: row.actualFareSanctioned })),
    deductionAmount: deductionValue || null, deductionReason: deductionValue ? deductionReason.trim() : null, remarks: remarks.trim() || null,
  }), onSuccess: () => { cache.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] }); show({ tone: 'success', message: 'Line-wise Finance sanction recorded and handed off for payment.' }); onClose() },
  onError: error => show({ tone: 'error', message: describeApiError(error, 'Could not sanction this bill.') }) })
  const heads = [...new Set(assessment.lines.map(l => l.component))]
  return <>
    {readOnly && saved && <p className="mb-3 text-sm text-emerald-800">Recorded Finance sanction · Declaration confirmed on {formatInstantIST(saved.checkedAt)} IST</p>}
    {!assessment.assessedAt && <ErrorState message="HR line-wise verification has not been saved. Return the bill to HR before sanction." />}
    <div className="max-h-[53vh] overflow-auto rounded border border-slate-200"><table className="w-full min-w-[780px] text-left text-sm">
      <thead className="sticky top-0 bg-slate-100"><tr><th className="p-2">Line item / supporting evidence</th><th className="p-2">Claimed</th><th className="p-2">HR recommended</th><th className="w-32 p-2">Sanctioned</th><th className="w-52 p-2">Remarks if different</th></tr></thead>
      {heads.map(head => <tbody key={head}><tr className="bg-emerald-50"><th colSpan={5} className="p-2">{head.replace(/_/g, ' ')}</th></tr>{assessment.lines.map((line, i) => line.component !== head ? null : <tr key={line.key} className="border-b align-top">
        <td className="p-2"><div>{line.description}</div><small className="text-slate-500">{line.date}</small>
          {line.component === 'DA' && <div className="text-xs text-slate-500">HR basis: {line.daPercent}% × {money(line.selectedRate ?? 0)}</div>}
          <div className="mt-2 flex flex-wrap gap-1">{docs.filter(doc => (line.component === 'JOURNEY' && doc.legId === line.itemId) || (line.component === 'ACCOMMODATION' && doc.stayId === line.itemId)).map(doc => <button key={doc.id} type="button" className="text-xs text-brand-forest underline" onClick={() => onView(doc.id)}>View evidence: {doc.originalFilename ?? doc.category}</button>)}</div>
          {line.remarks && <div className="mt-1 text-xs text-slate-500">HR remarks: {line.remarks}</div>}
          {option(line.key) && <label className="mt-2 flex items-start gap-1 text-xs"><input type="checkbox" aria-label={`Sanction actual fare ${line.key}`} checked={rows[i].actualFareSanctioned} disabled={readOnly || sanction.isPending || returnPending} onChange={e => update(i, { actualFareSanctioned: e.target.checked, amount: String(e.target.checked ? option(line.key)!.claimedAmount : Math.min(amounts[i], line.defaultAmount)) })} />Explicitly sanction bill-supported actual fare</label>}
        </td><td className="p-2">{money(line.claimedAmount)}</td><td className="p-2">{money(line.recommendedAmount)}</td>
        <td className="p-2"><input aria-label={`Sanctioned amount ${line.key}`} type="number" step="0.01" min="0" className={field} value={rows[i].amount} disabled={readOnly || sanction.isPending || returnPending || line.defaultAmount === 0 && !option(line.key)} onChange={e => update(i, { amount: e.target.value })} /><small>Limit {money(rows[i].actualFareSanctioned ? option(line.key)?.claimedAmount ?? 0 : line.defaultAmount)}</small></td>
        <td className="p-2"><textarea aria-label={`Sanction remarks ${line.key}`} rows={3} maxLength={2000} className={field} value={rows[i].remarks} disabled={readOnly || sanction.isPending || returnPending} onChange={e => update(i, { remarks: e.target.value })} /></td>
      </tr>)}</tbody>)}
    </table></div>
    <h3 className="mb-2 mt-4 font-semibold">Claimed / sanctioned summary</h3>
    <table className="w-full text-sm"><thead className="bg-slate-100"><tr><th className="p-2 text-left">Claim head</th><th className="p-2 text-right">Claimed</th><th className="p-2 text-right">Sanctioned</th></tr></thead><tbody>
      {heads.map(head => <tr key={head} className="border-b"><td className="p-2">{head.replace(/_/g, ' ')}</td><td className="p-2 text-right">{money(assessment.lines.reduce((n, l) => n + (l.component === head ? l.claimedAmount : 0), 0))}</td><td className="p-2 text-right">{money(assessment.lines.reduce((n, l, i) => n + (l.component === head && Number.isFinite(amounts[i]) ? amounts[i] : 0), 0))}</td></tr>)}
      <tr className="font-bold"><td className="p-2">Total</td><td className="p-2 text-right">{money(assessment.totals.claimedTotal)}</td><td className="p-2 text-right">{money(grossCents / 100)}</td></tr>
      <tr><td className="p-2">Less: TA advance</td><td /><td className="p-2 text-right">{money(assessment.totals.advance)}</td></tr>
    </tbody></table>
    <div className="mt-3 grid gap-3 sm:grid-cols-2"><label className="text-sm">Deductions / recoveries<input aria-label="Deductions / recoveries" disabled={readOnly || sanction.isPending || returnPending} className={field} type="number" min="0" step="0.01" value={deduction} onChange={e => { setDeduction(e.target.value); setChecked(false) }} /></label>
      <label className="text-sm">Deduction comments{deductionValue > 0 ? ' (mandatory)' : ''}<textarea aria-label="Deduction comments" disabled={readOnly || sanction.isPending || returnPending} className={field} maxLength={2000} value={deductionReason} onChange={e => { setDeductionReason(e.target.value); setChecked(false) }} /></label></div>
    <label className="mt-3 block text-sm">Overall sanction remarks<textarea aria-label="Overall sanction remarks" disabled={readOnly || sanction.isPending || returnPending} className={field} maxLength={4000} value={remarks} onChange={e => { setRemarks(e.target.value); setChecked(false) }} /></label>
    <div className="mt-3 rounded bg-emerald-50 p-3 text-sm">Rounding adjustment: {money(payable - unroundedCents / 100)}<div className="mt-1 font-semibold">Net sanctioned / payable: ₹{Number.isFinite(payable) ? payable.toFixed(0) : '-'}</div></div>
    <label className="my-4 flex items-start gap-2 text-sm font-medium"><input aria-label={FINANCE_DECLARATION} type="checkbox" checked={checked} disabled={readOnly || sanction.isPending || returnPending} onChange={e => setChecked(e.target.checked)} />{FINANCE_DECLARATION}</label>
    {invalid && !readOnly && <p className="mb-2 text-sm text-red-700">Complete the saved HR verification, use admissible amounts, and enter remarks for every difference from the claim.</p>}
    {!readOnly && <div className="flex justify-end"><PrimaryButton disabled={invalid || !checked || sanction.isPending} onClick={() => sanction.mutate()}>Submit Finance sanction</PrimaryButton></div>}
  </>
}
