import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Badge, Card, ErrorState, SecondaryButton } from '../common/ui'
import type { LinkOfficerAssignment } from '../../types/api'

/**
 * "Link Officer assignments to me" - shown to the DESIGNATED officer (identity comes from the signed-in principal, never from the URL). Acknowledgement is
 * recorded for the audit trail; it is not a prerequisite for the leave to be sanctioned. Renders nothing when there is no live assignment.
 */
export function LinkOfficerAssignmentsCard() {
  const queryClient = useQueryClient()
  const mine = useQuery({
    queryKey: ['link-officer-assignments-mine'],
    queryFn: async () => (await apiClient.get<LinkOfficerAssignment[]>('/v1/leave-workbench/link-officer/assignments/mine')).data,
  })
  const acknowledge = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<LinkOfficerAssignment>(`/v1/leave-workbench/link-officer/assignments/${id}/acknowledge`, {})).data,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['link-officer-assignments-mine'] }),
  })
  if (mine.isLoading || mine.isError || !mine.data?.length) return null
  return (
    <Card className="mb-6">
      <h2 className="text-sm font-semibold text-slate-700">Link Officer assignments to me</h2>
      <p className="mb-3 text-xs text-slate-500">You have been designated to coordinate a colleague&apos;s work while they are on leave. This gives you no authority over their leave, reporting or permissions.</p>
      <div className="space-y-2">
        {mine.data.map((a) => (
          <div key={a.id} className="flex flex-wrap items-center justify-between gap-2 rounded border border-slate-200 p-3 text-sm">
            <div>
              <p className="font-medium text-slate-700">Leave #{a.leaveApplicationId} · {formatDate(a.effectiveFrom)} to {formatDate(a.effectiveTo)}</p>
              <p className="text-xs text-slate-500">
                {a.status === 'REVALIDATION_REQUIRED' ? 'The leave period changed; your assignment is being revalidated.' : a.acknowledgedAt ? `Acknowledged ${formatDate(a.acknowledgedAt)}` : 'Not yet acknowledged'}
              </p>
            </div>
            <div className="flex items-center gap-2">
              <Badge tone={a.status === 'ACTIVE' ? 'success' : 'warning'}>{a.status.replace(/_/g, ' ')}</Badge>
              {!a.acknowledgedAt && <SecondaryButton onClick={() => acknowledge.mutate(a.id)} disabled={acknowledge.isPending}>Acknowledge</SecondaryButton>}
            </div>
          </div>
        ))}
      </div>
      {acknowledge.isError && <ErrorState message={describeApiError(acknowledge.error, 'Could not record the acknowledgement.')} />}
    </Card>
  )
}
