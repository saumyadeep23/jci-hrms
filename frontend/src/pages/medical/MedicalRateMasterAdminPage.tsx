import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { DatePicker } from '../../components/common/DatePicker'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate, formatInstantIST } from '../../lib/date'
import type { MedicalRateCategory, MedicalRateMasterRequest, MedicalRateMasterResponse, MedicalRateMasterStatus, Page } from '../../types/api'

const BASE = '/v1/medical/rate-masters'
const CATEGORIES: MedicalRateCategory[] = ['CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES']
const STATUSES: MedicalRateMasterStatus[] = ['PENDING_REVIEW', 'ACTIVE', 'INACTIVE', 'REJECTED', 'SUPERSEDED']

const inputClass = 'mt-1 block w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm'

function statusTone(status: MedicalRateMasterStatus): 'neutral' | 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'ACTIVE': return 'success'
    case 'PENDING_REVIEW': return 'warning'
    case 'REJECTED': return 'danger'
    default: return 'neutral'
  }
}

interface FormState {
  category: MedicalRateCategory
  itemCode: string
  itemName: string
  gradeScaleId: string
  unit: string
  rateAmount: string
  recurrenceMonths: string
  conditions: string
  providerConditions: string
  sourceDocument: string
  sourcePage: string
  amendmentReference: string
  effectiveFrom: string
  effectiveTo: string
}

function emptyForm(): FormState {
  return {
    category: 'CONSULTATION', itemCode: '', itemName: '', gradeScaleId: '', unit: '', rateAmount: '', recurrenceMonths: '',
    conditions: '', providerConditions: '', sourceDocument: '', sourcePage: '', amendmentReference: '', effectiveFrom: '', effectiveTo: '',
  }
}

/**
 * MED-1: Policy & Rate Master maker-checker admin screen. Every rate is sourced from a real
 * document reference (sourceDocument/sourcePage/amendmentReference are mandatory-in-spirit fields
 * surfaced here so no rate is entered without a traceable source) and takes effect only on its
 * stated effective date - historical rows (SUPERSEDED/INACTIVE) are preserved exactly as approved.
 */
