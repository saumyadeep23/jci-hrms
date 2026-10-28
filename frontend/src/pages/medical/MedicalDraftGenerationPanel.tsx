import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../../components/common/ToastProvider'
import {
  Badge,
  EmptyState,
  LoadingState,
  PrimaryButton,
  SecondaryButton,
} from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import type {
  MedicalClaimDraftGenerationApplyRequest,
  MedicalClaimDraftGenerationLineDecisionRequest,
  MedicalClaimDraftGenerationLineDecisionType,
  MedicalClaimDraftGenerationLineResponse,
  MedicalClaimDraftGenerationResponse,
  MedicalClaimResponse,
  MedicalDraftPreparationStatus,
  MedicalRateCategory,
} from '../../types/api'

function portalBase(employeeCode: string): string {
  return `/v1/medical-claims/portal/employee/${employeeCode}`
}

const CATEGORIES: MedicalRateCategory[] = ['CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES', 'MEDICINE']

const STATUS_COPY: Record<MedicalDraftPreparationStatus, { label: string; tone: 'neutral' | 'success' | 'warning' | 'danger' | 'brand'; description: string }> = {
  DOCUMENT_INTAKE: { label: 'Not yet generated', tone: 'neutral', description: 'Upload and identify your evidence, then generate a first draft from it, or prepare the bill manually.' },
  GENERATION_PENDING: { label: 'Generating…', tone: 'brand', description: 'A draft is currently being generated from your uploaded documents.' },
  GENERATED: { label: 'Draft generated', tone: 'success', description: 'A draft was generated cleanly from your documents. Review each proposed expense below before it becomes part of your claim.' },
  GENERATION_REQUIRES_REVIEW: { label: 'Draft generated — review needed', tone: 'warning', description: 'A draft was generated, but some values need your explicit confirmation before they can be added to your claim (low confidence, possible duplicates, or a mismatch with the beneficiary).' },
  GENERATION_UNAVAILABLE: { label: 'Automatic generation unavailable', tone: 'danger', description: 'The documents could not be processed. The extraction service may be loading, busy, or may have encountered a document-processing error. You can retry after the service is ready, or use Prepare Manually.' },
  MANUAL: { label: 'Prepared manually', tone: 'neutral', description: 'You chose to prepare this claim manually. Add your expense lines below in Review & Edit.' },
}

interface LineDecisionFormState {
  decision: MedicalClaimDraftGenerationLineDecisionType
  category: MedicalRateCategory | ''
  reviewConfirmed: boolean
  resolutionNote: string
}

function initialFormState(line: MedicalClaimDraftGenerationLineResponse): LineDecisionFormState {
  return {
    decision: (line.decisionStatus as MedicalClaimDraftGenerationLineDecisionType | null) ?? 'EXCLUDE',
    category: line.categoryHint ?? line.decisionCategory ?? '',
    reviewConfirmed: line.reviewConfirmed,
    resolutionNote: '',
  }
}

