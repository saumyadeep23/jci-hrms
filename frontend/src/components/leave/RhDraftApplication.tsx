import { useMutation, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Badge, Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import type { LeaveApplicationResponse } from '../../types/api'

/** Resume the dedicated RH flow without sending RH through the standard leave editor. */
export function RhDraftApplication({ application, onSaved }: {
  application: LeaveApplicationResponse
  onSaved: (saved: LeaveApplicationResponse) => void
}) {
  const queryClient = useQueryClient()
  const action = useMutation({
    mutationFn: async (operation: 'submit' | 'cancel') =>
      (await apiClient.post<LeaveApplicationResponse>(`/leave-applications/${application.id}/${operation}`)).data,
    onSuccess: saved => {
      queryClient.invalidateQueries({ queryKey: ['ess-my-applications'] })
      queryClient.invalidateQueries({ queryKey: ['holidays-my-restricted-standalone'] })
      queryClient.invalidateQueries({ queryKey: ['leave-balances-mine'] })
      onSaved(saved)
    },
  })
  return <Card>
    <div className="mb-3 flex items-center justify-between">
      <h2 className="text-sm font-semibold text-slate-700">RH draft · LV-{application.id}</h2>
      <Badge tone="neutral">DRAFT</Badge>
    </div>
    <p className="text-sm text-slate-700">Restricted Holiday · {formatDate(application.startDate)}</p>
    <p className="mt-2 text-sm text-slate-500">{application.reason}</p>
    <p className="mt-2 text-xs text-slate-500">This draft has not been submitted for approval. Submit it below, or withdraw it to apply again.</p>
    {action.error && <ErrorState message={describeApiError(action.error, 'Could not update the RH draft.')} />}
    <div className="mt-3 flex gap-2">
      <PrimaryButton disabled={action.isPending} onClick={() => action.mutate('submit')}>Submit RH</PrimaryButton>
      <SecondaryButton disabled={action.isPending} onClick={() => action.mutate('cancel')}>Withdraw draft</SecondaryButton>
    </div>
  </Card>
}
