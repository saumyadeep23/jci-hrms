import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2 } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton } from '../../../../components/common/ui'
import type { PayrollReadinessResponse } from '../../../../types/api'
import { usePayrollWorkspace } from '../PayrollWorkspaceContext'

/** Payroll Workspace HR Finalisation tab - certification checklist (derived from the same readiness items the Payroll Readiness tab shows) + exception summary + the finalize action. Reuses the existing finalize endpoint; no new backend. */
export function HrFinalisationTab() {
  const { selection, selectedBatch } = usePayrollWorkspace()
  const { employeeId } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [acknowledged, setAcknowledged] = useState(false)

  const readinessQuery = useQuery({
    queryKey: ['payroll-workspace-hrfin-readiness', selection.cycleYear, selection.cycleMonth],
    queryFn: async () =>
      (await apiClient.get<PayrollReadinessResponse>('/v1/claims-bill/payroll-readiness', {
        params: { cycleYear: selection.cycleYear, cycleMonth: selection.cycleMonth },
      })).data,
    enabled: !!selectedBatch && !selectedBatch.historicalImport,
  })

  const finalizeMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post(`/v1/payroll/batches/${selectedBatch!.id}/finalize`, null, { params: { finalizedByEmployeeId: employeeId } })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Batch finalized - handed off to Finance.' })
      queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
      setAcknowledged(false)
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not finalize the batch.') }),
  })

  if (!selectedBatch) return <EmptyState message="Select a payroll batch using the context selector above." />
  if (selectedBatch.historicalImport) {
    return <EmptyState message="This is a historical imported batch - it does not go through HR finalisation." />
  }

  const blockers = readinessQuery.data?.items.filter((i) => i.status === 'BLOCKER') ?? []
  const warnings = readinessQuery.data?.items.filter((i) => i.status === 'WARNING') ?? []
  const canFinalize = selectedBatch.status === 'CALCULATED' && blockers.length === 0 && acknowledged;

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-700">Batch {selectedBatch.batchNo}</h2>
          <Badge>{selectedBatch.status.replace(/_/g, ' ')}</Badge>
        </div>
        {selectedBatch.status !== 'CALCULATED' && (
          <p className="mt-2 text-xs text-slate-500">
            {selectedBatch.status === 'DRAFT'
              ? 'Run calculation (Batch Initiation tab) before this batch can be finalised.'
              : 'This batch has already moved past HR finalisation.'}
          </p>
        )}
      </Card>

      {readinessQuery.isLoading && <LoadingState />}
      {readinessQuery.isError && <ErrorState message="Could not load readiness." />}

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Certification Checklist</h2>
        {blockers.length === 0 && warnings.length === 0 && <p className="text-sm text-emerald-700">All readiness checks clear.</p>}
        {blockers.map((b) => (
          <p key={b.code} className="mb-1 text-sm text-rose-700">✗ {b.label} - {b.detail}</p>
        ))}
        {warnings.map((w) => (
          <p key={w.code} className="mb-1 text-sm text-amber-700">⚠ {w.label} - {w.detail}</p>
        ))}
        <label className="mt-4 flex items-start gap-2 text-sm text-slate-700">
          <input type="checkbox" checked={acknowledged} onChange={(e) => setAcknowledged(e.target.checked)} className="mt-0.5" />
          I certify that this batch's computed figures have been reviewed and are correct for the cycle.
        </label>
      </Card>

      <PrimaryButton onClick={() => finalizeMutation.mutate()} disabled={!canFinalize || finalizeMutation.isPending}>
        <CheckCircle2 size={15} /> HR Finalize & Hand Off to Finance
      </PrimaryButton>
      {blockers.length > 0 && <p className="text-xs text-rose-600">Resolve every blocker before finalising.</p>}
    </div>
  )
}
