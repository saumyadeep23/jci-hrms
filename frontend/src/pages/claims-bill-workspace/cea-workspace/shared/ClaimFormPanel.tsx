import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle } from 'lucide-react'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { DatePicker } from '../../../../components/common/DatePicker'
import { Card, ErrorState, PrimaryButton } from '../../../../components/common/ui'
import type { CeaClaimType } from '../../../../types/api'
import { fetchMyCeaEligibility, fetchMyCeaProvisionalAdmissibility, submitCeaClaim, type StagedCeaDocument } from './ceaApi'
import { currentAcademicYear, formatInr } from './ceaShared'
import { DocumentStagingPanel } from './DocumentStagingPanel'

interface ClaimFormState {
  claimNo: string
  dependentId: string
  academicYear: string
  claimType: CeaClaimType
  schoolName: string
  schoolRegNo: string
  standardClass: string
  periodFrom: string
  periodTo: string
  claimedAmount: string
}

function emptyForm(initialDependentId?: number): ClaimFormState {
  const ay = currentAcademicYear()
  const startYear = Number(ay.split('-')[0])
  return {
    claimNo: '',
    dependentId: initialDependentId ? String(initialDependentId) : '',
    academicYear: ay,
    claimType: 'CEA',
    schoolName: '',
    schoolRegNo: '',
    standardClass: '',
    periodFrom: `${startYear}-04-01`,
    periodTo: `${startYear + 1}-03-31`,
    claimedAmount: '',
  }
}

/**
 * Employee Claim Form - dependent/benefit/school/period/amount, document upload, the spousal
 * double-claim declaration, and a live provisional-admissibility preview computed server-side
 * (same statutory rates as the real submission - never a client-side guess). Reused by both the ESS
 * page and the workspace's Claim Form tab.
 */
