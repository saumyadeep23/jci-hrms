import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useLeaveApplicationLogAccess } from '../../../auth/useLeaveApplicationLogAccess'

type Option = { value: string; label: string }
const fields = [
  ['departments', 'Department'],
  ['postings', 'Place of Posting'],
  ['employees', 'Employee'],
  ['months', 'Leave Month and Year'],
  ['leaveTypes', 'Leave Type'],
  ['statuses', 'Status'],
] as const
type FilterKey = typeof fields[number][0]
type Filters = Partial<Record<FilterKey, string[]>>
type Options = Record<FilterKey, Option[]>
type Row = {
  applicationId: number
  posting: string | null
  employeeCode: string
  employeeName: string
  leaveTypes: string
  startDate: string
  endDate: string
  stationStart: string | null
  stationEnd: string | null
  leaveDays: number
  stationDays: number | null
  linkOfficer: string | null
  status: string
  canWithdraw: boolean
}

type AuditEvent = { id: number; segmentId: number; at: string; action: string; actor: string; forwardedTo: string | null; remarks: string | null }
const endpoint = '/v1/leave/application-log'
const headers = ['Sl. No.', 'Place of Posting', 'Emp. Code', 'Full Name', 'Leave Application No.',
  'Leave Type(s)', 'Leave Period', 'Station Leave Period', 'No. of Days on Leave',
  'No. of Days on Station Leave', 'Link Officer', 'Status', 'Action']

const auditTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Kolkata', day: '2-digit', month: '2-digit', year: 'numeric',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})

function period(start: string | null, end: string | null) {
  if (!start || !end) return ''
  const date = (value: string) => value.split('-').reverse().join('-')
  return start === end ? date(start) : date(start) + ' to ' + date(end)
}

function Filter({ label, options, selected, onChange }: {
  label: string
  options: Option[]
  selected: string[]
  onChange: (values: string[]) => void
}) {
  const [search, setSearch] = useState('')
  const visible = options.filter(option => option.label.toLowerCase().includes(search.toLowerCase()))
  return (
    <details className="relative">
      <summary className="cursor-pointer rounded-md border border-slate-300 px-3 py-2 text-sm">
        {label} · {selected.length ? selected.length + ' selected' : 'All'}
      </summary>
      <div className="absolute z-10 mt-1 w-full min-w-52 rounded-md border border-slate-200 bg-white p-2 shadow-lg">
        <input type="search" aria-label={'Search ' + label} value={search} onChange={event => setSearch(event.target.value)}
          className="mb-2 w-full rounded border border-slate-300 px-2 py-1 text-sm" placeholder="Search options" />
        <div className="max-h-52 overflow-y-auto">
          {visible.map(option => (
            <label key={option.value} className="flex items-start gap-2 px-1 py-1 text-sm">
              <input type="checkbox" checked={selected.includes(option.value)} className="mt-1"
                onChange={event => onChange(event.target.checked
                  ? [...selected, option.value] : selected.filter(value => value !== option.value))} />
              {option.label}
            </label>
          ))}
          {visible.length === 0 && <p className="p-1 text-sm text-slate-500">No options found.</p>}
        </div>
        {selected.length > 0 && <button type="button" className="mt-2 text-sm underline" onClick={() => onChange([])}>Clear selection</button>}
      </div>
    </details>
  )
}

