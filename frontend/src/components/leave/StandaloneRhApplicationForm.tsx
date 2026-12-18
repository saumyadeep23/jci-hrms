import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import { OutstationDetailsFields } from './OutstationDetailsFields'
import { outstationComplete, outstationPayload, type OutstationDetailsValue } from './outstationDetails'
import type {
  LeaveApplicationResponse,
  RhEligibilityResponse,
  StandaloneRhApplicationRequest,
} from '../../types/api'

function apiErrorMessage(error: unknown): string {
  if (!isAxiosError(error)) return 'Could not create the RH application.'
  const data = error.response?.data as { message?: string; detail?: string } | undefined
  return data?.message ?? data?.detail ?? 'Could not create the RH application.'
}

export function StandaloneRhApplicationForm({
  onSaved,
}: {
  onSaved: (application: LeaveApplicationResponse) => void
}) {
  const queryClient = useQueryClient()
  const [year, setYear] = useState(new Date().getFullYear())
  const [rhHolidayId, setRhHolidayId] = useState('')
  const [reason, setReason] = useState('')
  const [outstation, setOutstation] = useState<OutstationDetailsValue>({ outstationIntent: false, departureAt: '', returnAt: '', address: '', contact: '' })

  const holidaysQuery = useQuery({
    queryKey: ['holidays-my-restricted-standalone', year],
    queryFn: async () =>
      (await apiClient.get<RhEligibilityResponse[]>('/leave-applications/standalone-rh/eligibility', { params: { year } })).data,
  })

  const createDraft = async () => {
    const payload: StandaloneRhApplicationRequest = {
      rhHolidayId: Number(rhHolidayId),
      reason: reason.trim(),
      ...outstationPayload(outstation),
    }
    return (await apiClient.post<LeaveApplicationResponse>('/leave-applications/standalone-rh', payload)).data
  }

  const afterSave = (saved: LeaveApplicationResponse) => {
    setRhHolidayId('')
    setReason('')
    setOutstation({ outstationIntent: false, departureAt: '', returnAt: '', address: '', contact: '' })
    queryClient.invalidateQueries({ queryKey: ['leave-balances-mine'] })
    queryClient.invalidateQueries({ queryKey: ['ess-my-applications'] })
    queryClient.invalidateQueries({ queryKey: ['holidays-my-restricted-standalone'] })
    onSaved(saved)
  }

  const draftMutation = useMutation({ mutationFn: createDraft, onSuccess: afterSave })
  const submitMutation = useMutation({
    mutationFn: async () => {
      const draft = await createDraft()
      queryClient.invalidateQueries({ queryKey: ['ess-my-applications'] })
      queryClient.invalidateQueries({ queryKey: ['holidays-my-restricted-standalone'] })
      onSaved(draft)
      return (await apiClient.post<LeaveApplicationResponse>(`/leave-applications/${draft.id}/submit`)).data
    },
    onSuccess: afterSave,
  })

  const mutationError = draftMutation.error ?? submitMutation.error
  const eligibleHolidays = (holidaysQuery.data ?? []).filter(holiday => holiday.eligible)
  const selectedRh = eligibleHolidays.find((holiday) => String(holiday.holidayId) === rhHolidayId)
  const canSave = Boolean(rhHolidayId) && selectedRh?.eligible === true && reason.trim().length > 0
    && outstationComplete(outstation) && !draftMutation.isPending && !submitMutation.isPending

  return (
    <Card>
      <h2 className="mb-1 text-sm font-semibold text-slate-700">Restricted Holiday Application</h2>
      <p className="mb-3 text-xs text-slate-500">
        Select one full-day RH from the notified list applicable to your posting location. The annual limit is two.
      </p>
      <form
        className="space-y-3"
        onSubmit={(event) => {
          event.preventDefault()
          draftMutation.mutate()
        }}
      >
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Calendar Year</label>
          <input
            type="number"
            value={year}
            onChange={(event) => {
              setYear(Number(event.target.value))
              setRhHolidayId('')
            }}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Notified Restricted Holiday</label>
          <select
            required
            value={rhHolidayId}
            onChange={(event) => setRhHolidayId(event.target.value)}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">Select an RH date...</option>
            {eligibleHolidays.map((holiday) => (
              <option key={holiday.holidayId} value={holiday.holidayId}>
                {formatDate(holiday.holidayDate)} — {holiday.holidayName}
              </option>
            ))}
          </select>
          {holidaysQuery.isSuccess && eligibleHolidays.length === 0 && (
            <p className="mt-1 text-xs text-amber-700">No RH dates are currently available for you to apply for in this year.</p>
          )}
        </div>
        <OutstationDetailsFields value={outstation} onChange={setOutstation} />
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason / observance</label>
          <textarea
            required
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            rows={2}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        {mutationError && <ErrorState message={apiErrorMessage(mutationError)} />}
        <div className="flex gap-2">
          <SecondaryButton type="submit" disabled={!canSave} className="flex-1 justify-center">
            Save Draft
          </SecondaryButton>
          <PrimaryButton disabled={!canSave} onClick={() => submitMutation.mutate()} className="flex-1 justify-center">
            Submit RH
          </PrimaryButton>
        </div>
      </form>
    </Card>
  )
}
