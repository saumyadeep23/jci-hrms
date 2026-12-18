import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { formatDate } from '../../lib/date'
import { Card, ErrorState, LoadingState } from '../common/ui'

const statuses = {
  APPLIED: ['Applied', 'bg-blue-100 text-blue-900'],
  FORWARDED: ['Forwarded', 'bg-amber-100 text-amber-900'],
  SANCTIONED: ['Sanctioned', 'bg-violet-100 text-violet-900'],
  ON_LEAVE: ['On leave', 'bg-teal-100 text-teal-900'],
} as const
type Status = keyof typeof statuses
type Entry = {
  id: number; employeeId: number; name: string; employeeCode: string
  designation: string | null; postingLocation: string | null
  departmentCode: string | null; departmentName: string | null
  scaleCode: string | null; hierarchyLevel: number | null; leaveType: string
  startDate: string; endDate: string; status: Exclude<Status, 'ON_LEAVE'>
}
type CalendarMonth = {
  entries: Entry[]
  ownLeave: { startDate: string; endDate: string; category: string }[]
  holidays: { date: string; name: string }[]
  weeklyOffs?: string[]
}

function indiaToday() {
  const parts = new Intl.DateTimeFormat('en', { timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts()
  return ['year', 'month', 'day'].map(type => parts.find(part => part.type === type)?.value).join('-')
}

export function LeaveWorkbenchCalendar({ initialDate }: { initialDate?: string }) {
  const { employeeId } = useAuth()
  const today = indiaToday()
  const [month, setMonth] = useState(() => (initialDate ?? today).slice(0, 7))
  const [department, setDepartment] = useState('')
  const [employee, setEmployee] = useState('')
  const [status, setStatus] = useState<Status | ''>('')
  const [selected, setSelected] = useState<{ date: string; id?: number }>()
  const calendar = useQuery({
    queryKey: ['leave-workbench-calendar', employeeId, month],
    enabled: employeeId != null,
    queryFn: async ({ signal }) => (await apiClient.get<CalendarMonth>('/v1/leave-workbench/calendar', { params: { month }, signal })).data,
  })
  const entries = (calendar.data?.entries ?? []).slice().sort((a, b) =>
    (a.hierarchyLevel ?? Infinity) - (b.hierarchyLevel ?? Infinity) || a.name.localeCompare(b.name) || a.id - b.id)
  const departments = new Map(entries.flatMap(row => row.departmentCode && row.departmentName
    ? [[row.departmentCode, row.departmentName] as const] : []))
  const departmentEntries = entries.filter(row => !department || row.departmentCode === department)
  const employees = new Map(departmentEntries.map(row => [row.employeeId, row]))
  const [year, monthNumber] = month.split('-').map(Number)
  const first = new Date(Date.UTC(year, monthNumber - 1, 1))
  const leading = first.getUTCDay()
  const days = new Date(Date.UTC(year, monthNumber, 0)).getUTCDate()
  // A sanctioned date through today is shown as scheduled leave, independent of attendance.
  const statusOn = (row: Entry, date: string): Status => row.status === 'SANCTIONED' && date <= today ? 'ON_LEAVE' : row.status
  const entriesOn = (date: string) => departmentEntries.filter(row =>
    (!employee || String(row.employeeId) === employee) && row.startDate <= date && row.endDate >= date &&
    (!status || statusOn(row, date) === status))
  function changeMonth(next: string) {
    setMonth(next)
    setDepartment('')
    setEmployee('')
    setSelected(undefined)
  }
  const offsetMonth = (offset: number) => changeMonth(new Date(Date.UTC(year, monthNumber - 1 + offset, 1)).toISOString().slice(0, 7))
  const button = 'rounded border border-slate-200 px-2 py-1 text-sm hover:bg-slate-50'
  const select = 'rounded border border-slate-200 bg-white p-1'

  return <Card className="mb-3">
    <section aria-label="Monthly leave calendar">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Leave calendar · {first.toLocaleDateString('en-IN', { month: 'long', year: 'numeric', timeZone: 'UTC' })}</h3>
        <div className="flex gap-1">
          <button type="button" className={button} aria-label="Previous month" onClick={() => offsetMonth(-1)}>‹</button>
          <button type="button" className={button} onClick={() => changeMonth(today.slice(0, 7))}>Today</button>
          <button type="button" className={button} aria-label="Next month" onClick={() => offsetMonth(1)}>›</button>
        </div>
      </div>
      <div className="my-2 flex flex-wrap gap-3 text-xs">
        <label className="grid gap-1">Department<select className={select} value={department} onChange={event => { setDepartment(event.target.value); setEmployee(''); setSelected(undefined) }}>
          <option value="">All departments</option>
          {[...departments].sort((a, b) => a[1].localeCompare(b[1])).map(([code, name]) => <option key={code} value={code}>{name}</option>)}
        </select></label>
        <label className="grid gap-1">Employee<select className={select} value={employee} onChange={event => { setEmployee(event.target.value); setSelected(undefined) }}>
          <option value="">All employees</option>
          {[...employees.values()].sort((a, b) => a.name.localeCompare(b.name)).map(row => <option key={row.employeeId} value={row.employeeId}>{row.name} ({row.employeeCode})</option>)}
        </select></label>
      </div>
      <div className="mb-2 flex flex-wrap gap-2 text-xs">
        {(Object.keys(statuses) as Status[]).map(key => <button type="button" key={key} aria-pressed={status === key}
          className={`rounded px-2 py-1 ${statuses[key][1]} ${status === key ? 'ring-2 ring-current' : ''}`}
          onClick={() => { setStatus(status === key ? '' : key); setSelected(undefined) }}>{statuses[key][0]}</button>)}
      </div>
      <p className="mb-2 text-xs text-slate-500">On leave shows sanctioned dates through today.</p>
      <div className="mb-2 flex flex-wrap gap-2 text-xs">
        <span className="rounded bg-rose-100 px-2 py-1 text-rose-900">My leave</span>
        <span className="rounded bg-sky-100 px-2 py-1 text-sky-900">Gazetted holiday</span>
        <span className="rounded bg-orange-100 px-2 py-1 text-orange-900">Weekly off</span>
      </div>
      {employeeId != null && calendar.isPending && <LoadingState label="Loading leave calendar…" />}
      {calendar.isError && <ErrorState message="The leave calendar could not be loaded." />}
      {calendar.isSuccess && !entries.length && !calendar.data.ownLeave.length && <p role="status" className="mb-2 text-sm text-slate-600">No visible leave records for this month. Use the arrows to browse other months.</p>}
      {calendar.isSuccess && <div className="overflow-x-auto">
        <div className="grid min-w-[560px] grid-cols-7 overflow-hidden rounded border border-slate-200">
          {['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].map(day => <div key={day} className="bg-slate-50 p-1 text-center text-xs">{day}</div>)}
          {Array.from({ length: Math.ceil((leading + days) / 7) * 7 }, (_, index) => {
            const day = index - leading + 1
            if (day < 1 || day > days) return <div key={index} className="border border-slate-100 bg-slate-50" />
            const date = `${month}-${String(day).padStart(2, '0')}`
            const rows = entriesOn(date)
            const ownLeave = calendar.data.ownLeave.filter(leave => leave.startDate <= date && leave.endDate >= date)
            const holidays = calendar.data.holidays.filter(holiday => holiday.date === date)
            const weeklyOff = calendar.data.weeklyOffs?.includes(date)
            const ownLabels = [...new Set(ownLeave.map(leave => leave.category))]
            const background = ownLeave.length ? 'bg-rose-100' : holidays.length ? 'bg-sky-50' : weeklyOff ? 'bg-orange-50' : ''
            return <div key={index} className={`min-h-[68px] min-w-0 border border-slate-100 p-1 text-xs ${background}`}>
              <time dateTime={date} aria-label={weeklyOff ? `${formatDate(date)}, weekly off` : formatDate(date)} className={date === today ? 'rounded bg-brand-forest px-1 text-white' : ''}>{day}</time>
              {ownLabels.length > 0 && <p className="break-words font-semibold text-rose-900">{ownLabels.join(', ')}</p>}
              {holidays.map(holiday => <p key={holiday.name} className="mt-0.5 break-words rounded bg-sky-100 px-1 text-sky-900">{holiday.name}</p>)}
              {rows.slice(0, 2).map(row => <button type="button" key={row.id}
                title={`${row.name} · ${row.departmentName ?? 'Department unavailable'} · ${statuses[statusOn(row, date)][0]}`}
                className={`mt-0.5 block w-full min-w-0 rounded px-1 text-left ${statuses[statusOn(row, date)][1]}`}
                onClick={() => setSelected({ date, id: row.id })}>
                <span className="block truncate">{row.name}</span>
                {!department && row.departmentName && <strong className="block truncate">{row.departmentName}</strong>}
              </button>)}
              {rows.length > 2 && <button type="button" className="mt-0.5 underline" aria-label={`Show all leave on ${date}`} onClick={() => setSelected({ date })}>+{rows.length - 2} more</button>}
            </div>
          })}
        </div>
      </div>}
      {selected && <div className="mt-2 border-t border-slate-200 pt-2 text-sm" aria-live="polite">
        <div className="flex justify-between"><strong>{formatDate(selected.date)}</strong><button type="button" className={button} onClick={() => setSelected(undefined)}>Close details</button></div>
        <ul className="max-h-48 space-y-1 overflow-auto">
          {entriesOn(selected.date).filter(row => selected.id === undefined || row.id === selected.id).map(row => <li key={row.id}>
            {[row.employeeCode, row.name, row.designation, row.postingLocation, row.departmentName, row.scaleCode, row.leaveType].filter(Boolean).join(' · ')} · <span className={`rounded px-1 ${statuses[statusOn(row, selected.date)][1]}`}>{statuses[statusOn(row, selected.date)][0]}</span> · {formatDate(row.startDate)} to {formatDate(row.endDate)}
          </li>)}
        </ul>
      </div>}
    </section>
  </Card>
}
