import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useDebouncedValue } from '../../lib/useDebouncedValue'
import { DateField } from '../common/DateField'
import { Badge, Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import { LeavePolicyFields, LeavePolicyInfo } from './LeavePolicyFields'
import { buildCategoryDetails, friendlyReason, isNonDebit, missingRequired, splitReason } from '../../lib/leavePolicy'
import { describeApiError } from '../../lib/apiError'
import type {
  LeavePolicyCategory,
  LeaveApplicationPreviewRequest,
  LeaveApplicationPreviewResponse,
  LeaveApplicationRequest,
  LeaveApplicationResponse,
  LeaveBalanceResponse,
  LeaveEntitlementBalanceResponse,
  LeaveSession,
  LeaveTypeResponse,
  Page,
} from '../../types/api'

const EL_CODE = 'EL'
const COMMUTED_LEAVE_CODE = 'COMMUTED'

const COMMUTED_LEAVE_CATEGORIES = [
  { value: 'MEDICAL', label: 'Medical' },
  { value: 'STUDY_PUBLIC_INTEREST', label: 'Study in public interest' },
  { value: 'MATERNITY_ADOPTION_CONTINUATION', label: 'Continuation of maternity/adoption leave' },
] as const

type CommutedLeaveCategory = (typeof COMMUTED_LEAVE_CATEGORIES)[number]['value']

const HALF_DAY_SESSIONS: { value: LeaveSession; label: string }[] = [
  { value: 'FULL_DAY', label: 'Full Day' },
  { value: 'FIRST_HALF', label: '1st Half' },
  { value: 'SECOND_HALF', label: '2nd Half' },
]

/** Medical attachment threshold for HPL and Medical Commuted Leave. */
const MEDICAL_ATTACHMENT_THRESHOLD_DAYS = 3

function leaveSaveError(error: unknown): string {
  const message = describeApiError(error, 'Could not save the leave application.')
  const parsed = splitReason(message)
  const code = parsed.code ?? (/^[A-Z][A-Z0-9_]+$/.test(message) ? message : null)
  return friendlyReason(code, parsed.text || message)
}

function attachmentRequiredFor(leaveType: LeaveTypeResponse | undefined, debitableDays: number | null, commutedCategory: CommutedLeaveCategory): boolean {
  if (!leaveType) return false
  if (leaveType.code === COMMUTED_LEAVE_CODE) return commutedCategory === 'MEDICAL' && (debitableDays ?? 0) > MEDICAL_ATTACHMENT_THRESHOLD_DAYS
  if (leaveType.code === 'HPL') {
    return (debitableDays ?? 0) > MEDICAL_ATTACHMENT_THRESHOLD_DAYS
  }
  return false
}

/**
 * Save Draft / Submit Application lifecycle (SRS v6.1 item 5), shared by
 * both the "New Leave Application" card (mode="create") and the "Look Up
 * Application" panel's DRAFT-edit view (mode="edit") in LeavePage.tsx.
 *
 * - Save Draft never touches the balance-reservation path (create()/update()
 *   are documented on the backend as having no balance impact).
 * - Submit Application is balance-gated (SRS item 4): it reserves balance
 *   server-side (POST .../submit), so it's disabled client-side whenever
 *   the previewed debitableDays exceeds the selected leave type's current
 *   balance, mirroring the backend's own check (which now returns 422 via
 *   InsufficientLeaveBalanceException if this client-side gate is ever
 *   bypassed).
 */
export function LeaveApplicationForm({
  employeeId,
  mode,
  application,
  onSaved,
}: {
  employeeId: number
  mode: 'create' | 'edit'
  /** Required for mode="edit" - the caller guarantees application.status === 'DRAFT'. */
  application?: LeaveApplicationResponse
  onSaved: (application: LeaveApplicationResponse) => void
}) {
  const queryClient = useQueryClient()

  const leaveTypesQuery = useQuery({
    queryKey: ['leave-types'],
    queryFn: async () => (await apiClient.get<Page<LeaveTypeResponse>>('/leave-types', { params: { size: 50 } })).data.content,
  })
  // Eligibility is decided by the backend from PIMS facts (gender, employment category, service, age); the browser only displays it.
  const policyQuery = useQuery({
    queryKey: ['leave-policy-eligibility'],
    queryFn: async () => (await apiClient.get<LeavePolicyCategory[]>('/leave-applications/policy/eligibility')).data,
  })
  const categoryByTypeId = new Map((policyQuery.data ?? []).map((c) => [c.leaveTypeId, c]))
  const activeLeaveTypes = (leaveTypesQuery.data?.filter((lt) => lt.active) ?? []).filter((lt) => categoryByTypeId.get(lt.id)?.applicable !== false)

  const [leaveTypeId, setLeaveTypeId] = useState(application ? String(application.leaveTypeId) : '')
  const [startDate, setStartDate] = useState(application?.startDate ?? '')
  const [endDate, setEndDate] = useState(application?.endDate ?? '')
  const [leaveSession, setLeaveSession] = useState<LeaveSession>(application?.leaveSession ?? 'FULL_DAY')
  const [reason, setReason] = useState(application?.reason ?? '')
  const [attachment, setAttachment] = useState<File | null>(null)
  const [outstationIntent, setOutstationIntent] = useState(application?.outstationIntent ?? false)
  const [outstationDepartureAt, setOutstationDepartureAt] = useState(application?.outstationDepartureAt?.slice(0, 16) ?? '')
  const [outstationReturnAt, setOutstationReturnAt] = useState(application?.outstationReturnAt?.slice(0, 16) ?? '')
  const [outstationAddress, setOutstationAddress] = useState(application?.outstationAddress ?? '')
  const [outstationContact, setOutstationContact] = useState(application?.outstationContact ?? '')
  const [commutedCategory, setCommutedCategory] = useState<CommutedLeaveCategory>(
    (application?.commutedCategory as CommutedLeaveCategory | null | undefined) ?? 'MEDICAL',
  )
  const [categoryValues, setCategoryValues] = useState<Record<string, unknown>>((application?.categoryDetails as Record<string, unknown> | null | undefined) ?? {})

  const selectedLeaveType = activeLeaveTypes.find((lt) => String(lt.id) === leaveTypeId)
  const category = selectedLeaveType ? categoryByTypeId.get(selectedLeaveType.id) : undefined
  const categoryFields = category?.fields ?? []
  const categoryDetails = buildCategoryDetails(categoryFields, categoryValues)
  const missingFields = missingRequired(categoryFields, categoryValues)
  const nonDebit = isNonDebit(category)
  const isCl = selectedLeaveType?.code === 'CL'
  const isEl = selectedLeaveType?.code === EL_CODE
  const isCommutedLeave = selectedLeaveType?.code === COMMUTED_LEAVE_CODE
  const effectiveLeaveSession: LeaveSession = isCl ? leaveSession : 'FULL_DAY'
  const effectiveEndDate = effectiveLeaveSession === 'FULL_DAY' ? endDate : startDate

  const balanceYear = startDate ? new Date(startDate).getFullYear() : new Date().getFullYear()
  const balancesQuery = useQuery({
    queryKey: ['leave-balances-mine', balanceYear],
    queryFn: async () => (await apiClient.get<LeaveBalanceResponse[]>('/leave-balances/mine', { params: { year: balanceYear } })).data,
  })
  const selectedBalance = balancesQuery.data?.find((b) => String(b.leaveTypeId) === leaveTypeId)
  const historicalElQuery = useQuery({
    queryKey: ['leave-entitlement-balance-mine', balanceYear],
    queryFn: async () => (await apiClient.get<LeaveEntitlementBalanceResponse[]>(
      '/v1/leave-entitlement-balance/mine', { params: { year: balanceYear } },
    )).data,
    enabled: isEl && balancesQuery.isSuccess && !selectedBalance,
  })
  const historicalEl = historicalElQuery.data?.find((b) => String(b.leaveTypeId) === leaveTypeId)

  // Historical split columns are audit data; only an activated statutory pool
  // provides authoritative EL availability (including available buffer days).
  const elUnified = isEl && selectedBalance?.authorityState === 'UNIFIED_ACTIVE'
  const balanceLoading = balancesQuery.isLoading || (isEl && !selectedBalance && historicalElQuery.isLoading)
  const effectiveAvailableDays = isEl
    ? elUnified ? selectedBalance.unifiedAvailableDays ?? selectedBalance.availableDays : undefined
    : selectedBalance?.availableDays
  const elBalanceReady = !isEl || (elUnified && !balancesQuery.isFetching && !balancesQuery.isError
    && effectiveAvailableDays !== undefined && Number.isFinite(effectiveAvailableDays))

  const detailsKey = JSON.stringify(categoryDetails)
  const debounced = useDebouncedValue({ leaveTypeId, startDate, endDate: effectiveEndDate, leaveSession: effectiveLeaveSession, detailsKey }, 400)
  const previewReady = Boolean(debounced.leaveTypeId && debounced.startDate && debounced.endDate)
  const isStale =
    debounced.leaveTypeId !== leaveTypeId ||
    debounced.startDate !== startDate ||
    debounced.endDate !== effectiveEndDate ||
    debounced.leaveSession !== effectiveLeaveSession ||
    debounced.detailsKey !== detailsKey

  const previewQuery = useQuery({
    queryKey: ['leave-application-preview', employeeId, debounced.leaveTypeId, debounced.startDate, debounced.endDate, debounced.leaveSession, debounced.detailsKey],
    queryFn: async () => {
      const payload: LeaveApplicationPreviewRequest = {
        employeeId,
        leaveTypeId: Number(debounced.leaveTypeId),
        startDate: debounced.startDate,
        endDate: debounced.endDate,
        leaveSession: debounced.leaveSession,
        categoryDetails: JSON.parse(debounced.detailsKey) as Record<string, unknown> | null,
      }
      return (await apiClient.post<LeaveApplicationPreviewResponse>('/leave-applications/preview', payload)).data
    },
    enabled: previewReady,
  })

  const debitableDays = previewQuery.data?.debitableDays ?? null
  const attachmentRequired = attachmentRequiredFor(selectedLeaveType, debitableDays, commutedCategory)
  const medicalCertificatePresent = Boolean(application?.medicalDocumentId || attachment)
  const previewValid = previewReady && !previewQuery.isFetching && !isStale && previewQuery.data?.valid === true
  const overBalance =
    !nonDebit && previewValid && debitableDays !== null && effectiveAvailableDays !== undefined && debitableDays > effectiveAvailableDays

  function buildPayload(): LeaveApplicationRequest {
    return {
      employeeId,
      leaveTypeId: Number(leaveTypeId),
      startDate,
      endDate: effectiveEndDate,
      // The server-confirmed figure from the preview - guaranteed to pass re-validation.
      totalDays: previewQuery.data!.debitableDays!,
      reason,
      leaveSession: effectiveLeaveSession,
      outstationIntent,
      outstationDepartureAt: outstationIntent && outstationDepartureAt ? new Date(outstationDepartureAt).toISOString() : null,
      outstationReturnAt: outstationIntent && outstationReturnAt ? new Date(outstationReturnAt).toISOString() : null,
      outstationAddress: outstationIntent ? outstationAddress : null,
      outstationContact: outstationIntent ? outstationContact : null,
      commutedCategory: isCommutedLeave ? commutedCategory : null,
      categoryDetails,
    }
  }

  function resetForm() {
    setLeaveTypeId('')
    setStartDate('')
    setEndDate('')
    setLeaveSession('FULL_DAY')
    setReason('')
    setAttachment(null)
    setOutstationIntent(false)
    setOutstationDepartureAt('')
    setOutstationReturnAt('')
    setOutstationAddress('')
    setOutstationContact('')
    setCommutedCategory('MEDICAL')
    setCategoryValues({})
  }

  function afterSave(saved: LeaveApplicationResponse) {
    queryClient.invalidateQueries({ queryKey: ['leave-balances-mine'] })
    if (mode === 'create') resetForm()
    onSaved(saved)
  }

  const saveDraftMutation = useMutation({
    mutationFn: async () => {
      const payload = buildPayload()
      if (mode === 'edit' && application) {
        return (await apiClient.put<LeaveApplicationResponse>(`/leave-applications/${application.id}`, payload)).data
      }
      return (await apiClient.post<LeaveApplicationResponse>('/leave-applications', payload)).data
    },
    onSuccess: afterSave,
  })

  const submitMutation = useMutation({
    mutationFn: async () => {
      const payload = buildPayload()
      const id =
        mode === 'edit' && application
          ? (await apiClient.put<LeaveApplicationResponse>(`/leave-applications/${application.id}`, payload)).data.id
          : (await apiClient.post<LeaveApplicationResponse>('/leave-applications', payload)).data.id
      if (attachmentRequired && attachment) {
        const form = new FormData()
        form.append('file', attachment)
        await apiClient.post(`/leave-applications/${id}/medical-certificate`, form, { headers: { 'Content-Type': 'multipart/form-data' } })
      }
      return (await apiClient.post<LeaveApplicationResponse>(`/leave-applications/${id}/submit`)).data
    },
    onSuccess: afterSave,
  })

  const cancelMutation = useMutation({
    mutationFn: async () => (await apiClient.post<LeaveApplicationResponse>(`/leave-applications/${application!.id}/cancel`)).data,
    onSuccess: afterSave,
  })

  const outstationComplete = !outstationIntent || Boolean(
    outstationDepartureAt && outstationReturnAt && outstationAddress.trim() && outstationContact.trim(),
  )
  const canSave = previewReady && !isStale && !previewQuery.isFetching && previewQuery.data?.valid === true && reason.trim().length > 0 && outstationComplete && missingFields.length === 0
  const canSubmit = canSave && elBalanceReady && !overBalance && !submitMutation.isPending && category?.authorityConfirmed !== false && (!attachmentRequired || medicalCertificatePresent)

  return (
    <Card>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">
        {mode === 'edit' ? `Edit Draft Application #${application?.id}` : 'New Leave Application'}
      </h2>
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault()
          saveDraftMutation.mutate()
        }}
      >
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Leave Type</label>
          <select
            required
            value={leaveTypeId}
            onChange={(e) => {
              const nextLeaveTypeId = e.target.value
              const nextLeaveType = activeLeaveTypes.find((lt) => String(lt.id) === nextLeaveTypeId)
              setLeaveTypeId(nextLeaveTypeId)
              setCategoryValues({})
              if (nextLeaveType?.code === COMMUTED_LEAVE_CODE) setCommutedCategory('MEDICAL')
            }}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">Select leave type...</option>
            {activeLeaveTypes
              // LWP is system-generated. RH must use its dedicated calendar-backed path so
              // a generic date request cannot bypass the notified-holiday and annual-cap rules.
              .filter((lt) => lt.code !== 'LWP' && lt.code !== 'RH')
              .map((lt) => (
                <option key={lt.id} value={lt.id}>
                  {lt.code} - {lt.name}
                </option>
              ))}
          </select>
          {leaveTypeId && (
            <div className="mt-1.5">
              {balanceLoading ? (
                <span className="text-xs text-slate-400">Checking balance...</span>
              ) : isEl ? (
                balancesQuery.isError || (!selectedBalance && historicalElQuery.isError) ? (
                  <Badge tone="danger">Could not check EL balance. Please try again.</Badge>
                ) : elBalanceReady ? (
                  <Badge tone={effectiveAvailableDays! > 0 ? 'success' : 'danger'}>
                    Current Balance: {effectiveAvailableDays} Days
                  </Badge>
                ) : (
                  <Badge tone="neutral">
                    {selectedBalance?.authorityState === 'VERIFIED'
                      ? 'EL balance verified; awaiting HR activation.'
                      : historicalEl
                        ? `Recorded EL Balance: ${historicalEl.availableBalance} Days. Awaiting HR reconciliation and activation before submission.`
                      : selectedBalance
                        ? 'EL account awaiting HR reconciliation and activation.'
                        : `No authoritative EL balance on record for ${balanceYear}. Please contact HR.`}
                  </Badge>
                )
              ) : nonDebit ? (
                <Badge tone="neutral">Special leave - no balance is debited</Badge>
              ) : !isEl && selectedBalance ? (
                <Badge tone={selectedBalance.availableDays > 0 ? 'success' : 'danger'}>
                  Current Balance: {selectedBalance.availableDays} Days
                </Badge>
              ) : category?.entitlement ? (
                <Badge tone="neutral">Entitlement: {category.entitlement}</Badge>
              ) : (
                <Badge tone="neutral">No balance on record for {balanceYear}</Badge>
              )}
            </div>
          )}
          {category && <div className="mt-2"><LeavePolicyInfo category={category} /></div>}
        </div>

        {isCommutedLeave && (
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600" htmlFor="commuted-category">
              Commuted Leave category <span className="text-red-600">*</span>
            </label>
            <select
              id="commuted-category"
              value={commutedCategory}
              onChange={(e) => setCommutedCategory(e.target.value as CommutedLeaveCategory)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              {COMMUTED_LEAVE_CATEGORIES.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </div>
        )}

        {category && categoryFields.length > 0 && (
          <LeavePolicyFields fields={categoryFields} values={categoryValues} employeeId={employeeId} onChange={(k, v) => setCategoryValues((prev) => ({ ...prev, [k]: v }))} />
        )}

        {isCl && (
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Session</label>
            <div className="flex gap-2">
              {HALF_DAY_SESSIONS.map((session) => (
                <button
                  key={session.value}
                  type="button"
                  onClick={() => setLeaveSession(session.value)}
                  className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
                    leaveSession === session.value ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'
                  }`}
                >
                  {session.label}
                </button>
              ))}
            </div>
          </div>
        )}

        <div className="grid grid-cols-2 gap-3">
          <DateField
            label="From Date"
            required
            value={startDate}
            onChange={(value) => {
              setStartDate(value)
              if (isCl) setEndDate(value) // a half-day CL is always a single day
            }}
          />
          <DateField
            label="To Date"
            required
            value={effectiveEndDate}
            disabled={effectiveLeaveSession !== 'FULL_DAY'}
            onChange={setEndDate}
          />
        </div>

        {previewReady && (
          <div className="rounded-md bg-slate-50 p-3 text-sm">
            {previewQuery.isFetching || isStale ? (
              <p className="text-xs text-slate-400">Checking CCS rules...</p>
            ) : previewQuery.data ? (
              <div className="flex items-center justify-between">
                <span className="text-slate-500">
                  Total Calendar Days: <span className="font-medium text-slate-700">{previewQuery.data.calendarDays}</span>
                </span>
                <span className="text-slate-500">
                  {nonDebit ? 'Days of leave' : 'Total Debitable Days'}: <span className="font-medium text-slate-700">{previewQuery.data.debitableDays ?? '—'}</span>
                </span>
              </div>
            ) : null}
          </div>
        )}

        {previewReady && !previewQuery.isFetching && !isStale && previewQuery.data?.valid === false && (
          <ErrorState message={friendlyReason(previewQuery.data.reasonCode ?? splitReason(previewQuery.data.message).code, splitReason(previewQuery.data.message).text || 'This application violates a leave rule.')} />
        )}

        {previewValid && previewQuery.data?.facts && Object.keys(previewQuery.data.facts).length > 0 && (
          <div className="rounded-md bg-slate-50 px-3 py-2 text-xs text-slate-600" data-testid="policy-facts">
            {Object.entries(previewQuery.data.facts).map(([k, v]) => <span key={k} className="mr-3 inline-block">{k.replace(/([A-Z])/g, ' $1').toLowerCase()}: <b>{String(v)}</b></span>)}
          </div>
        )}

        {previewValid && (previewQuery.data?.warnings ?? []).map((w) => (
          <div key={w} className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">{w}</div>
        ))}

        {overBalance && effectiveAvailableDays !== undefined && debitableDays !== null && (
          <div className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-xs font-medium text-red-700">
            Insufficient leave balance: Available {effectiveAvailableDays} days, Requested {debitableDays} days
          </div>
        )}

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason</label>
          <textarea
            required
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            rows={2}
          />
        </div>

        <div className="rounded-md border border-slate-200 p-3">
          <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
            <input type="checkbox" checked={outstationIntent} onChange={(event) => setOutstationIntent(event.target.checked)} />
            I intend to leave headquarters / station during this leave
          </label>
          {outstationIntent && (
            <div className="mt-3 grid gap-3 sm:grid-cols-2">
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Departure date and time</label>
                <input required type="datetime-local" value={outstationDepartureAt} onChange={(event) => setOutstationDepartureAt(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Return date and time</label>
                <input required type="datetime-local" value={outstationReturnAt} onChange={(event) => setOutstationReturnAt(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Outstation address</label>
                <input required value={outstationAddress} onChange={(event) => setOutstationAddress(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Contact details</label>
                <input required value={outstationContact} onChange={(event) => setOutstationContact(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
              </div>
              <p className="text-xs text-slate-500 sm:col-span-2">When this leave is sanctioned, Station Leave permission is deemed granted. It does not debit a separate balance.</p>
            </div>
          )}
        </div>

        {selectedLeaveType?.code === 'PATERNITY' && (
          <p className="text-xs text-slate-600">
            The child’s birth certificate is the only supporting document required. Save the draft and upload the certificate under Leave policy before sanction.
          </p>
        )}
        {selectedLeaveType?.code === 'MATERNITY' && (
          <p className="text-xs text-slate-600">
            Save the draft to upload supporting documents under Leave policy.
          </p>
        )}
        {!isEl && selectedLeaveType?.code !== 'PATERNITY' && selectedLeaveType?.code !== 'MATERNITY' && <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">
            Supporting Attachment {attachmentRequired && <span className="text-red-600">*</span>}
          </label>
          <input
            type="file"
            onChange={(e) => setAttachment(e.target.files?.[0] ?? null)}
            className="w-full rounded-md border border-slate-300 px-3 py-1.5 text-xs file:mr-2 file:rounded file:border-0 file:bg-slate-100 file:px-2 file:py-1 file:text-xs"
          />
          <p className="mt-1 text-[11px] text-slate-400">
            {attachment && `Selected: ${attachment.name} · `}
            {category && category.documents.length > 0
              ? 'This leave has policy-prescribed documents: save the draft, then upload each one under "Leave policy" below the application.'
              : attachmentRequired
                ? 'Required before submission. The selected file is uploaded securely with the application.'
                : 'Optional.'}
          </p>
        </div>}

        <div className="flex flex-wrap gap-2">
          <SecondaryButton type="submit" disabled={!canSave || saveDraftMutation.isPending} className="flex-1 justify-center">
            Save Draft
          </SecondaryButton>
          <PrimaryButton disabled={!canSubmit} onClick={() => submitMutation.mutate()} className="flex-1 justify-center">
            Submit Application
          </PrimaryButton>
          {mode === 'edit' && (
            <SecondaryButton type="button" onClick={() => cancelMutation.mutate()} disabled={cancelMutation.isPending}>
              Discard draft
            </SecondaryButton>
          )}
        </div>
        {(saveDraftMutation.isError || submitMutation.isError) && (
          <ErrorState message={leaveSaveError(saveDraftMutation.error ?? submitMutation.error)} />
        )}
      </form>
    </Card>
  )
}