export function ClaimFormPanel({ initialDependentId, onSubmitted }: { initialDependentId?: number; onSubmitted?: () => void }) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [form, setForm] = useState<ClaimFormState>(emptyForm(initialDependentId))
  const [documents, setDocuments] = useState<StagedCeaDocument[]>([])
  const [declarationAccepted, setDeclarationAccepted] = useState(false)

  const eligibilityQuery = useQuery({
    queryKey: ['cea-my-eligibility', form.academicYear],
    queryFn: () => fetchMyCeaEligibility(form.academicYear),
  })
  const eligibleDependents = (eligibilityQuery.data ?? []).filter((i) => i.dependent.relationship === 'SON' || i.dependent.relationship === 'DAUGHTER')
  const selected = eligibleDependents.find((i) => String(i.dependent.id) === form.dependentId) ?? null

  const canPreview = selected != null && form.periodFrom !== '' && form.periodTo !== '' && Number(form.claimedAmount) > 0
  const previewQuery = useQuery({
    queryKey: ['cea-provisional-admissibility', form.dependentId, form.claimType, form.periodFrom, form.periodTo, form.claimedAmount],
    queryFn: () =>
      fetchMyCeaProvisionalAdmissibility({
        dependentId: Number(form.dependentId),
        claimType: form.claimType,
        periodFrom: form.periodFrom,
        periodTo: form.periodTo,
        claimedAmount: Number(form.claimedAmount),
      }),
    enabled: canPreview,
  })

  const submitMutation = useMutation({
    mutationFn: async () =>
      submitCeaClaim(
        {
          claimNo: form.claimNo,
          dependentId: Number(form.dependentId),
          academicYear: form.academicYear,
          claimType: form.claimType,
          schoolName: form.schoolName,
          schoolRegNo: form.schoolRegNo || null,
          standardClass: form.standardClass,
          periodFrom: form.periodFrom,
          periodTo: form.periodTo,
          claimedAmount: Number(form.claimedAmount),
          supportingDocRef: null,
          spousalDeclarationAccepted: declarationAccepted,
        },
        documents,
      ),
    onSuccess: () => {
      show({ tone: 'success', message: 'CEA claim submitted.' })
      queryClient.invalidateQueries({ queryKey: ['cea-my-eligibility'] })
      queryClient.invalidateQueries({ queryKey: ['cea-my-claims'] })
      queryClient.invalidateQueries({ queryKey: ['cea-my-dashboard'] })
      setForm(emptyForm())
      setDocuments([])
      setDeclarationAccepted(false)
      onSubmitted?.()
    },
  })

  const canSubmit =
    form.claimNo.trim() !== '' &&
    form.dependentId !== '' &&
    form.academicYear.trim() !== '' &&
    form.schoolName.trim() !== '' &&
    form.standardClass.trim() !== '' &&
    form.periodFrom !== '' &&
    form.periodTo !== '' &&
    form.periodTo >= form.periodFrom &&
    Number(form.claimedAmount) > 0 &&
    documents.length > 0 &&
    declarationAccepted &&
    selected?.dependent.ceaEligibility !== 'INELIGIBLE_OVERAGE' &&
    !submitMutation.isPending

  return (
    <Card>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">Employee Claim Form</h2>
      {eligibleDependents.length === 0 && !eligibilityQuery.isLoading && (
        <div className="mb-3 flex items-start gap-2 rounded-md border border-amber-300 bg-amber-50 p-3 text-xs text-amber-800">
          <AlertTriangle size={14} className="mt-0.5 shrink-0" />
          <span>No son/daughter dependents found in your Family Register. Add one under Profile &gt; Family &amp; Nominees first.</span>
        </div>
      )}

      <form
        className="space-y-5"
        onSubmit={(e) => {
          e.preventDefault()
          submitMutation.mutate()
        }}
      >
        <div>
          <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Child &amp; Education</h3>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Child *</label>
              <select
                value={form.dependentId}
                onChange={(e) => setForm({ ...form, dependentId: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">Select dependent...</option>
                {eligibleDependents.map((i) => (
                  <option key={i.dependent.id} value={i.dependent.id}>
                    {i.dependent.name} ({i.dependent.relationship})
                  </option>
                ))}
              </select>
              {selected?.dependent.ceaEligibility === 'INELIGIBLE_OVERAGE' && (
                <p className="mt-1 text-xs font-medium text-amber-600">Not currently CEA-eligible (age/dependent-status limit exceeded).</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Claim Type *</label>
              <select
                value={form.claimType}
                onChange={(e) => setForm({ ...form, claimType: e.target.value as CeaClaimType })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="CEA">Children Education Allowance</option>
                <option value="HOSTEL_SUBSIDY">Hostel Subsidy</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Academic Year *</label>
              <input
                value={form.academicYear}
                onChange={(e) => setForm({ ...form, academicYear: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                placeholder="2026-2027"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">School / Institution *</label>
              <input
                value={form.schoolName}
                onChange={(e) => setForm({ ...form, schoolName: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">School Reg. No. (optional)</label>
              <input
                value={form.schoolRegNo}
                onChange={(e) => setForm({ ...form, schoolRegNo: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Class *</label>
              <input
                value={form.standardClass}
                onChange={(e) => setForm({ ...form, standardClass: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                placeholder="e.g. Class V"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Period From *</label>
              <DatePicker value={form.periodFrom} onChange={(v) => setForm({ ...form, periodFrom: v })} />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Period To *</label>
              <DatePicker value={form.periodTo} onChange={(v) => setForm({ ...form, periodTo: v })} />
              {form.periodTo !== '' && form.periodTo < form.periodFrom && (
                <p className="mt-1 text-xs font-medium text-rose-600">Period To cannot be before Period From.</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Claim / Bill No. *</label>
              <input
                value={form.claimNo}
                onChange={(e) => setForm({ ...form, claimNo: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                placeholder="e.g. CEA/2026/001"
              />
            </div>
          </div>
        </div>

        <div className="border-t border-slate-100 pt-4">
          <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Amount &amp; Supporting Evidence</h3>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Claimed Amount (&#8377;) *</label>
              <input
                type="number"
                min={0.01}
                step={0.01}
                value={form.claimedAmount}
                onChange={(e) => setForm({ ...form, claimedAmount: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          </div>
          {canPreview && (
            <div className="mt-3 rounded-md border border-brand-forest/30 bg-brand-forest/5 p-3 text-xs text-slate-700">
              {previewQuery.isLoading && <span>Calculating provisional admissibility...</span>}
              {previewQuery.data && (
                <>
                  <span className="font-semibold">Provisional admissible amount: {formatInr(previewQuery.data.admissibleAmount)}</span>
                  <span className="ml-1 text-slate-500">({previewQuery.data.basis}) &middot; subject to HR verification.</span>
                </>
              )}
            </div>
          )}
        </div>

        <div className="border-t border-slate-100 pt-4">
          <DocumentStagingPanel documents={documents} onChange={setDocuments} />
        </div>

        <div className="border-t border-slate-100 pt-4">
          <label className="flex items-start gap-2 text-xs text-slate-700">
            <input type="checkbox" checked={declarationAccepted} onChange={(e) => setDeclarationAccepted(e.target.checked)} className="mt-0.5" />
            <span>
              I declare that these particulars are correct and that the same benefit has not been claimed for this child and period by my spouse. *
            </span>
          </label>
        </div>

        {submitMutation.isError && <ErrorState message={describeApiError(submitMutation.error, 'Could not submit the claim.')} />}

        <div className="flex justify-end">
          <PrimaryButton type="submit" disabled={!canSubmit}>
            Submit Claim
          </PrimaryButton>
        </div>
      </form>
    </Card>
  )
}
