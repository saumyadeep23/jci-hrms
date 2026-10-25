import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { formatDate } from '../../../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import type { CeaClaimResponse } from '../../../../types/api'
import { ActionHistoryList } from '../shared/ActionHistoryList'
import { ClaimDocumentsList } from '../shared/ClaimDocumentsList'
import { fetchCeaClaimHistory, fetchCeaPendingVerification, fetchEmployeeDependents, rejectCeaClaim, verifyCeaClaim } from '../shared/ceaApi'
import { CLAIM_TYPE_LABELS, formatInr, STATUS_TONE } from '../shared/ceaShared'
import { RejectModal, VerifyModal } from '../shared/ReviewModals'

type ModalState = { mode: 'verify' | 'reject'; claim: CeaClaimResponse } | null

/**
 * HR Verification - the queue of claims awaiting HR action. Reviewing a claim shows the employee's
 * full Family Register (claimed child highlighted), eligibility result, claim/document detail, and
 * the claim's own action trail, before recording a verification/rejection - both persist the acting
 * officer and timestamp via CeaClaimService's action-trail write.
 */
export function HrVerificationTab() {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [selected, setSelected] = useState<CeaClaimResponse | null>(null)
  const [modal, setModal] = useState<ModalState>(null)

  const queueQuery = useQuery({ queryKey: ['cea-pending-verification'], queryFn: fetchCeaPendingVerification })

  const dependentsQuery = useQuery({
    queryKey: ['cea-employee-dependents', selected?.employeeId],
    queryFn: () => fetchEmployeeDependents(selected!.employeeId),
    enabled: selected != null,
  })
  const historyQuery = useQuery({
    queryKey: ['cea-claim-history', selected?.id, 'admin'],
    queryFn: () => fetchCeaClaimHistory(selected!.id),
    enabled: selected != null,
  })

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ['cea-pending-verification'] })
    queryClient.invalidateQueries({ queryKey: ['cea-dashboard'] })
    queryClient.invalidateQueries({ queryKey: ['cea-claims-all'] })
  }

  const verifyMutation = useMutation({
    mutationFn: ({ id, amount, remarks }: { id: number; amount: string; remarks: string }) =>
      verifyCeaClaim(id, { adjustedAdmissibleAmount: Number(amount), remarks: remarks || null }),
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim verified.' })
      invalidate()
      setModal(null)
      setSelected(null)
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not verify the claim.') }),
  })

  const rejectMutation = useMutation({
    mutationFn: ({ id, reason }: { id: number; reason: string }) => rejectCeaClaim(id, reason),
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim rejected.' })
      invalidate()
      setModal(null)
      setSelected(null)
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reject the claim.') }),
  })

  const queue = queueQuery.data ?? []

  return (
    <div className="space-y-4">
      <Card>
        <h2 className="mb-1 text-sm font-semibold text-slate-700">HR Verification</h2>
        <p className="mb-3 text-xs text-slate-500">Verify employee eligibility, supporting evidence, and the admissible amount.</p>

        {queueQuery.isLoading && <LoadingState label="Loading queue..." />}
        {queueQuery.isError && <ErrorState message={describeApiError(queueQuery.error, 'Could not load the HR Verification queue.')} retry={queueQuery.refetch} />}
        {queueQuery.isSuccess && queue.length === 0 && <EmptyState message="Nothing pending HR verification." />}

        {queue.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[800px] border-collapse text-xs">
              <thead>
                <tr className="border-b border-slate-300 text-left text-slate-500">
                  <th className="py-2 pr-3">Claim / Employee</th>
                  <th className="py-2 pr-3">Child / Type</th>
                  <th className="py-2 pr-3 text-right">Claimed</th>
                  <th className="py-2 pr-3 text-right">Admissible</th>
                  <th className="py-2 pl-3">Action</th>
                </tr>
              </thead>
              <tbody>
                {queue.map((c) => (
                  <tr key={c.id} className={`border-b border-slate-100 ${selected?.id === c.id ? 'bg-slate-50' : ''}`}>
                    <td className="py-1.5 pr-3">
                      <span className="font-medium">#{c.claimNo}</span>
                      <span className="block text-slate-400">{c.employeeCode} · {c.fullName}</span>
                    </td>
                    <td className="py-1.5 pr-3">
                      {c.dependentName}
                      <span className="block text-slate-400">{CLAIM_TYPE_LABELS[c.claimType]}</span>
                    </td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.claimedAmount)}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.admissibleAmount)}</td>
                    <td className="py-1.5 pl-3">
                      <SecondaryButton onClick={() => setSelected(c)}>Review</SecondaryButton>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      {selected && (
        <Card>
          <div className="mb-3 flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-700">
              #{selected.claimNo} &middot; {selected.fullName}
            </h3>
            <div className="flex items-center gap-2">
              <Badge tone={STATUS_TONE(selected.claimStatus)}>{selected.claimStatus}</Badge>
              <SecondaryButton onClick={() => setSelected(null)}>Close review</SecondaryButton>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div className="rounded-md border border-slate-200 p-3 text-xs">
              <p className="mb-1 font-semibold text-slate-600">Child / School / Period</p>
              <p className="text-slate-700">{selected.dependentName} &middot; {selected.schoolName}</p>
              <p className="text-slate-500">{CLAIM_TYPE_LABELS[selected.claimType]} &middot; {formatDate(selected.periodFrom)}&ndash;{formatDate(selected.periodTo)}</p>
            </div>
            <div className="rounded-md border border-slate-200 p-3 text-xs">
              <p className="mb-1 font-semibold text-slate-600">Claimed / Admissible</p>
              <p className="text-base font-semibold text-slate-800">{formatInr(selected.claimedAmount)} / {formatInr(selected.admissibleAmount)}</p>
            </div>
          </div>

          <div className="mt-4">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
              Employee Dependent List &middot; Family Register
            </p>
            {dependentsQuery.isLoading && <LoadingState label="Loading Family Register..." />}
            {dependentsQuery.data && (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[700px] border-collapse text-xs">
                  <thead>
                    <tr className="border-b border-slate-300 text-left text-slate-500">
                      <th className="py-1.5 pr-3">Dependent</th>
                      <th className="py-1.5 pr-3">Relationship</th>
                      <th className="py-1.5 pr-3">DOB</th>
                      <th className="py-1.5 pr-3">Dependent Status</th>
                      <th className="py-1.5 pr-3">Divyang</th>
                      <th className="py-1.5 pl-3">Claimed For</th>
                    </tr>
                  </thead>
                  <tbody>
                    {dependentsQuery.data.map((d) => (
                      <tr key={d.id} className={`border-b border-slate-100 ${d.id === selected.dependentId ? 'bg-emerald-50' : ''}`}>
                        <td className="py-1.5 pr-3 font-medium">{d.name}</td>
                        <td className="py-1.5 pr-3">{d.relationship}</td>
                        <td className="py-1.5 pr-3">{formatDate(d.dateOfBirth)}</td>
                        <td className="py-1.5 pr-3">{d.isDependent ? 'Yes' : 'No'}</td>
                        <td className="py-1.5 pr-3">{d.isDivyang ? 'Yes' : 'No'}</td>
                        <td className="py-1.5 pl-3">{d.id === selected.dependentId ? <Badge tone="success">This claim</Badge> : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div className="mt-4">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">Supporting Documents</p>
            <p className="mb-2 text-xs text-slate-400">Compare the certificate and receipts with the selected dependent.</p>
            <ClaimDocumentsList claimId={selected.id} documents={selected.documents} />
          </div>

          <div className="mt-4">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">Claim Trail</p>
            <ActionHistoryList entries={historyQuery.data} isLoading={historyQuery.isLoading} dense />
          </div>

          <div className="mt-4 flex justify-end gap-2 border-t border-slate-100 pt-4">
            <SecondaryButton onClick={() => setModal({ mode: 'reject', claim: selected })}>Reject with reason</SecondaryButton>
            <PrimaryButton onClick={() => setModal({ mode: 'verify', claim: selected })}>Confirm HR Verification</PrimaryButton>
          </div>
        </Card>
      )}

      {modal?.mode === 'verify' && (
        <VerifyModal
          claim={modal.claim}
          onClose={() => setModal(null)}
          isPending={verifyMutation.isPending}
          onConfirm={(amount, remarks) => verifyMutation.mutate({ id: modal.claim.id, amount, remarks })}
        />
      )}
      {modal?.mode === 'reject' && (
        <RejectModal
          claim={modal.claim}
          onClose={() => setModal(null)}
          isPending={rejectMutation.isPending}
          onConfirm={(reason) => rejectMutation.mutate({ id: modal.claim.id, reason })}
        />
      )}
    </div>
  )
}
