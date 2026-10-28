import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { BATCH_STATUS_LABELS, type BatchResponse, type ItemResponse } from '../types'

const DRIFT_PREFIX = 'REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE'

/**
 * Manual bank submission only - this records that a payment advice was handed to the bank outside
 * this system and captures its reference; it does not claim any live banking integration. The
 * actionable export (full, unmasked account details) requires the separate REMITTANCE_BANK_FILE_EXPORT
 * permission and is audit-logged on every download.
 */
export function BankSubmissionTab() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [adviceReference, setAdviceReference] = useState('')
  const [submitTarget, setSubmitTarget] = useState<BatchResponse | null>(null)

  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })
  const authorized = (batchesQuery.data ?? []).filter((b) => b.status === 'AUTHORIZED')
  const submitted = (batchesQuery.data ?? []).filter((b) => b.status === 'BANK_SUBMITTED')

  const submitMutation = useMutation({
    mutationFn: async () => (await apiClient.post<BatchResponse>(`/v1/remittance/batches/${submitTarget!.id}/bank-submission`, { adviceReference: adviceReference || null })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Manual bank submission recorded.' })
      setSubmitTarget(null)
      setAdviceReference('')
      queryClient.invalidateQueries({ queryKey: ['remittance-batches'] })
    },
    onError: (error) => {
      const message = describeApiError(error, 'Could not record bank submission.')
      show({ tone: 'error', message: message.startsWith(DRIFT_PREFIX) ? 'A material field changed since authorization - return this batch from the Authorization tab and re-authorize.' : message })
    },
  })

  async function downloadBankFile(batchId: number) {
    try {
      const response = await apiClient.get<ItemResponse[]>(`/v1/remittance/batches/${batchId}/bank-file`)
      const rows = response.data
      const header = 'employeeCode,employeeName,accountNumber,ifsc,amount\n'
      const body = rows.map((r) => [r.employeeCode ?? '', r.employeeName ?? '', r.beneficiaryAccountNoMasked ?? '', r.beneficiaryIfsc ?? '', r.amount ?? ''].join(',')).join('\n')
      const blob = new Blob([header + body], { type: 'text/csv' })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `remittance-batch-${batchId}-bank-file.csv`
      a.click()
      URL.revokeObjectURL(url)
      show({ tone: 'success', message: 'Actionable bank payment file downloaded and logged.' })
    } catch (error) {
      show({ tone: 'error', message: describeApiError(error, 'Could not export the bank payment file.') })
    }
  }

  if (batchesQuery.isLoading) return <LoadingState label="Loading batches..." />
  if (batchesQuery.isError) return <ErrorState message={describeApiError(batchesQuery.error, 'Could not load batches.')} retry={batchesQuery.refetch} />

  return (
    <div className="space-y-4">
      <Card>
        <h2 className="mb-1 text-sm font-semibold text-slate-700">Authorized batches - ready for manual bank submission</h2>
        <p className="mb-3 text-xs text-slate-500">Recording a submission here does NOT mark anything paid - only reconciliation does that.</p>
        {authorized.length === 0 ? (
          <EmptyState message="No authorized batches awaiting bank submission." />
        ) : (
          <div className="space-y-2">
            {authorized.map((b) => (
              <div key={b.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-slate-200 p-3">
                <div>
                  <p className="text-sm font-medium text-slate-700">{b.batchNo} · {b.officeName ?? 'ALL_JCI'}</p>
                  <p className="text-xs text-slate-500">₹{b.totalAmount.toLocaleString('en-IN')} · {b.paymentMethod}</p>
                </div>
                <div className="flex gap-2">
                  {hasPermission('REMITTANCE_BANK_FILE_EXPORT') && (
                    <SecondaryButton onClick={() => downloadBankFile(b.id)}>Download actionable bank file</SecondaryButton>
                  )}
                  {hasPermission('REMITTANCE_BANK_SUBMIT') && (
                    <PrimaryButton onClick={() => setSubmitTarget(b)}>Record manual bank submission</PrimaryButton>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Already bank-submitted, awaiting reconciliation</h2>
        {submitted.length === 0 ? (
          <EmptyState message="None." />
        ) : (
          <ul className="space-y-1 text-xs">
            {submitted.map((b) => (
              <li key={b.id} className="flex items-center justify-between border-b border-slate-100 py-1.5">
                <span>{b.batchNo} · {b.bankAdviceReference ?? 'no reference recorded'}</span>
                <Badge tone="warning">{BATCH_STATUS_LABELS[b.status]}</Badge>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {submitTarget && (
        <Card className="border-brand-forest/40 bg-brand-forest/5">
          <h2 className="mb-2 text-sm font-semibold text-slate-700">Confirm manual bank submission for {submitTarget.batchNo}</h2>
          <p className="mb-3 text-xs text-slate-600">
            This records that the ₹{submitTarget.totalAmount.toLocaleString('en-IN')} payment advice for this batch was handed to the bank outside this system.
            No live banking integration is performed.
          </p>
          <label className="mb-1 block text-xs font-medium text-slate-600">Advice reference (optional)</label>
          <input value={adviceReference} onChange={(e) => setAdviceReference(e.target.value)} className="mb-3 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          <div className="flex gap-2">
            <PrimaryButton onClick={() => submitMutation.mutate()} disabled={submitMutation.isPending}>Confirm submission</PrimaryButton>
            <SecondaryButton onClick={() => setSubmitTarget(null)}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}
    </div>
  )
}
