import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { ACCOUNTING_LABELS, EVIDENCE_LABELS, PAY_LABELS, PHASE_LABELS, humanise, splitReason, friendlyReason } from '../../lib/leavePolicy'
import { Badge, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import type { LeaveApplicationResponse, LeaveEvidenceItem, LeaveEvidenceView } from '../../types/api'

const TONE = { PENDING: 'warning', VERIFIED: 'success', REJECTED: 'danger' } as const

/**
 * Policy view of one leave application: the accounting and pay consequence the leave policy assigns, the supporting documents it requires (upload / verify),
 * the Personnel clearance and the return-to-duty record. mode="self" is the applicant (upload, resume); mode="reviewer" is HR / the authority (verify, clear).
 * Every action is enforced by the backend; the buttons shown here only follow the caller's permissions.
 */
export function LeavePolicyPanel({ application, mode }: { application: LeaveApplicationResponse; mode: 'self' | 'reviewer' }) {
  // Applications created before the policy layer carry no accounting consequence: nothing to show (and no hooks / requests are made).
  if (!application.accountingMode) return null
  return <PolicyPanelBody application={application} mode={mode} />
}

function PolicyPanelBody({ application, mode }: { application: LeaveApplicationResponse; mode: 'self' | 'reviewer' }) {
  const queryClient = useQueryClient()
  const { hasPermission } = useAuth()
  const key = ['leave-evidence', application.id]
  const evidence = useQuery({ queryKey: key, queryFn: async () => (await apiClient.get<LeaveEvidenceView>(`/leave-applications/${application.id}/evidence`)).data })
  const refresh = () => { queryClient.invalidateQueries({ queryKey: key }); queryClient.invalidateQueries({ queryKey: ['leave-application', application.id] }) }

  const [files, setFiles] = useState<Record<string, File | null>>({})
  const [remarks, setRemarks] = useState('')
  const [clearanceRemarks, setClearanceRemarks] = useState('')
  const [resumptionDate, setResumptionDate] = useState('')

  const upload = useMutation({
    mutationFn: async ({ evidenceType, file }: { evidenceType: string; file: File }) => {
      const form = new FormData()
      form.append('evidenceType', evidenceType)
      form.append('file', file)
      return (await apiClient.post(`/leave-applications/${application.id}/evidence/upload`, form, { headers: { 'Content-Type': 'multipart/form-data' } })).data
    },
    onSuccess: refresh,
  })
  const verify = useMutation({
    mutationFn: async ({ item, approved }: { item: LeaveEvidenceItem; approved: boolean }) =>
      (await apiClient.post(`/leave-applications/${application.id}/evidence/${item.id}/verification`, { approved, remarks: remarks.trim() || null })).data,
    onSuccess: () => { setRemarks(''); refresh() },
  })
  const clear = useMutation({
    mutationFn: async () => (await apiClient.post(`/leave-applications/${application.id}/personnel-clearance`, { remarks: clearanceRemarks })).data,
    onSuccess: () => { setClearanceRemarks(''); refresh() },
  })
  const resume = useMutation({
    mutationFn: async () => (await apiClient.post(`/leave-applications/${application.id}/resumption`, { actualResumptionDate: resumptionDate })).data,
    onSuccess: refresh,
  })

  const status = application.status
  const canVerify = mode === 'reviewer' && (hasPermission('LEAVE_EVIDENCE_VERIFY') || hasPermission('LEAVE_APPROVE'))
  const canClear = mode === 'reviewer' && hasPermission('LEAVE_PERSONNEL_CLEARANCE') && application.personnelClearanceRequired && !application.personnelCleared && status === 'PENDING_APPROVAL'
  const requirements = evidence.data?.requirements ?? []
  const attached = evidence.data?.attached ?? []
  const needsResumption = requirements.some((r) => r.requiredAt === 'RESUMPTION')
  const uploadOpen = mode === 'self' && (status === 'DRAFT' || status === 'PENDING_APPROVAL')

  return (
    <section className="space-y-3 rounded-md border border-slate-200 p-3 text-sm" data-testid="leave-policy-panel" aria-label="Leave policy consequences and documents">
      <h3 className="text-sm font-semibold text-slate-700">Leave policy</h3>
      <div className="flex flex-wrap items-center gap-2 text-xs">
        <Badge tone="neutral">{ACCOUNTING_LABELS[application.accountingMode ?? ''] ?? application.accountingMode}</Badge>
        {application.payConsequence && <Badge tone={application.payConsequence === 'UNPAID' ? 'danger' : application.payConsequence === 'PAID' ? 'success' : 'warning'}>{PAY_LABELS[application.payConsequence] ?? application.payConsequence}</Badge>}
        {application.payrollIntegrationPending && <Badge tone="warning">Payroll integration pending</Badge>}
        {application.abroadVisit && <Badge tone="neutral">Private visit abroad - Personnel clearance and CMD approval</Badge>}
        {application.personnelClearanceRequired && <Badge tone={application.personnelCleared ? 'success' : 'warning'}>{application.personnelCleared ? 'Personnel clearance recorded' : 'Personnel clearance pending'}</Badge>}
        {application.policyClause && <span className="text-slate-400">{application.policyClause}</span>}
      </div>

      {evidence.isLoading && <LoadingState />}
      {evidence.isError && <ErrorState message="Supporting documents are not available to you." />}

      {requirements.length > 0 && (
        <ul className="space-y-2" aria-label="Required documents">
          {requirements.map((r) => {
            const items = attached.filter((x) => x.evidenceType === r.evidenceType)
            return (
              <li key={`${r.evidenceType}-${r.requiredAt}`} className="rounded border border-slate-100 p-2 text-xs">
                <p className="flex flex-wrap items-center gap-2 font-medium text-slate-700">
                  {EVIDENCE_LABELS[r.evidenceType] ?? humanise(r.evidenceType)}
                  <span className="font-normal text-slate-400">({PHASE_LABELS[r.requiredAt]})</span>
                  <Badge tone={r.satisfied ? 'success' : 'danger'}>{r.satisfied ? 'attached' : 'missing'}</Badge>
                </p>
                <p className="text-slate-500">{r.description}</p>
                {items.map((it) => (
                  <div key={it.id} className="mt-1 flex flex-wrap items-center gap-2">
                    <Badge tone={TONE[it.verificationStatus]}>{it.verificationStatus}</Badge>
                    {it.remarks && <span className="text-slate-500">&quot;{it.remarks}&quot;</span>}
                    {canVerify && it.verificationStatus === 'PENDING' && (
                      <>
                        <input aria-label="Verification remarks" value={remarks} onChange={(e) => setRemarks(e.target.value)} placeholder="Remarks" className="rounded border border-slate-300 px-2 py-1" />
                        <PrimaryButton onClick={() => verify.mutate({ item: it, approved: true })} disabled={verify.isPending}>Verify</PrimaryButton>
                        <SecondaryButton onClick={() => verify.mutate({ item: it, approved: false })} disabled={verify.isPending || !remarks.trim()}>Reject</SecondaryButton>
                      </>
                    )}
                  </div>
                ))}
                {mode === 'self' && (uploadOpen || (status === 'APPROVED' && r.requiredAt === 'RESUMPTION')) && !r.satisfied && (
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    <input type="file" aria-label={`Upload ${EVIDENCE_LABELS[r.evidenceType] ?? r.evidenceType}`} onChange={(e) => setFiles({ ...files, [r.evidenceType]: e.target.files?.[0] ?? null })}
                      className="max-w-full rounded border border-slate-300 px-2 py-1 text-xs file:mr-2 file:rounded file:border-0 file:bg-slate-100 file:px-2 file:py-1" />
                    <PrimaryButton disabled={!files[r.evidenceType] || upload.isPending} onClick={() => upload.mutate({ evidenceType: r.evidenceType, file: files[r.evidenceType]! })}>Upload</PrimaryButton>
                  </div>
                )}
              </li>
            )
          })}
        </ul>
      )}
      {requirements.length === 0 && evidence.data && <p className="text-xs text-slate-500">No supporting documents are prescribed for this leave.</p>}

      {canClear && (
        <div className="space-y-2 rounded border border-amber-200 bg-amber-50 p-2 text-xs">
          <p className="font-medium text-amber-800">Personnel clearance / finding is required before sanction</p>
          <textarea aria-label="Personnel finding" value={clearanceRemarks} onChange={(e) => setClearanceRemarks(e.target.value)} rows={2} className="w-full rounded border border-slate-300 px-2 py-1" placeholder="Record the finding (e.g. no vigilance case pending; undertakings on file)" />
          <PrimaryButton onClick={() => clear.mutate()} disabled={clear.isPending || !clearanceRemarks.trim()}>Record clearance</PrimaryButton>
        </div>
      )}

      {mode === 'self' && status === 'APPROVED' && needsResumption && !application.actualResumptionDate && (
        <div className="flex flex-wrap items-end gap-2 text-xs">
          <label className="flex flex-col gap-1 font-medium text-slate-600">Date of rejoining duty
            <input type="date" value={resumptionDate} onChange={(e) => setResumptionDate(e.target.value)} className="rounded border border-slate-300 px-2 py-1" />
          </label>
          <PrimaryButton onClick={() => resume.mutate()} disabled={!resumptionDate || resume.isPending}>Record rejoining</PrimaryButton>
        </div>
      )}
      {application.actualResumptionDate && <p className="text-xs text-slate-500">Rejoined duty on {formatDate(application.actualResumptionDate)}.</p>}

      {[upload, verify, clear, resume].map((m, i) => m.isError && (
        <ErrorState key={i} message={friendlyReason(splitReason(describeApiError(m.error, '')).code, describeApiError(m.error, 'The action could not be recorded.'))} />
      ))}
    </section>
  )
}
