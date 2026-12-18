import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Badge, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { SOURCE_LABELS } from '../../lib/leaveLedger'
import { LeavePolicyPanel } from './LeavePolicyPanel'
import type { LeaveApplicationResponse, LeaveLedgerEntryResponse } from '../../types/api'

const EVIDENCE_TONE = { PENDING: 'warning', VERIFIED: 'success', REJECTED: 'danger' } as const

function EvidenceRow({ label, documentId, status, applicationId, kind }: {
  label: string; documentId: number | null | undefined; status: 'PENDING' | 'VERIFIED' | 'REJECTED' | null | undefined; applicationId: number; kind: 'medical' | 'fitness'
}) {
  const queryClient = useQueryClient()
  const [remarks, setRemarks] = useState('')
  const decide = useMutation({
    mutationFn: async (approved: boolean) => (await apiClient.post(`/leave-applications/${applicationId}/${kind}-verification`, { approved, remarks: remarks.trim() || null })).data,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['leave-application', applicationId] }),
  })
  if (!documentId) return <p className="text-xs text-slate-500">{label}: not submitted</p>
  return (
    <div className="space-y-1 text-xs">
      <p className="flex flex-wrap items-center gap-2">{label}: document attached <Badge tone={EVIDENCE_TONE[status ?? 'PENDING']}>{status ?? 'PENDING'}</Badge></p>
      {status === 'PENDING' && (
        <div className="flex flex-wrap items-center gap-2">
          <input aria-label={`${label} verification remarks`} value={remarks} onChange={(e) => setRemarks(e.target.value)} placeholder="Remarks" className="rounded border border-slate-300 px-2 py-1" />
          <PrimaryButton onClick={() => decide.mutate(true)} disabled={decide.isPending}>Verify</PrimaryButton>
          <SecondaryButton onClick={() => decide.mutate(false)} disabled={decide.isPending || !remarks.trim()}>Reject</SecondaryButton>
        </div>
      )}
      {decide.isError && <ErrorState message={describeApiError(decide.error, 'Verification could not be recorded (only the officer holding this application may do so).')} />}
    </div>
  )
}

/**
 * Decision-support panel of the Sanction / Forwarding Workbench review (opened from the inbox). It shows ONLY what the accepted backend returns:
 * the current application (PENDING - not a confirmed absence), Commuted Leave evidence with its verification actions, and the applicant's SANCTIONED
 * statutory ledger history as a read-only track record. The frozen route is the routing timeline above; the Link Officer is a separate section.
 * Team availability is loaded separately by LeaveReviewContextPanel for the current assignee.
 */
export function LeaveDecisionSupport({ application, showAvailabilityMessage = true }: { application: LeaveApplicationResponse; showAvailabilityMessage?: boolean }) {
  const ledger = useQuery({
    queryKey: ['workbench-track-record', application.id],
    retry: false,
    queryFn: async () => (await apiClient.get<LeaveLedgerEntryResponse[]>(`/v1/leaves/${application.id}/applicant-ledger`)).data,
  })
  const recent = [...(ledger.data ?? [])].sort((a, b) => b.entryDate.localeCompare(a.entryDate) || b.id - a.id).slice(0, 12)

  return (
    <div className="mt-6 space-y-5 border-t border-slate-200 pt-4">
      <section>
        <h3 className="text-sm font-semibold text-slate-700">Current application</h3>
        <p className="mt-1 flex flex-wrap items-center gap-2 text-sm text-slate-700">
          <Badge tone="warning">PENDING - not a confirmed absence</Badge>
          {application.leaveTypeCode} · {formatDate(application.startDate)} to {formatDate(application.endDate)} ({application.totalDays} days)
        </p>
        {application.reason && <p className="mt-1 rounded bg-slate-50 px-2 py-1 text-xs text-slate-600">&quot;{application.reason}&quot;</p>}
      </section>

      <LeavePolicyPanel application={application} mode="reviewer" />

      {(application.medicalDocumentId || application.commutedCategory) && (
        <section>
          <h3 className="mb-1 text-sm font-semibold text-slate-700">Evidence{application.commutedCategory ? ` - Commuted Leave (${String(application.commutedCategory).replace(/_/g, ' ').toLowerCase()})` : ''}</h3>
          <div className="space-y-2">
            <EvidenceRow label="Medical certificate" documentId={application.medicalDocumentId} status={application.medicalVerificationStatus} applicationId={application.id} kind="medical" />
            {application.fitnessDocumentId != null && <EvidenceRow label="Fitness certificate" documentId={application.fitnessDocumentId} status={application.fitnessVerificationStatus} applicationId={application.id} kind="fitness" />}
          </div>
        </section>
      )}

      <section>
        <h3 className="mb-1 text-sm font-semibold text-slate-700">Applicant leave track record <span className="font-normal text-slate-400">(sanctioned statutory ledger, read-only)</span></h3>
        {ledger.isLoading && <LoadingState />}
        {ledger.isError && <div><p className="text-xs text-slate-500">The applicant&apos;s ledger could not be loaded.</p><SecondaryButton onClick={() => void ledger.refetch()}>Retry applicant ledger</SecondaryButton></div>}
        {ledger.data && recent.length === 0 && <p className="text-xs text-slate-500">No sanctioned ledger entries yet.</p>}
        {recent.length > 0 && (
          <ul className="divide-y divide-slate-100 text-xs">
            {recent.map((e) => (
              <li key={e.id} className="flex flex-wrap items-center justify-between gap-2 py-1.5">
                <span><Badge tone="success">SANCTIONED</Badge> {formatDate(e.entryDate)} · {e.leaveTypeCode} · {SOURCE_LABELS[e.source] ?? e.source}</span>
                <span className={`tabular-nums font-medium ${e.deltaDays < 0 ? 'text-red-700' : 'text-emerald-700'}`}>{e.deltaDays > 0 ? '+' : ''}{e.deltaDays}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      {showAvailabilityMessage && <section className="rounded border border-dashed border-slate-300 p-3 text-xs text-slate-500" data-testid="unit-availability-unavailable">
        <b className="text-slate-600">Unit availability and overlapping absence</b> (unit strength, sanctioned-absent, pending leave, projected availability) are available to the current assignee in the workbench review drawer. They are not loaded in this history view. Individual Link Officer candidate availability is shown in the Link Officer dialog.
      </section>}
    </div>
  )
}




