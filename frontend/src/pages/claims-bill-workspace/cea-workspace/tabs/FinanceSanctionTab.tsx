import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { formatDate } from '../../../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import type { CeaClaimBillPassRequest, CeaClaimResponse } from '../../../../types/api'
import { ActionHistoryList } from '../shared/ActionHistoryList'
import { ClaimDocumentsList } from '../shared/ClaimDocumentsList'
import { fetchCeaClaimHistory, fetchCeaPendingBillPassing, passBillCeaClaim, rejectCeaClaim } from '../shared/ceaApi'
import { CLAIM_TYPE_LABELS, formatInr, STATUS_TONE } from '../shared/ceaShared'
import { PassBillModal, RejectModal } from '../shared/ReviewModals'

type ModalState = { mode: 'sanction' | 'reject'; claim: CeaClaimResponse } | null

/**
 * Finance Sanction - the queue of HR-verified claims awaiting Finance action. Reviewing a claim
 * shows HR's verification particulars, documents, and the claim trail, then records the sanctioned
 * amount, sanction order/date, and bill number/date (or a reasoned rejection) - preserving the
 * existing BILL_PASSED -> PayrollBatchComputationService payroll pickup unchanged.
 */
export function FinanceSanctionTab() {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [selected, setSelected] = useState<CeaClaimResponse | null>(null)
  const [modal, setModal] = useState<ModalState>(null)

  const queueQuery = useQuery({ queryKey: ['cea-pending-bill-passing'], queryFn: fetchCeaPendingBillPassing })
  const historyQuery = useQuery({
    queryKey: ['cea-claim-history', selected?.id, 'admin'],
    queryFn: () => fetchCeaClaimHistory(selected!.id),
    enabled: selected != null,
  })

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ['cea-pending-bill-passing'] })
    queryClient.invalidateQueries({ queryKey: ['cea-dashboard'] })
    queryClient.invalidateQueries({ queryKey: ['cea-claims-all'] })
  }

  const sanctionMutation = useMutation({
    mutationFn: ({ id, request }: { id: number; request: CeaClaimBillPassRequest }) => passBillCeaClaim(id, request),
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim sanctioned - will be picked up on the next payroll run.' })
      invalidate()
      setModal(null)
      setSelected(null)
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not sanction the claim.') }),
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
        <h2 className="mb-1 text-sm font-semibold text-slate-700">Finance Sanction</h2>
        <p className="mb-3 text-xs text-slate-500">Examine the HR-verified claim and record sanction and bill particulars.</p>

        {queueQuery.isLoading && <LoadingState label="Loading queue..." />}
        {queueQuery.isError && <ErrorState message={describeApiError(queueQuery.error, 'Could not load the Finance Sanction queue.')} retry={queueQuery.refetch} />}
        {queueQuery.isSuccess && queue.length === 0 && <EmptyState message="Nothing pending Finance sanction." />}

        {queue.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[800px] border-collapse text-xs">
              <thead>
                <tr className="border-b border-slate-300 text-left text-slate-500">
                  <th className="py-2 pr-3">Claim / Employee</th>
                  <th className="py-2 pr-3">Child / Type</th>
                  <th className="py-2 pr-3 text-right">Claimed</th>
                  <th className="py-2 pr-3 text-right">HR Admissible</th>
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
              <p className="mb-1 font-semibold text-slate-600">Claimed / HR-Verified Admissible</p>
              <p className="text-base font-semibold text-slate-800">{formatInr(selected.claimedAmount)} / {formatInr(selected.admissibleAmount)}</p>
              {selected.verifiedAt && <p className="mt-1 text-slate-500">Verified {selected.verifiedAt}</p>}
            </div>
          </div>

          <div className="mt-4">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">Supporting Documents</p>
            <p className="mb-2 text-xs text-slate-400">Documents submitted by the employee - available for Finance examination.</p>
            <ClaimDocumentsList claimId={selected.id} documents={selected.documents} />
          </div>

          <div className="mt-4">
            <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-slate-500">Claim Trail</p>
            <ActionHistoryList entries={historyQuery.data} isLoading={historyQuery.isLoading} dense />
          </div>

          <div className="mt-4 flex justify-end gap-2 border-t border-slate-100 pt-4">
            <SecondaryButton onClick={() => setModal({ mode: 'reject', claim: selected })}>Reject with reason</SecondaryButton>
            <PrimaryButton onClick={() => setModal({ mode: 'sanction', claim: selected })}>Confirm Finance Sanction</PrimaryButton>
          </div>
        </Card>
      )}

      {modal?.mode === 'sanction' && (
        <PassBillModal
          claim={modal.claim}
          onClose={() => setModal(null)}
          isPending={sanctionMutation.isPending}
          onConfirm={(request) => sanctionMutation.mutate({ id: modal.claim.id, request })}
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
