import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { apiClient } from '../../api/client'
import { Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import type { StationLeaveRequest, StationLeaveResponse } from '../../types/api'

function message(error: unknown): string {
  if (!isAxiosError(error)) return 'Could not save Station Leave.'
  const data = error.response?.data as { message?: string; detail?: string } | undefined
  return data?.message ?? data?.detail ?? 'Could not save Station Leave.'
}

export function StationLeaveForm() {
  const queryClient = useQueryClient()
  const [departureAt, setDepartureAt] = useState('')
  const [returnAt, setReturnAt] = useState('')
  const [outstationAddress, setOutstationAddress] = useState('')
  const [contactDetails, setContactDetails] = useState('')
  const [purpose, setPurpose] = useState('')
  const mine = useQuery({
    queryKey: ['station-leave-mine'],
    queryFn: async () => (await apiClient.get<StationLeaveResponse[]>('/station-leave/mine')).data,
  })

  const create = async () => {
    const payload: StationLeaveRequest = {
      departureAt: new Date(departureAt).toISOString(),
      returnAt: new Date(returnAt).toISOString(),
      outstationAddress: outstationAddress.trim(),
      contactDetails: contactDetails.trim(),
      purpose: purpose.trim(),
    }
    return (await apiClient.post<StationLeaveResponse>('/station-leave', payload)).data
  }
  const reset = () => {
    setDepartureAt(''); setReturnAt(''); setOutstationAddress(''); setContactDetails(''); setPurpose('')
    queryClient.invalidateQueries({ queryKey: ['station-leave-mine'] })
  }
  const draftMutation = useMutation({ mutationFn: create, onSuccess: reset })
  const submitMutation = useMutation({
    mutationFn: async () => {
      const draft = await create()
      return (await apiClient.post<StationLeaveResponse>(`/station-leave/${draft.id}/submit`)).data
    },
    onSuccess: reset,
  })
  const valid = Boolean(departureAt && returnAt && outstationAddress.trim() && contactDetails.trim() && purpose.trim())
  const error = draftMutation.error ?? submitMutation.error

  const businessStatus = (status: StationLeaveResponse['status']) => ({
    PENDING_VERIFICATION: 'Pending with Reporting Authority',
    BALANCE_HELD: 'Pending', SANCTIONED: 'Approved', RETURN_CONFIRMED: 'Return Confirmed',
    REJECTED: 'Rejected', CANCELLED: 'Cancelled', DRAFT: 'Draft',
  }[status])

  return (
    <div className="space-y-4">
    <Card>
      <h2 className="mb-1 text-sm font-semibold text-slate-700">Station Leave Permission / Intimation</h2>
      <p className="mb-3 text-xs text-slate-500">Use this for weekends, holidays or RH dates when no formal leave is taken. No leave balance is debited.</p>
      <form className="space-y-3" onSubmit={(event) => { event.preventDefault(); draftMutation.mutate() }}>
        <div className="grid grid-cols-2 gap-3">
          <div><label className="mb-1 block text-xs font-medium text-slate-600">Departure</label><input required type="datetime-local" value={departureAt} onChange={(event) => setDepartureAt(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
          <div><label className="mb-1 block text-xs font-medium text-slate-600">Return</label><input required type="datetime-local" value={returnAt} onChange={(event) => setReturnAt(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
        </div>
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Outstation address</label><input required value={outstationAddress} onChange={(event) => setOutstationAddress(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Contact details</label><input required value={contactDetails} onChange={(event) => setContactDetails(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Purpose</label><textarea required rows={2} value={purpose} onChange={(event) => setPurpose(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
        {error && <ErrorState message={message(error)} />}
        <div className="flex gap-2"><SecondaryButton type="submit" disabled={!valid} className="flex-1 justify-center">Save Draft</SecondaryButton><PrimaryButton disabled={!valid} onClick={() => submitMutation.mutate()} className="flex-1 justify-center">Submit</PrimaryButton></div>
      </form>
    </Card>
    <Card>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">My Station Leave requests</h2>
      {mine.isError && <ErrorState message="Could not load Station Leave status." />}
      <div className="space-y-2">
        {mine.data?.map((item) => <div key={item.id} className="rounded-md border border-slate-200 p-3 text-sm">
          <div className="flex justify-between gap-3"><span>{new Date(item.departureAt).toLocaleString()} – {new Date(item.returnAt).toLocaleString()}</span><strong>{businessStatus(item.status)}</strong></div>
          <div className="mt-1 text-xs text-slate-500">{item.outstationAddress}{item.currentAssignedToName ? ` · Pending with: ${item.currentAssignedToName}` : ''}</div>
        </div>)}
        {mine.data?.length === 0 && <p className="text-sm text-slate-500">No Station Leave requests yet.</p>}
      </div>
    </Card>
    </div>
  )
}
