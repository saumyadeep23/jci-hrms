import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../common/ToastProvider'
import { Modal } from '../common/Modal'
import { ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'

export interface AssessmentLine {
  key: string; component: string; itemId: number | null; date: string; description: string
  claimedAmount: number; ceilingAmount: number; defaultAmount: number; recommendedAmount: number
  remarks: string | null; daPercent: number | null; maxDaPercent: number | null
  rateOptions: { policyRowId: number; label: string; amount: number }[]
  ratePolicyRowId: number | null; selectedRate: number | null
}
export interface HrAssessment {
  snapshotVersion: number; lines: AssessmentLine[]; remarks: string | null; assessedAt: string | null
  totals: { claimedTotal: number; recommendedTotal: number; advance: number; netRecommended: number }
}
const money = (value: number) => Number.isFinite(value) ? `₹${value.toFixed(2)}` : 'Invalid amount'
const field = 'w-full rounded border border-slate-300 px-2 py-1.5 text-sm disabled:bg-slate-100'
type Edit = { key: string; amount: string; remarks: string; daPercent: string; ratePolicyRowId: string }

export function TravelClaimHrAssessmentModal({ claimId, claimRef, editable, canForward = false, forwardEndpoint, onClose, onSaved }: {
  claimId: number; claimRef?: string | null; editable: boolean; canForward?: boolean
  forwardEndpoint?: string; onClose: () => void; onSaved?: () => void
}) {
  const query = useQuery({
    queryKey: ['travel-claim-hr-assessment', claimId], refetchOnWindowFocus: false,
    queryFn: async () => (await apiClient.get<HrAssessment>(`/v1/travel-claims/hr/claims/${claimId}/hr-assessment`)).data,
  })
  return <Modal title={`HR Amount Verification - ${claimRef ?? claimId}`} onClose={onClose} maxWidthClassName="max-w-6xl">
    <p className="mb-4 text-sm text-slate-600">HR records verified amounts recommended for sanction. Finance is the sanctioning authority.</p>
    {query.isLoading && <LoadingState label="Loading claim lines and eligible rates." />}
    {query.isError && <ErrorState message={describeApiError(query.error, 'Could not load the HR assessment.')} />}
    {query.data && Array.isArray(query.data.lines) && <AssessmentForm key={`${query.data.snapshotVersion}-${query.data.assessedAt}`}
      data={query.data} claimId={claimId} editable={editable} canForward={canForward} forwardEndpoint={forwardEndpoint} onClose={onClose} onSaved={onSaved} />}
    {!query.data && !query.isLoading && <SecondaryButton onClick={onClose}>Close</SecondaryButton>}
  </Modal>
}

function AssessmentForm({ data, claimId, editable, canForward, forwardEndpoint, onClose, onSaved }: {
  data: HrAssessment; claimId: number; editable: boolean; canForward: boolean; forwardEndpoint?: string; onClose: () => void; onSaved?: () => void
}) {
  const [rows, setRows] = useState<Edit[]>(data.lines.map(l => ({ key: l.key, amount: String(l.recommendedAmount),
    remarks: l.remarks ?? '', daPercent: String(l.daPercent ?? ''), ratePolicyRowId: String(l.ratePolicyRowId ?? '') })))
  const [remarks, setRemarks] = useState(data.remarks ?? '')
  const [confirmSummary, setConfirmSummary] = useState(false)
  const { show } = useToast()
  const cache = useQueryClient()
  const update = (index: number, change: Partial<Edit>) => { setRows(old => old.map((r, i) => i === index ? { ...r, ...change } : r)); setConfirmSummary(false) }
  const value = (index: number) => {
    const line = data.lines[index], row = rows[index]
    if (line.component !== 'DA') return row.amount.trim() === '' ? NaN : Number(row.amount)
    const rate = line.rateOptions.find(r => String(r.policyRowId) === row.ratePolicyRowId)
    return !rate || row.daPercent.trim() === '' ? NaN : Math.round((rate.amount * Number(row.daPercent) / 100 + Number.EPSILON) * 100) / 100
  }
  const invalid = rows.some((row, i) => {
    const line = data.lines[i], amount = value(i), percent = Number(row.daPercent)
    return !Number.isFinite(amount) || amount < 0 || amount > line.defaultAmount + 0.00001 ||
      (amount < line.defaultAmount - 0.00001 && !row.remarks.trim()) ||
      (line.component === 'DA' && (!Number.isFinite(percent) || percent < 0 || percent > (line.maxDaPercent ?? 0)))
  })
  const recommended = rows.reduce((sum, _, i) => sum + (Number.isFinite(value(i)) ? value(i) : 0), 0)
  const heads = [...new Set(data.lines.map(l => l.component))]
  const save = useMutation({
    mutationFn: async (forward: boolean) => {
      await apiClient.post(`/v1/travel-claims/hr/claims/${claimId}/hr-assessment`, {
        snapshotVersion: data.snapshotVersion, remarks: remarks.trim() || null,
        lines: rows.map((row, i) => ({ key: row.key, amount: value(i), remarks: row.remarks.trim() || null,
          daPercent: data.lines[i].component === 'DA' ? Number(row.daPercent) : null,
          ratePolicyRowId: data.lines[i].component === 'DA' ? Number(row.ratePolicyRowId) : null })),
      })
      if (forward) await apiClient.post(forwardEndpoint ?? `/v1/travel-claims/hr/claims/${claimId}/physical-bill-receipt/forward`, { remarks: remarks.trim() || null })
      return forward
    },
    onSuccess: (forward) => {
      show({ tone: 'success', message: forward ? 'Verified amounts submitted to Finance for sanction.' : 'HR amount verification saved.' })
      cache.invalidateQueries({ queryKey: ['travel-claim-hr-assessment', claimId] })
      cache.invalidateQueries({ queryKey: ['travel-claim-finance-workspace'] })
      onSaved?.(); onClose()
    },
    onError: error => show({ tone: 'error', message: describeApiError(error, 'Could not save or forward the verification. Saved verification is retained if forwarding fails.') }),
  })
  return <>
    <p className="mb-3 text-xs text-slate-500">Calculation v{data.snapshotVersion} · {data.assessedAt ? 'Saved HR verification' : 'Defaults - verification not yet saved'}. Reductions require line-wise remarks. Office-paid items remain zero.</p>
    {heads.map(head => <section key={head} className="mb-5">
      <h3 className="mb-2 font-semibold">{head === 'DA' ? 'Daily allowance' : head.replace(/_/g, ' ')}</h3>
      <div className="overflow-x-auto"><table className="w-full min-w-[850px] text-left text-sm">
        <thead className="bg-slate-100"><tr><th className="p-2">Line / date</th><th className="p-2">Claimed</th><th className="p-2">Eligible limit</th><th className="w-60 p-2">{head === 'DA' ? 'Eligible rate / percentage' : 'HR verified amount'}</th><th className="p-2">Recommended</th><th className="w-60 p-2">Remarks for reduction</th></tr></thead>
        <tbody>{data.lines.map((line, i) => line.component !== head ? null : <tr key={line.key} className="border-b border-slate-200 align-top">
          <td className="p-2"><div>{line.description}</div><small>{formatDate(line.date)}</small></td>
          <td className="p-2">{money(line.claimedAmount)}</td><td className="p-2">{money(line.ceilingAmount)}</td>
          <td className="p-2">{head === 'DA' ? <>
            <select aria-label={`DA rate ${line.date}`} className={field} disabled={!editable || save.isPending} value={rows[i].ratePolicyRowId} onChange={e => update(i, { ratePolicyRowId: e.target.value })}>
              {line.rateOptions.map(rate => <option key={rate.policyRowId} value={rate.policyRowId}>{rate.label}</option>)}
            </select>
            <label className="mt-2 block text-xs">Percentage (maximum {line.maxDaPercent}%)<input aria-label={`DA percentage ${line.date}`} type="number" step="0.01" min="0" max={line.maxDaPercent ?? 0} className={field} value={rows[i].daPercent} disabled={!editable || save.isPending} onChange={e => update(i, { daPercent: e.target.value })} /></label>
          </> : <input aria-label={`Verified amount ${line.key}`} className={field} type="number" step="0.01" min="0" max={line.defaultAmount} value={rows[i].amount} disabled={!editable || save.isPending || line.defaultAmount === 0} onChange={e => update(i, { amount: e.target.value })} />}</td>
          <td className="p-2 font-medium">{money(value(i))}</td>
          <td className="p-2"><textarea aria-label={`Remarks ${line.key}`} maxLength={2000} rows={2} className={field} value={rows[i].remarks} disabled={!editable || save.isPending} onChange={e => update(i, { remarks: e.target.value })} /></td>
        </tr>)}</tbody>
      </table></div>
    </section>)}
    <h3 className="mb-2 font-semibold">Claimed and HR-recommended summary</h3>
    <table className="mb-4 w-full text-sm"><thead className="bg-slate-100"><tr><th className="p-2 text-left">Claim head</th><th className="p-2 text-right">Claimed</th><th className="p-2 text-right">Recommended for Finance sanction</th></tr></thead><tbody>
      {heads.map(head => <tr key={head} className="border-b"><td className="p-2">{head.replace(/_/g, ' ')}</td><td className="p-2 text-right">{money(data.lines.filter(l => l.component === head).reduce((n, l) => n + l.claimedAmount, 0))}</td><td className="p-2 text-right">{money(data.lines.reduce((n, l, i) => n + (l.component === head && Number.isFinite(value(i)) ? value(i) : 0), 0))}</td></tr>)}
      <tr className="font-bold"><td className="p-2">Total</td><td className="p-2 text-right">{money(data.totals.claimedTotal)}</td><td className="p-2 text-right">{money(recommended)}</td></tr>
      <tr><td className="p-2">Less: TA advance</td><td /><td className="p-2 text-right">{money(data.totals.advance)}</td></tr>
      <tr className="font-bold"><td className="p-2">Net recommended</td><td /><td className="p-2 text-right">{money(Math.max(0, recommended - data.totals.advance))}</td></tr>
    </tbody></table>
    <label className="block text-sm">Overall verification remarks<textarea aria-label="Overall verification remarks" maxLength={4000} className={`${field} mt-1`} value={remarks} disabled={!editable || save.isPending} onChange={e => { setRemarks(e.target.value); setConfirmSummary(false) }} /></label>
    {editable && <label className="my-4 flex items-center gap-2 text-sm"><input type="checkbox" checked={confirmSummary} onChange={e => setConfirmSummary(e.target.checked)} />I have checked every line and the summary above.</label>}
    {invalid && editable && <p role="alert" className="my-2 text-sm text-red-700">Use amounts within the eligible limit, valid DA percentages and rates, and remarks for every reduction.</p>}
    <div className="mt-4 flex justify-end gap-2"><SecondaryButton onClick={onClose}>Close</SecondaryButton>
      {editable && <PrimaryButton disabled={invalid || !confirmSummary || save.isPending} onClick={() => save.mutate(false)}>Save HR verification</PrimaryButton>}
      {editable && canForward && <PrimaryButton disabled={invalid || !confirmSummary || save.isPending} onClick={() => save.mutate(true)}>Submit and forward to Finance</PrimaryButton>}
    </div>
  </>
}