export function MedicalDraftGenerationPanel({ employeeCode, claim, documentCount, onChanged }: {
  employeeCode: string
  claim: MedicalClaimResponse
  documentCount: number
  onChanged: () => void
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)
  const latestKey = ['medical-draft-generation-latest', employeeCode, claim.id]

  const latestQuery = useQuery({
    queryKey: latestKey,
    queryFn: async () => {
      const response = await apiClient.get<MedicalClaimDraftGenerationResponse>(`${base}/claims/${claim.id}/generation/latest`,
        { validateStatus: (status) => status === 200 || status === 204 })
      return response.status === 204 ? null : response.data
    },
  })
  const latest = latestQuery.data ?? null

  const [forms, setForms] = useState<Record<number, LineDecisionFormState>>({})

  function formFor(line: MedicalClaimDraftGenerationLineResponse): LineDecisionFormState {
    return forms[line.id] ?? initialFormState(line)
  }
  function updateForm(lineId: number, patch: Partial<LineDecisionFormState>) {
    setForms((prev) => ({ ...prev, [lineId]: { ...(prev[lineId] ?? initialFormState(latest!.lines.find((l) => l.id === lineId)!)), ...patch } }))
  }

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: latestKey })
    onChanged()
  }

  const generateMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimDraftGenerationResponse>(`${base}/claims/${claim.id}/generation`)).data,
    onSuccess: (result) => {
      setForms({})
      show({
        tone: result.status === 'UNAVAILABLE' ? 'info' : 'success',
        message: result.status === 'UNAVAILABLE'
          ? 'Automatic generation is unavailable right now - use Prepare Manually, or try again later.'
          : `Draft generated: ${result.lines.length} proposed expense line(s) to review.`,
      })
      invalidate()
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not generate a draft.') }),
  })

  const prepareManuallyMutation = useMutation({
    mutationFn: async () => apiClient.post(`${base}/claims/${claim.id}/prepare-manually`),
    onSuccess: () => { show({ tone: 'success', message: 'Preparing manually. Add your expense lines below.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not switch to manual preparation.') }),
  })

  const applyMutation = useMutation({
    mutationFn: async () => {
      if (!latest) return
      const decisions: MedicalClaimDraftGenerationLineDecisionRequest[] = latest.lines.map((line) => {
        const form = formFor(line)
        return {
          generationLineId: line.id,
          decision: form.decision,
          category: form.category || null,
          reviewConfirmed: form.reviewConfirmed,
          resolutionNote: form.resolutionNote.trim() || null,
        }
      })
      return (await apiClient.post<MedicalClaimDraftGenerationResponse>(
        `${base}/claims/${claim.id}/generation/${latest.id}/apply`, { decisions } satisfies MedicalClaimDraftGenerationApplyRequest,
      )).data
    },
    onSuccess: () => { show({ tone: 'success', message: 'Decisions applied to your draft.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not apply your decisions - see the message below for which line needs attention.') }),
  })

  const status = STATUS_COPY[claim.draftPreparationStatus]
  const canGenerate = documentCount > 0 && claim.currentVersion === 0

  return (
    <section aria-label="Generate First Draft">
      <h2 className="text-lg font-semibold text-slate-800">Generate First Draft</h2>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        <Badge tone={status.tone}>{status.label}</Badge>
      </div>
      <p className="mt-2 text-sm text-slate-500">{status.description}</p>

      {claim.currentVersion === 0 && (
        <div className="mt-4 flex flex-wrap gap-2">
          <PrimaryButton disabled={!canGenerate || generateMutation.isPending} onClick={() => generateMutation.mutate()}>
            {latest ? 'Generate Again' : 'Generate First Draft'}
          </PrimaryButton>
          <SecondaryButton disabled={prepareManuallyMutation.isPending} onClick={() => prepareManuallyMutation.mutate()}>
            Prepare Manually
          </SecondaryButton>
        </div>
      )}
      {!canGenerate && claim.currentVersion === 0 && (
        <p className="mt-2 text-xs text-slate-400">Upload at least one document above before generating a draft.</p>
      )}

      {latestQuery.isLoading && <LoadingState label="Checking generation status…" />}

      {latest && latest.status === 'COMPLETED' && (
        <div className="mt-6">
          {latest.lines.length === 0 && <EmptyState message="No expense lines could be extracted from your documents. Add lines manually below, or try Generate Again after uploading clearer evidence." />}
          <div className="space-y-3">
            {latest.lines.map((line) => {
              const form = formFor(line)
              const needsCategory = !line.categoryHint
              return (
                <article key={line.id} className="rounded-lg border border-slate-200 p-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="font-medium">{line.itemName}</h3>
                    <div className="flex flex-wrap gap-1">
                      {line.confidence != null && (
                        <Badge tone={line.confidence < 0.6 ? 'warning' : 'neutral'}>{Math.round(line.confidence * 100)}% confidence</Badge>
                      )}
                      {line.possibleDeposit && <Badge tone="warning">Possible deposit</Badge>}
                      {line.requiresReview && <Badge tone="warning">Needs review</Badge>}
                      {line.resultingBillLineId != null && <Badge tone="success">On your draft</Badge>}
                    </div>
                  </div>
                  {line.warningCodes && <p className="mt-1 text-xs text-amber-700">Flagged: {line.warningCodes.replace(/,/g, ', ')}</p>}
                  <dl className="mt-2 grid gap-2 text-xs text-slate-500 sm:grid-cols-3">
                    <div><dt>Net amount</dt><dd className="font-medium text-slate-700">₹{line.netAmount.toFixed(2)}</dd></div>
                    <div><dt>Quantity / Unit</dt><dd>{line.quantity ?? '-'} {line.unit ?? ''}</dd></div>
                    <div><dt>Source</dt><dd>{line.sourceDocumentType ?? '-'} {line.sourcePageStart != null ? `(p.${line.sourcePageStart}-${line.sourcePageEnd ?? line.sourcePageStart})` : ''}</dd></div>
                  </dl>

                  <div className="mt-3 flex flex-wrap items-end gap-3">
                    <label className="text-xs font-medium text-slate-600">Decision
                      <select className="mt-1 block rounded-md border border-slate-300 px-2 py-1 text-sm" value={form.decision}
                        onChange={(e) => updateForm(line.id, { decision: e.target.value as MedicalClaimDraftGenerationLineDecisionType })}>
                        <option value="EXCLUDE">Exclude</option>
                        <option value="ACCEPT">Accept onto my draft</option>
                        {line.resultingBillLineId != null && <option value="RECONCILE_KEEP_EXISTING">Keep existing line as-is</option>}
                        {line.resultingBillLineId != null && <option value="RECONCILE_REPLACE">Replace existing line with this value</option>}
                        {line.resultingBillLineId != null && <option value="RECONCILE_ADD_SEPARATE">Add as a separate additional line</option>}
                      </select>
                    </label>
                    {(needsCategory && (form.decision === 'ACCEPT' || form.decision === 'RECONCILE_ADD_SEPARATE')) && (
                      <label className="text-xs font-medium text-slate-600">Category *
                        <select className="mt-1 block rounded-md border border-slate-300 px-2 py-1 text-sm" value={form.category}
                          onChange={(e) => updateForm(line.id, { category: e.target.value as MedicalRateCategory })}>
                          <option value="">Select…</option>
                          {CATEGORIES.map((c) => <option key={c} value={c}>{c}</option>)}
                        </select>
                      </label>
                    )}
                    {line.requiresReview && form.decision !== 'EXCLUDE' && form.decision !== 'RECONCILE_KEEP_EXISTING' && (
                      <label className="flex items-center gap-2 text-xs font-medium text-slate-600">
                        <input type="checkbox" className="h-4 w-4 accent-brand-forest" checked={form.reviewConfirmed}
                          onChange={(e) => updateForm(line.id, { reviewConfirmed: e.target.checked })} />
                        I've verified this value
                      </label>
                    )}
                  </div>
                </article>
              )
            })}
          </div>
          {latest.lines.length > 0 && (
            <div className="mt-4">
              <PrimaryButton disabled={applyMutation.isPending} onClick={() => applyMutation.mutate()}>Apply Decisions</PrimaryButton>
            </div>
          )}
        </div>
      )}
    </section>
  )
}
