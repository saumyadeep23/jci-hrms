import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { Modal } from '../../components/common/Modal'
import { PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { DocumentUploadField } from '../hr/onboarding/DocumentUploadField'
import type {
  DisabilityTypeOption,
  DocumentUploadResponse,
  EmployeeResponse,
  LanguageOption,
  PersonalParticularType,
  PersonalParticularsChangeRequestCreateRequest,
  ReligionOption,
  SocialProfileResponse,
} from '../../types/api'

const PARTICULAR_LABELS: Record<PersonalParticularType, string> = {
  EWS: 'Economically Weaker Section (EWS)',
  EX_SERVICEMEN: 'Ex-Servicemen',
  DISABILITY_PARTICULARS: 'Disability Particulars',
  RELIGION: 'Religion',
  MOTHER_LANGUAGE: 'Mother Language',
}

/**
 * RESTRICTED_CHANGE_REQUEST/CHANGE_REQUEST submission for EWS /
 * Ex-Servicemen / Disability Particulars / Religion / Mother Language (PIMS
 * Personal Particulars Phase 2 + Integrated Phase 2 continuation, V128).
 * Same "describe the issue + optional/required evidence, HR adjudicates
 * separately" shape as RaiseDisputeModal - this form never changes the
 * employee's authoritative record itself; it only ever sends a request to
 * POST /api/v1/ess/personal-particulars/change-requests for HR review.
 *
 * <p>Religion/Mother Language read their CURRENT value from `currentEmployee`
 * (EmployeeResponse) rather than `current` (SocialProfileResponse, used by
 * the other three types) - two different backend tables, same request
 * engine (Spec Section 7's "one common request envelope").
 */
export function PersonalParticularsChangeRequestModal({
  particularType,
  current,
  currentEmployee,
  onClose,
}: {
  particularType: PersonalParticularType
  current: SocialProfileResponse | null
  currentEmployee: EmployeeResponse | null
  onClose: () => void
}) {
  const queryClient = useQueryClient()
  const [requestedEws, setRequestedEws] = useState(current?.isEws ?? false)
  const [requestedExServiceman, setRequestedExServiceman] = useState(current?.isExServiceman ?? false)
  const [requestedIsPwbd, setRequestedIsPwbd] = useState(current?.isPwbd ?? false)
  const [requestedDisabilityTypeId, setRequestedDisabilityTypeId] = useState<number | null>(current?.disabilityTypeId ?? null)
  const [requestedDisabilityPercentage, setRequestedDisabilityPercentage] = useState(
    current?.disabilityPercentage != null ? String(current.disabilityPercentage) : '',
  )
  const [requestedReligionId, setRequestedReligionId] = useState<number | null>(currentEmployee?.religionId ?? null)
  const [requestedMotherLanguageId, setRequestedMotherLanguageId] = useState<number | null>(currentEmployee?.motherLanguageId ?? null)
  const [reason, setReason] = useState('')
  const [attachment, setAttachment] = useState<DocumentUploadResponse | null>(null)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  const disabilityTypesQuery = useQuery({
    queryKey: ['master', 'disability-types'],
    queryFn: async () => (await apiClient.get<DisabilityTypeOption[]>('/v1/master/disability-types')).data,
    enabled: particularType === 'DISABILITY_PARTICULARS',
  })
  const religionsQuery = useQuery({
    queryKey: ['master', 'religions'],
    queryFn: async () => (await apiClient.get<ReligionOption[]>('/v1/master/religions')).data,
    enabled: particularType === 'RELIGION',
  })
  const languagesQuery = useQuery({
    queryKey: ['master', 'languages'],
    queryFn: async () => (await apiClient.get<LanguageOption[]>('/v1/master/languages')).data,
    enabled: particularType === 'MOTHER_LANGUAGE',
  })

  // Preview only (Spec Section 76) - the backend's own derivation on approval is authoritative, this
  // never gets sent to the server (PersonalParticularsChangeRequestCreateRequest has no such field).
  const previewedMinority = religionsQuery.data?.find((r) => r.id === requestedReligionId)?.minorityClassification ?? null

  const raiseMutation = useMutation({
    mutationFn: async () => {
      const payload: PersonalParticularsChangeRequestCreateRequest = {
        particularType,
        requestedEws: particularType === 'EWS' ? requestedEws : null,
        requestedExServiceman: particularType === 'EX_SERVICEMEN' ? requestedExServiceman : null,
        requestedIsPwbd: particularType === 'DISABILITY_PARTICULARS' ? requestedIsPwbd : null,
        requestedDisabilityTypeId: particularType === 'DISABILITY_PARTICULARS' && requestedIsPwbd ? requestedDisabilityTypeId : null,
        requestedDisabilityPercentage:
          particularType === 'DISABILITY_PARTICULARS' && requestedIsPwbd && requestedDisabilityPercentage !== ''
            ? Number(requestedDisabilityPercentage)
            : null,
        requestedReligionId: particularType === 'RELIGION' ? requestedReligionId : null,
        requestedMotherLanguageId: particularType === 'MOTHER_LANGUAGE' ? requestedMotherLanguageId : null,
        reason: reason.trim(),
        attachmentS3Key: attachment?.fileS3Key ?? null,
        attachmentOriginalFilename: attachment?.originalFileName ?? null,
      }
      return (await apiClient.post('/v1/ess/personal-particulars/change-requests', payload)).data
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['my-personal-particulars-change-requests'] })
      onClose()
    },
    onError: (error) => setErrorMessage(describeApiError(error, 'Could not submit this change request. Please try again.')),
  })

  const evidenceRequired = particularType === 'DISABILITY_PARTICULARS'
  const canSubmit =
    reason.trim().length > 0 &&
    (!evidenceRequired || attachment != null) &&
    (particularType !== 'DISABILITY_PARTICULARS' || !requestedIsPwbd || requestedDisabilityTypeId != null) &&
    (particularType !== 'RELIGION' || requestedReligionId != null) &&
    (particularType !== 'MOTHER_LANGUAGE' || requestedMotherLanguageId != null)

  const currentValue = (() => {
    if (particularType === 'EWS') return current?.isEws ? 'Yes' : 'No'
    if (particularType === 'EX_SERVICEMEN') return current?.isExServiceman ? 'Yes' : 'No'
    if (particularType === 'DISABILITY_PARTICULARS') {
      if (!current?.isPwbd) return 'No'
      return `Yes${current.disabilityTypeLabel ? ` — ${current.disabilityTypeLabel}` : ''}${current.disabilityPercentage != null ? ` (${current.disabilityPercentage}%)` : ''}`
    }
    if (particularType === 'RELIGION') return currentEmployee?.religionLabel ?? 'Not recorded'
    return currentEmployee?.motherLanguageLabel ?? 'Not recorded'
  })()

  return (
    <Modal title={`Request Correction - ${PARTICULAR_LABELS[particularType]}`} onClose={onClose}>
      <div className="mb-4 rounded-md bg-slate-50 p-3 text-xs text-slate-600">
        Submitting this request never changes your record directly - it only sends the requested correction to HR
        for review. Your current record stays exactly as it is until HR approves the request.
      </div>
      <div className="mb-4 rounded-md border border-slate-200 bg-white p-3 text-sm">
        <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Current recorded value</p>
        <p className="mt-1 font-medium text-slate-800">{currentValue}</p>
      </div>

      <div className="space-y-4">
        {particularType === 'EWS' && (
          <label className="flex items-center gap-2 text-sm text-slate-700">
            <input type="checkbox" checked={requestedEws} onChange={(e) => setRequestedEws(e.target.checked)} />
            Economically Weaker Section (EWS) should be marked {requestedEws ? 'Yes' : 'No'}
          </label>
        )}
        {particularType === 'EX_SERVICEMEN' && (
          <label className="flex items-center gap-2 text-sm text-slate-700">
            <input type="checkbox" checked={requestedExServiceman} onChange={(e) => setRequestedExServiceman(e.target.checked)} />
            Ex-Serviceman should be marked {requestedExServiceman ? 'Yes' : 'No'}
          </label>
        )}
        {particularType === 'DISABILITY_PARTICULARS' && (
          <>
            <label className="flex items-center gap-2 text-sm text-slate-700">
              <input
                type="checkbox"
                checked={requestedIsPwbd}
                onChange={(e) => {
                  setRequestedIsPwbd(e.target.checked)
                  if (!e.target.checked) {
                    setRequestedDisabilityTypeId(null)
                    setRequestedDisabilityPercentage('')
                  }
                }}
              />
              Person with Benchmark Disability (PwBD)
            </label>
            {requestedIsPwbd && (
              <>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Disability Type</label>
                  <select
                    value={requestedDisabilityTypeId ?? ''}
                    onChange={(e) => setRequestedDisabilityTypeId(e.target.value ? Number(e.target.value) : null)}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">Select...</option>
                    {disabilityTypesQuery.data?.map((option) => (
                      <option key={option.id} value={option.id}>
                        {option.label}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Certified Disability Percentage</label>
                  <input
                    type="number"
                    min="0"
                    max="100"
                    value={requestedDisabilityPercentage}
                    onChange={(e) => setRequestedDisabilityPercentage(e.target.value)}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </>
            )}
          </>
        )}
        {particularType === 'RELIGION' && (
          <>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Religion</label>
              <select
                value={requestedReligionId ?? ''}
                onChange={(e) => setRequestedReligionId(e.target.value ? Number(e.target.value) : null)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">Select...</option>
                {religionsQuery.data?.map((option) => (
                  <option key={option.id} value={option.id}>
                    {option.label}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">National Minority Classification</label>
              <input
                readOnly
                value={previewedMinority ? previewedMinority.replaceAll('_', ' ') : ''}
                className="w-full rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-500"
              />
              <p className="mt-1 text-xs text-slate-400">Derived from Religion - not independently editable. The server recalculates this on approval.</p>
            </div>
          </>
        )}
        {particularType === 'MOTHER_LANGUAGE' && (
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Mother Language</label>
            <select
              value={requestedMotherLanguageId ?? ''}
              onChange={(e) => setRequestedMotherLanguageId(e.target.value ? Number(e.target.value) : null)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">Select...</option>
              {languagesQuery.data?.map((option) => (
                <option key={option.id} value={option.id}>
                  {option.label}
                </option>
              ))}
            </select>
          </div>
        )}

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason for this request</label>
          <textarea
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            rows={4}
            maxLength={4000}
            placeholder="Explain why this correction is needed..."
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
          />
        </div>

        <DocumentUploadField
          label={evidenceRequired ? 'Supporting document (required - e.g. UDID card / medical board certificate)' : 'Supporting document (optional)'}
          category="PERSONAL_PARTICULARS_CHANGE_REQUEST_ATTACHMENT"
          maxSizeLabel="5 MB"
          acceptHint=".pdf,.jpg,.jpeg,.png"
          currentFileName={attachment?.originalFileName}
          onUploaded={setAttachment}
        />

        {errorMessage && <p className="text-xs text-red-600">{errorMessage}</p>}

        <div className="flex justify-end gap-2 pt-2">
          <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
          <PrimaryButton onClick={() => raiseMutation.mutate()} disabled={!canSubmit || raiseMutation.isPending}>
            {raiseMutation.isPending ? 'Submitting...' : 'Submit Request'}
          </PrimaryButton>
        </div>
      </div>
    </Modal>
  )
}
