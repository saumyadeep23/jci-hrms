import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'
import { Badge, Card, ErrorState, LoadingState, PrimaryButton } from '../../components/common/ui'
import type { TaxRegimeDeclarationStatusResponse, TaxRegimeType } from '../../types/api'

/**
 * Employee self-service OLD/NEW regime declaration body, shared by the standalone
 * TaxRegimeDeclarationPage (kept at its existing URL for bookmarks) and the TDS Workspace's
 * "My Tax Declaration" tab. Identity and the financial year/deadline window are both resolved
 * server-side; this panel only reflects what the backend returns.
 */
export function TaxRegimeDeclarationPanel() {
  const queryClient = useQueryClient()
  const { show } = useToast()
  const [selectedRegime, setSelectedRegime] = useState<TaxRegimeType>('NEW')
  const [remarks, setRemarks] = useState('')

  const { data: status, isLoading, isError, refetch } = useQuery({
    queryKey: ['ess-tax-regime-status'],
    queryFn: async () => {
      const response = (await apiClient.get<TaxRegimeDeclarationStatusResponse>('/v1/self-service/tax-regime-declaration/status')).data
      setSelectedRegime(response.selectedRegime)
      return response
    },
  })

  const declareMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post<TaxRegimeDeclarationStatusResponse>('/v1/self-service/tax-regime-declaration', {
        selectedRegime,
        remarks: remarks || null,
      })).data,
    onSuccess: (response) => {
      show({ tone: 'success', message: `${response.financialYear} tax regime declaration recorded: ${response.selectedRegime}.` })
      queryClient.invalidateQueries({ queryKey: ['ess-tax-regime-status'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record your tax regime declaration.') }),
  })

  return (
    <div>
      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load your tax regime declaration status." retry={refetch} />}

      {status && (
        <>
          <Card className="mb-6">
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <dt className="text-xs text-slate-400">Financial Year</dt>
                <dd className="font-semibold text-slate-700">{status.financialYear}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-400">Assessment Year</dt>
                <dd className="font-semibold text-slate-700">{status.assessmentYear}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-400">Declaration Window (IST)</dt>
                <dd className="font-semibold text-slate-700">{formatInstantIST(status.opensAt)} to {formatInstantIST(status.deadline)}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-400">Declarations</dt>
                <dd><Badge tone={status.declarationsOpen ? 'success' : 'neutral'}>{status.declarationsOpen ? 'Open' : 'Closed'}</Badge></dd>
              </div>
            </div>

            <div className="mt-4 rounded-lg border border-slate-100 bg-slate-50 p-3 text-sm">
              {status.declared ? (
                <p className="text-slate-700">
                  You declared <span className="font-semibold">{status.selectedRegime}</span> regime for {status.financialYear}
                  {status.declaredAt && <> on {formatInstantIST(status.declaredAt)} IST</>}.
                  {status.remarks && <> Remarks: {status.remarks}</>}
                </p>
              ) : (
                <p className="text-slate-700">
                  You have not submitted a declaration for {status.financialYear}. The <span className="font-semibold">NEW</span> tax
                  regime applies by default until you declare, or if the deadline ({formatInstantIST(status.deadline)} IST) passes
                  without one - last financial year's selection, if any, is never carried forward.
                </p>
              )}
            </div>
          </Card>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">
              {status.declared ? 'Revise Your Declaration' : 'Submit Your Declaration'}
            </h2>

            {status.declarationsOpen ? (
              <form className="flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); declareMutation.mutate() }}>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Tax Regime</label>
                  <div className="flex gap-3 rounded-md border border-slate-300 px-3 py-2">
                    {(['OLD', 'NEW'] as const).map((regime) => (
                      <label key={regime} className="flex items-center gap-1.5 text-sm">
                        <input
                          type="radio"
                          name="selectedRegime"
                          value={regime}
                          checked={selectedRegime === regime}
                          onChange={() => setSelectedRegime(regime)}
                        />
                        {regime}
                      </label>
                    ))}
                  </div>
                </div>
                <div className="flex-1">
                  <label className="mb-1 block text-xs font-medium text-slate-600">Remarks (optional)</label>
                  <input value={remarks} onChange={(e) => setRemarks(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
                </div>
                <PrimaryButton type="submit" disabled={declareMutation.isPending}>
                  {status.declared ? 'Revise' : 'Declare'}
                </PrimaryButton>
              </form>
            ) : (
              <p className="text-sm text-slate-500">
                Declarations for {status.financialYear} are closed. {status.declared
                  ? 'Your submitted declaration above is final for this financial year.'
                  : 'The NEW tax regime now applies automatically for this financial year.'}
              </p>
            )}
          </Card>
        </>
      )}
    </div>
  )
}