export function LeaveApplicationLogPage() {
  const access = useLeaveApplicationLogAccess()
  const [filters, setFilters] = useState<Filters>({})
  const [page, setPage] = useState(0)
  const [exporting, setExporting] = useState(false)
  const [exportFailed, setExportFailed] = useState(false)
  const [auditId, setAuditId] = useState<number | null>(null)
  const [withdrawal, setWithdrawal] = useState<Row | null>(null)
  const [reason, setReason] = useState('')
  const [withdrawing, setWithdrawing] = useState(false)
  const [withdrawFailed, setWithdrawFailed] = useState(false)
  const [notice, setNotice] = useState('')
  const auditPanel = useRef<HTMLElement>(null)
  const withdrawalForm = useRef<HTMLFormElement>(null)
  useEffect(() => {
    if (auditId != null) auditPanel.current?.focus()
  }, [auditId])
  useEffect(() => {
    if (withdrawal) withdrawalForm.current?.focus()
  }, [withdrawal])
  const options = useQuery({
    queryKey: ['leave-application-log', access.employeeId, 'options'],
    enabled: access.data === true,
    queryFn: async () => (await apiClient.get<Options>(endpoint + '/options')).data,
  })
  const report = useQuery({
    queryKey: ['leave-application-log', access.employeeId, filters, page],
    enabled: access.data === true,
    queryFn: async () => (await apiClient.post<{ rows: Row[]; total: number; pageSize: number }>(
      endpoint + '/search', { filters, page },
    )).data,
  })
  const audit = useQuery({
    queryKey: ['leave-application-log', access.employeeId, 'audit', auditId],
    enabled: access.data === true && auditId != null,
    queryFn: async () => (await apiClient.get<AuditEvent[]>(endpoint + '/' + auditId + '/audit')).data,
  })

  async function withdraw() {
    if (!withdrawal || !reason.trim() || withdrawing) return
    setWithdrawing(true)
    setWithdrawFailed(false)
    try {
      const { data } = await apiClient.post<{ emailStatus: string }>(
        endpoint + '/' + withdrawal.applicationId + '/withdraw-sanction', { reason: reason.trim() },
      )
      const emailNotice: Record<string, string> = {
        SENT: 'The employee was notified by email.',
        MISSING_ADDRESS: 'The employee has no official email address on record.',
        NOT_CONFIGURED: 'Email delivery is not configured.',
        FAILED: 'Email delivery failed.',
      }
      setNotice('Sanction withdrawn. ' + (emailNotice[data.emailStatus] ?? 'Email delivery was unconfirmed.'))
      setWithdrawal(null)
      void report.refetch()
      void options.refetch()
      if (auditId === withdrawal.applicationId) void audit.refetch()
    } catch {
      setWithdrawFailed(true)
    } finally {
      setWithdrawing(false)
    }
  }
  async function download(format: 'XLSX' | 'CSV') {
    setExporting(true)
    setExportFailed(false)
    try {
      const response = await apiClient.post<Blob>(endpoint + '/export/' + format, filters, { responseType: 'blob' })
      const url = URL.createObjectURL(response.data)
      const link = document.createElement('a')
      link.href = url
      link.download = 'leave-application-log.' + format.toLowerCase()
      link.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch {
      setExportFailed(true)
    } finally {
      setExporting(false)
    }
  }

  const result = report.data
  return (
    <section className="mx-auto max-w-7xl space-y-4 p-4">
      <h1 className="text-xl font-semibold text-slate-900">Leave Application Log</h1>
      {access.isError && <p role="alert">Could not check access to the leave application log.</p>}
      {access.isPending && <p>Checking access…</p>}
      {access.data === false && <p>You don’t have access to the leave application log.</p>}
      {access.data === true && <>
        {notice && <p role="status" className="rounded border bg-white p-3">{notice}</p>}
        {withdrawal && (
          <form ref={withdrawalForm} tabIndex={-1} className="space-y-3 rounded-lg border border-slate-200 bg-white p-4"
            onSubmit={event => { event.preventDefault(); void withdraw() }}>
            <h2 className="font-semibold">Withdraw sanction for LV-{withdrawal.applicationId}</h2>
            <p className="text-sm">{withdrawal.employeeName} · {period(withdrawal.startDate, withdrawal.endDate)}</p>
            <label className="block text-sm">
              Reason for withdrawal
              <textarea required maxLength={1000} value={reason} onChange={event => setReason(event.target.value)}
                disabled={withdrawing} className="mt-1 block w-full rounded border px-3 py-2" />
            </label>
            {withdrawFailed && <p role="alert">Could not withdraw the sanction. Refresh the report and check the application status.</p>}
            <div className="flex gap-2">
              <button disabled={withdrawing || !reason.trim()} className="rounded border px-3 py-1.5 text-sm disabled:opacity-50">Confirm withdrawal</button>
              <button type="button" disabled={withdrawing} onClick={() => setWithdrawal(null)} className="rounded border px-3 py-1.5 text-sm">Cancel</button>
            </div>
          </form>
        )}
        {auditId != null && (
          <section ref={auditPanel} tabIndex={-1} aria-label={'Audit trail for LV-' + auditId} className="space-y-3 rounded-lg border border-slate-200 bg-white p-4">
            <div className="flex justify-between">
              <h2 className="font-semibold">Audit trail for LV-{auditId}</h2>
              <button type="button" onClick={() => setAuditId(null)} className="text-sm underline">Close</button>
            </div>
            {audit.isPending && <p>Loading audit trail…</p>}
            {audit.isError && <p role="alert">Could not load the audit trail.</p>}
            {audit.data?.length === 0 && <p>No workflow events were recorded.</p>}
            <ol className="divide-y">
              {audit.data?.map(event => (
                <li key={event.id} className="space-y-1 py-2 text-sm">
                  <p><strong>{event.action.replaceAll('_', ' ')}</strong> · {event.actor}</p>
                  <p>{auditTime.format(new Date(event.at)).replaceAll('/', '-')} IST · LV-{event.segmentId}</p>
                  {event.forwardedTo && <p>Forwarded to {event.forwardedTo}</p>}
                  {event.remarks && <p className="whitespace-pre-wrap">{event.remarks}</p>}
                </li>
              ))}
            </ol>
          </section>
        )}
        <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4">
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {fields.map(([key, label]) => (
              <Filter key={key} label={label} options={options.data?.[key] ?? []} selected={filters[key] ?? []}
                onChange={values => { setFilters(previous => ({ ...previous, [key]: values })); setPage(0) }} />
            ))}
          </div>
          {options.isError && <p role="alert">Could not load the filter options.</p>}
          <div className="flex flex-wrap gap-2">
            <button type="button" onClick={() => { setFilters({}); setPage(0) }} className="rounded border px-3 py-1.5 text-sm">Clear filters</button>
            <button type="button" disabled={exporting} onClick={() => void download('XLSX')} className="rounded border px-3 py-1.5 text-sm disabled:opacity-50">Excel</button>
            <button type="button" disabled={exporting} onClick={() => void download('CSV')} className="rounded border px-3 py-1.5 text-sm disabled:opacity-50">CSV</button>
          </div>
          {exportFailed && <p role="alert">Could not download the report.</p>}
        </div>
        {report.isPending && <p>Loading applications…</p>}
        {report.isError && <p role="alert">Could not load leave applications.</p>}
        {result && <div className="overflow-hidden rounded-lg border border-slate-200 bg-white">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[1100px] text-left text-sm">
              <thead className="bg-slate-100">
                <tr>{headers.map(header => <th key={header} scope="col" className="px-3 py-2 font-medium">{header}</th>)}</tr>
              </thead>
              <tbody>
                {result.rows.map((row, i) => (
                  <tr key={row.applicationId} className="border-t border-slate-100">
                    {[page * result.pageSize + i + 1, row.posting, row.employeeCode, row.employeeName,
                      <button type="button" onClick={() => setAuditId(row.applicationId)} className="text-brand-forest underline">LV-{row.applicationId}</button>,
                      row.leaveTypes, period(row.startDate, row.endDate),
                      period(row.stationStart, row.stationEnd), row.leaveDays, row.stationDays,
                      row.linkOfficer, row.status].map((value, index) => <td key={index} className="px-3 py-2">{value}</td>)}
                    <td className="px-3 py-2">
                      {row.canWithdraw && <button type="button" disabled={withdrawing}
                        onClick={() => { setWithdrawal(row); setReason(''); setWithdrawFailed(false) }}
                        className="rounded border px-2 py-1 text-sm">Withdraw sanction</button>}
                    </td>
                  </tr>
                ))}
                {result.total === 0 && <tr><td colSpan={headers.length} className="p-4">No applications match these filters.</td></tr>}
              </tbody>
            </table>
          </div>
          <div className="flex items-center justify-between gap-3 border-t p-3 text-sm">
            <span>{result.total} applications</span>
            <div className="flex gap-2">
              <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className="rounded border px-3 py-1 disabled:opacity-40">Previous</button>
              <button type="button" disabled={(page + 1) * result.pageSize >= result.total} onClick={() => setPage(page + 1)} className="rounded border px-3 py-1 disabled:opacity-40">Next</button>
            </div>
          </div>
        </div>}
      </>}
    </section>
  )
}
