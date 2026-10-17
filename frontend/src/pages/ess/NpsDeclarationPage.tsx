import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../components/common/ui'
import type { NpsDeclarationResponse, NpsPreviewResponse } from '../../types/api'

/** Employee self-service NPS declaration - new, since no self-service NPS flow existed before the Employee Claims & Bill Workspace effort. */
export function NpsDeclarationPage() {
  const queryClient = useQueryClient()
  const { show } = useToast()
  const { employeeId } = useAuth()
  const [npsPercentage, setNpsPercentage] = useState('10.00')
  const [remarks, setRemarks] = useState('')

  const { data: preview, isLoading, isError } = useQuery({
    queryKey: ['ess-nps-preview'],
    queryFn: async () => (await apiClient.get<NpsPreviewResponse>('/v1/self-service/nps-declaration/preview')).data,
  })

  const { data: history } = useQuery({
    queryKey: ['ess-nps-mine'],
    queryFn: async () => (await apiClient.get<NpsDeclarationResponse[]>('/v1/self-service/nps-declaration/mine')).data,
  })

  const declareMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post('/v1/self-service/nps-declaration', { employeeId, npsPercentage: Number(npsPercentage), remarks: remarks || null })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'NPS declaration recorded for this financial year.' })
      queryClient.invalidateQueries({ queryKey: ['ess-nps-preview'] })
      queryClient.invalidateQueries({ queryKey: ['ess-nps-mine'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record your NPS declaration (you may have already declared for this financial year).') }),
  })

  return (
    <div>
      <PageHeader title="NPS Declaration" description="Declare your National Pension System contribution percentage for the current financial year." />

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load your NPS preview." />}

      {preview && (
        <Card className="mb-6">
          <div className="grid gap-3 sm:grid-cols-3">
            <div>
              <dt className="text-xs text-slate-400">Basic Pay</dt>
              <dd className="font-semibold text-slate-700">₹{preview.basicPay.toFixed(2)}</dd>
            </div>
            <div>
              <dt className="text-xs text-slate-400">Dearness Allowance</dt>
              <dd className="font-semibold text-slate-700">₹{preview.dearnessAllowance.toFixed(2)}</dd>
            </div>
            <div>
              <dt className="text-xs text-slate-400">Financial Year</dt>
              <dd className="font-semibold text-slate-700">{preview.currentFinancialYear}</dd>
            </div>
          </div>

          {preview.alreadyDeclaredForCurrentFy ? (
            <div className="mt-4 rounded-lg border border-emerald-100 bg-emerald-50 p-3 text-sm text-emerald-700">
              Already declared {preview.currentFyDeclaration?.npsPercentage}% for {preview.currentFinancialYear}. A declaration can only be made once per financial year.
            </div>
          ) : (
            <form className="mt-4 flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); declareMutation.mutate() }}>
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">NPS % (3.00 - 10.00)</label>
                <input
                  type="number" min={3} max={10} step={0.01}
                  value={npsPercentage}
                  onChange={(e) => setNpsPercentage(e.target.value)}
                  className="w-28 rounded-md border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="flex-1">
                <label className="mb-1 block text-xs font-medium text-slate-600">Remarks (optional)</label>
                <input value={remarks} onChange={(e) => setRemarks(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
              </div>
              <PrimaryButton type="submit" disabled={declareMutation.isPending}>Declare</PrimaryButton>
            </form>
          )}
        </Card>
      )}

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Declaration History</h2>
        {!history || history.length === 0 ? (
          <EmptyState message="No declarations yet." />
        ) : (
          <ul className="space-y-2">
            {history.map((d) => (
              <li key={d.id} className="flex items-center justify-between rounded-lg border border-slate-100 p-2 text-sm">
                <span>{d.financialYear} - {d.npsPercentage}%</span>
                <Badge tone={d.status === 'ACTIVE' ? 'success' : 'neutral'}>{d.status}</Badge>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  )
}
