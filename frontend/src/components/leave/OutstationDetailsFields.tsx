import { useId } from 'react'
import { outstationDateError, type OutstationDetailsValue } from './outstationDetails'

export function OutstationDetailsFields({ value, onChange }: {
  value: OutstationDetailsValue
  onChange: (value: OutstationDetailsValue) => void
}) {
  const id = useId()
  const dateError = outstationDateError(value)
  const update = (patch: Partial<OutstationDetailsValue>) => onChange({ ...value, ...patch })
  return (
    <div className="rounded-md border border-slate-200 p-3">
      <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
        <input type="checkbox" checked={value.outstationIntent} onChange={(event) => update({ outstationIntent: event.target.checked })} />
        Going out of station?
      </label>
      {value.outstationIntent && (
        <div className="mt-3 grid gap-3 sm:grid-cols-2">
          <div><label htmlFor={`${id}-departure`} className="mb-1 block text-xs font-medium text-slate-600">Departure date and time</label><input id={`${id}-departure`} required type="datetime-local" value={value.departureAt} onChange={(event) => update({ departureAt: event.target.value })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
          <div><label htmlFor={`${id}-return`} className="mb-1 block text-xs font-medium text-slate-600">Return date and time</label><input id={`${id}-return`} required type="datetime-local" value={value.returnAt} onChange={(event) => update({ returnAt: event.target.value })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
          <div><label htmlFor={`${id}-address`} className="mb-1 block text-xs font-medium text-slate-600">Outstation address</label><input id={`${id}-address`} required value={value.address} onChange={(event) => update({ address: event.target.value })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
          <div><label htmlFor={`${id}-contact`} className="mb-1 block text-xs font-medium text-slate-600">Contact details</label><input id={`${id}-contact`} required value={value.contact} onChange={(event) => update({ contact: event.target.value })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
          {dateError && <p role="alert" className="text-xs text-red-700 sm:col-span-2">{dateError}</p>}
          <p className="text-xs text-slate-500 sm:col-span-2">Station Leave is a separate non-debit permission and is deemed granted only when the linked leave/RH is sanctioned.</p>
        </div>
      )}
    </div>
  )
}