export function MedicalRateMasterAdminPage() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const qc = useQueryClient()
  const canSubmit = hasPermission('MEDICAL_RATE_MASTER_SUBMIT')
  const canApprove = hasPermission('MEDICAL_RATE_MASTER_APPROVE')

  const [statusFilter, setStatusFilter] = useState<MedicalRateMasterStatus>('PENDING_REVIEW')
  const [showForm, setShowForm] = useState(false)
  const [form, setForm] = useState<FormState>(emptyForm())
  const [historyFor, setHistoryFor] = useState<{ category: MedicalRateCategory; itemCode: string } | null>(null)
  const [rejectingId, setRejectingId] = useState<number | null>(null)
  const [rejectRemarks, setRejectRemarks] = useState('')

  const listQuery = useQuery({
    queryKey: ['medical-rate-masters', statusFilter],
    queryFn: async () => (await apiClient.get<Page<MedicalRateMasterResponse>>(BASE, { params: { status: statusFilter, size: 100 } })).data,
  })
  const rows = listQuery.data?.content ?? []

  const historyQuery = useQuery({
    queryKey: ['medical-rate-master-history', historyFor],
    queryFn: async () => (await apiClient.get<MedicalRateMasterResponse[]>(`${BASE}/history`, { params: historyFor })).data,
    enabled: historyFor != null,
  })

  function invalidate() {
    qc.invalidateQueries({ queryKey: ['medical-rate-masters'] })
  }

  const submitMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalRateMasterResponse>(BASE, {
      category: form.category, itemCode: form.itemCode.trim(), itemName: form.itemName.trim(),
      gradeScaleId: form.gradeScaleId.trim() ? Number(form.gradeScaleId) : null,
      unit: form.unit.trim(), rateAmount: Number(form.rateAmount),
      recurrenceMonths: form.recurrenceMonths.trim() ? Number(form.recurrenceMonths) : null,
      conditions: form.conditions.trim() || null, providerConditions: form.providerConditions.trim() || null,
      sourceDocument: form.sourceDocument.trim(), sourcePage: form.sourcePage.trim() || null,
      amendmentReference: form.amendmentReference.trim() || null,
      effectiveFrom: form.effectiveFrom, effectiveTo: form.effectiveTo || null,
    } satisfies MedicalRateMasterRequest)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Rate submitted for review.' }); setForm(emptyForm()); setShowForm(false); setStatusFilter('PENDING_REVIEW'); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not submit the rate.') }),
  })

  const approveMutation = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<MedicalRateMasterResponse>(`${BASE}/${id}/approve`, { remarks: null })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Rate approved and active.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not approve the rate.') }),
  })
  const rejectMutation = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<MedicalRateMasterResponse>(`${BASE}/${id}/reject`, { remarks: rejectRemarks.trim() || null })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Rate rejected.' }); setRejectingId(null); setRejectRemarks(''); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reject the rate.') }),
  })
  const deactivateMutation = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<MedicalRateMasterResponse>(`${BASE}/${id}/deactivate`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Rate deactivated.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not deactivate the rate.') }),
  })

  const requiredFilled = Boolean(form.itemCode.trim() && form.itemName.trim() && form.unit.trim() && form.rateAmount.trim()
    && form.sourceDocument.trim() && form.effectiveFrom)

  return (
    <div>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
        <div className="flex gap-2">
          {STATUSES.map((s) => (
            <button key={s} type="button" onClick={() => setStatusFilter(s)}
              className={`rounded-md px-2.5 py-1 text-xs font-medium ${statusFilter === s ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>
              {s.replace(/_/g, ' ')}
            </button>
          ))}
        </div>
        {canSubmit && <PrimaryButton onClick={() => setShowForm((v) => !v)}>{showForm ? 'Cancel' : '+ Submit New Rate'}</PrimaryButton>}
      </div>

      {showForm && canSubmit && (
        <Card className="mb-4">
          <h3 className="text-sm font-semibold text-slate-700">Submit a Rate for Review</h3>
          <p className="mt-1 text-xs text-slate-500">Every rate must cite the source document/circular it comes from - no value may be invented.</p>
          <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <label className="text-xs font-medium text-slate-600">Category
              <select className={inputClass} value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value as MedicalRateCategory })}>
                {CATEGORIES.map((c) => <option key={c} value={c}>{c}</option>)}
              </select>
            </label>
            <label className="text-xs font-medium text-slate-600">Item Code *
              <input className={inputClass} value={form.itemCode} onChange={(e) => setForm({ ...form, itemCode: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Item Name *
              <input className={inputClass} value={form.itemName} onChange={(e) => setForm({ ...form, itemName: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Grade/Scale ID (blank = all grades)
              <input className={inputClass} value={form.gradeScaleId} onChange={(e) => setForm({ ...form, gradeScaleId: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Unit *
              <input className={inputClass} value={form.unit} onChange={(e) => setForm({ ...form, unit: e.target.value })} placeholder="e.g. per test, per day" />
            </label>
            <label className="text-xs font-medium text-slate-600">Rate Amount *
              <input type="number" min={0} step={0.01} className={inputClass} value={form.rateAmount} onChange={(e) => setForm({ ...form, rateAmount: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Recurrence (months)
              <input type="number" min={1} step={1} className={inputClass} value={form.recurrenceMonths} onChange={(e) => setForm({ ...form, recurrenceMonths: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Source Document *
              <input className={inputClass} value={form.sourceDocument} onChange={(e) => setForm({ ...form, sourceDocument: e.target.value })} placeholder="Circular / policy reference" />
            </label>
            <label className="text-xs font-medium text-slate-600">Source Page
              <input className={inputClass} value={form.sourcePage} onChange={(e) => setForm({ ...form, sourcePage: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Amendment Reference
              <input className={inputClass} value={form.amendmentReference} onChange={(e) => setForm({ ...form, amendmentReference: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Effective From *
              <DatePicker value={form.effectiveFrom} onChange={(v) => setForm({ ...form, effectiveFrom: v })} />
            </label>
            <label className="text-xs font-medium text-slate-600">Effective To
              <DatePicker value={form.effectiveTo} onChange={(v) => setForm({ ...form, effectiveTo: v })} />
            </label>
            <label className="text-xs font-medium text-slate-600 sm:col-span-2 lg:col-span-3">Conditions
              <textarea rows={2} className={inputClass} value={form.conditions} onChange={(e) => setForm({ ...form, conditions: e.target.value })} />
            </label>
            <label className="text-xs font-medium text-slate-600 sm:col-span-2 lg:col-span-3">Provider Conditions
              <textarea rows={2} className={inputClass} value={form.providerConditions} onChange={(e) => setForm({ ...form, providerConditions: e.target.value })} />
            </label>
          </div>
          <div className="mt-3">
            <PrimaryButton disabled={!requiredFilled || submitMutation.isPending} onClick={() => submitMutation.mutate()}>Submit for Review</PrimaryButton>
          </div>
        </Card>
      )}

      {listQuery.isLoading && <LoadingState label="Loading rate masters…" />}
      {listQuery.isError && <ErrorState message="Could not load rate masters." retry={() => listQuery.refetch()} />}
      {!listQuery.isLoading && rows.length === 0 && <EmptyState message="No rates in this status." />}

      <div className="space-y-3">
        {rows.map((r) => (
          <Card key={r.id}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div>
                <h3 className="text-sm font-semibold text-slate-800">{r.itemName} <span className="text-xs text-slate-400">({r.itemCode}, v{r.version})</span></h3>
                <p className="mt-1 text-sm text-slate-600">
                  {r.category} · ₹{r.rateAmount.toFixed(2)} / {r.unit} · Grade: {r.gradeScaleCode ?? 'All grades'}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Effective {formatDate(r.effectiveFrom)}{r.effectiveTo ? ` to ${formatDate(r.effectiveTo)}` : ' onward'} · Source: {r.sourceDocument}
                  {r.sourcePage ? `, p.${r.sourcePage}` : ''}
                </p>
                <p className="mt-1 text-xs text-slate-400">
                  Submitted by {r.submittedByCode ?? '-'} on {formatInstantIST(r.submittedAt)}
                  {r.reviewedByCode ? ` · Reviewed by ${r.reviewedByCode} on ${formatInstantIST(r.reviewedAt)}` : ''}
                </p>
                {r.reviewRemarks && <p className="mt-1 text-xs text-slate-500">Remarks: {r.reviewRemarks}</p>}
              </div>
              <Badge tone={statusTone(r.status)}>{r.status.replace(/_/g, ' ')}</Badge>
            </div>
            <div className="mt-3 flex flex-wrap gap-2">
              <SecondaryButton onClick={() => setHistoryFor({ category: r.category, itemCode: r.itemCode })}>View History</SecondaryButton>
              {canApprove && r.status === 'PENDING_REVIEW' && (
                <>
                  <PrimaryButton disabled={approveMutation.isPending} onClick={() => approveMutation.mutate(r.id)}>Approve</PrimaryButton>
                  <SecondaryButton onClick={() => setRejectingId(r.id)}>Reject</SecondaryButton>
                </>
              )}
              {canApprove && r.status === 'ACTIVE' && (
                <SecondaryButton disabled={deactivateMutation.isPending} onClick={() => deactivateMutation.mutate(r.id)}>Deactivate</SecondaryButton>
              )}
            </div>
            {rejectingId === r.id && (
              <div className="mt-3 rounded-md border border-slate-200 p-3">
                <label className="text-xs font-medium text-slate-600">Rejection reason
                  <textarea rows={2} className={inputClass} value={rejectRemarks} onChange={(e) => setRejectRemarks(e.target.value)} />
                </label>
                <div className="mt-2 flex gap-2">
                  <PrimaryButton disabled={!rejectRemarks.trim() || rejectMutation.isPending} onClick={() => rejectMutation.mutate(r.id)}>Confirm Reject</PrimaryButton>
                  <SecondaryButton onClick={() => { setRejectingId(null); setRejectRemarks('') }}>Cancel</SecondaryButton>
                </div>
              </div>
            )}
          </Card>
        ))}
      </div>

      {historyFor && (
        <div className="mt-6">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-700">History: {historyFor.itemCode}</h3>
            <SecondaryButton onClick={() => setHistoryFor(null)}>Close</SecondaryButton>
          </div>
          {historyQuery.isLoading && <LoadingState label="Loading history…" />}
          {historyQuery.isError && <ErrorState message="Could not load history." />}
          <div className="mt-2 space-y-2">
            {(historyQuery.data ?? []).map((h) => (
              <div key={h.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md bg-slate-50 p-3 text-sm">
                <span>v{h.version} · ₹{h.rateAmount.toFixed(2)} / {h.unit} · {formatDate(h.effectiveFrom)}{h.effectiveTo ? ` - ${formatDate(h.effectiveTo)}` : ''}</span>
                <Badge tone={statusTone(h.status)}>{h.status.replace(/_/g, ' ')}</Badge>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
