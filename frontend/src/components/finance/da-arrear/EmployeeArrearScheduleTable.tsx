import { Fragment, useState } from 'react'
import { ChevronDown, ChevronRight, Download } from 'lucide-react'
import { daArrearApi } from './daArrearApi'
import { buildDaArrearWorkbook } from './daArrearWorkbook'
import { describeApiError } from '../../../lib/apiError'
import { Card, EmptyState, SecondaryButton } from '../../common/ui'
import type { IdaProjectionEmployeeResponse, PensionScheme } from '../../../types/api'

function formatInr(value: number): string {
  return `₹${value.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

function employeeTotal(emp: IdaProjectionEmployeeResponse): number {
  return emp.totalGrossArrears + (emp.totalTransportArrear ?? 0) + emp.totalEmployerJcpfArrear
    + emp.totalEmployerNpsArrear + emp.totalLeaveEncashmentArrear
}

function MonthlyAccordionRow({ employee }: { employee: IdaProjectionEmployeeResponse }) {
  return (
    <tr>
      <td colSpan={9} className="bg-slate-50 p-3">
        <div className="overflow-x-auto">
          <table className="w-full min-w-[900px] border-collapse text-xs">
            <thead>
              <tr className="border-b border-slate-300 text-left text-slate-500">
                <th className="py-1.5 pr-2">Month</th>
                <th className="py-1.5 pr-2 text-right">Calendar Days</th>
                <th className="py-1.5 pr-2 text-right">Paid Days</th>
                <th className="py-1.5 pr-2 text-right">Historical Basic</th>
                <th className="py-1.5 pr-2 text-right">Old Rate %</th>
                <th className="py-1.5 pr-2 text-right">New Rate %</th>
                <th className="py-1.5 pr-2 text-right">Δ DA (Head 14)</th>
                <th className="py-1.5 pr-2 text-right">Transport Arrear</th>
                <th className="py-1.5 pr-2 text-right">JCPF</th>
                <th className="py-2 pr-3 text-right">Employer NPS</th>
                <th className="py-1.5 pl-2 text-right">Total</th>
              </tr>
            </thead>
            <tbody>
              {employee.monthlyBreakups.map((m) => {
                const lwp = m.totalDays - m.paidDays
                return (
                  <tr key={`${m.salYear}-${m.salMonth}`} className="border-b border-slate-200">
                    <td className="py-1.5 pr-2 font-medium">{m.monthLabel}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{m.totalDays}</td>
                    <td className={`py-1.5 pr-2 text-right tabular-nums ${lwp > 0 ? 'font-semibold text-amber-700' : ''}`}>
                      {m.paidDays.toFixed(0)}
                      {lwp > 0 && <span className="ml-1 text-[10px] font-normal text-amber-600">(LWP {lwp.toFixed(0)})</span>}
                    </td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{formatInr(m.actualBasicPay)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{m.oldDaRate.toFixed(2)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{m.newDaRate.toFixed(2)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums font-medium">{formatInr(m.deltaDa)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{formatInr(m.transportArrear ?? 0)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{formatInr(m.employerJcpfArrear)}</td>
                    <td className="py-1.5 pr-2 text-right tabular-nums">{formatInr(m.employerNpsArrear)}</td>
                    <td className="py-1.5 pl-2 text-right tabular-nums font-medium text-emerald-700">{formatInr(m.employerCostMonthly)}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </td>
    </tr>
  )
}

/** Cadre filtering was dropped - IdaProjectionEmployeeResponse doesn't carry cadre (it isn't part of the DA arrear engine's own data model), so faking a filter over data that isn't there would be worse than not offering it. */
export function EmployeeArrearScheduleTable({ employees, batchId }: { employees: IdaProjectionEmployeeResponse[]; batchId?: number }) {
  const [exporting, setExporting] = useState(false)
  const [exportError, setExportError] = useState<string | null>(null)
  const [search, setSearch] = useState('')
  const [schemeFilter, setSchemeFilter] = useState<'ALL' | PensionScheme>('ALL')
  const [expanded, setExpanded] = useState<Set<number>>(new Set())

  const filtered = employees.filter((e) => {
    if (schemeFilter !== 'ALL' && e.pensionScheme !== schemeFilter) return false
    if (search.trim() === '') return true
    const q = search.trim().toLowerCase()
    return e.employeeCode.toLowerCase().includes(q) || e.fullName.toLowerCase().includes(q)
  }).sort((a, b) => a.employeeCode.localeCompare(b.employeeCode, 'en', { numeric: true }))

  async function downloadExcel() {
    if (!batchId) return
    setExporting(true)
    setExportError(null)
    try {
      const data = await daArrearApi.getExportData(batchId)
      const wb = await buildDaArrearWorkbook(data, filtered.map(e => e.employeeId))
      const buffer = await wb.xlsx.writeBuffer()
      const blob = new Blob([new Uint8Array(buffer).buffer as ArrayBuffer], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = `DA-Arrear-${data.batch.projectionCode}.xlsx`
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (error) {
      setExportError(describeApiError(error, error instanceof Error ? error.message : 'Could not export the calculation workbook.'))
    } finally { setExporting(false) }
  }

  function toggle(employeeId: number) {
    setExpanded((prev) => {
      const next = new Set(prev)
      if (next.has(employeeId)) next.delete(employeeId)
      else next.add(employeeId)
      return next
    })
  }

  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-sm font-semibold text-slate-700">Employee Employer-Cost Schedule</h2>
        <div className="flex flex-wrap items-center gap-2">
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search Emp Code / Name..."
            className="rounded-md border border-slate-300 px-3 py-1.5 text-xs"
          />
          <select
            value={schemeFilter}
            onChange={(e) => setSchemeFilter(e.target.value as 'ALL' | PensionScheme)}
            className="rounded-md border border-slate-300 px-2 py-1.5 text-xs"
          >
            <option value="ALL">All Schemes</option>
            <option value="CPF">CPF</option>
            <option value="NPS">NPS</option>
          </select>
          <SecondaryButton onClick={() => void downloadExcel()} disabled={!batchId || exporting || filtered.length === 0}>
            <Download size={14} /> {exporting ? 'Preparing Excel…' : 'Download Detailed Excel'}
          </SecondaryButton>
        </div>
      </div>

      {exportError && <p role="alert" className="mb-3 text-sm text-red-700">{exportError}</p>}
      {filtered.length === 0 && <EmptyState message="No employees match this filter." />}

      {filtered.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[900px] border-collapse text-xs">
            <thead>
              <tr className="border-b border-slate-300 text-left text-slate-500">
                <th className="py-2 pr-3">Emp. Code</th>
                <th className="py-2 pr-3">Full Name</th>
                <th className="py-2 pr-3">Designation</th>
                <th className="py-2 pr-3 text-right">DA Arrear</th>
                <th className="py-2 pr-3 text-right">Transport Arrear</th>
                <th className="py-2 pr-3 text-right">JCPF</th>
                <th className="py-2 pr-3 text-right">Employer NPS</th>
                <th className="py-2 pr-3 text-right">EL Encashment</th>
                <th className="py-2 pl-3 text-right">Total</th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((emp) => {
                const isOpen = expanded.has(emp.employeeId)
                return (
                  <Fragment key={emp.employeeId}>
                    <tr className="border-b border-slate-100">
                      <td className="py-2 pr-3 font-medium tabular-nums">
                        <div className="flex items-center gap-1 whitespace-nowrap"><button type="button" aria-label={`Monthly detail for ${emp.employeeCode}`} onClick={() => toggle(emp.employeeId)} className="text-slate-500 hover:text-slate-700">
                          {isOpen ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
                        </button>{emp.employeeCode}</div>
                      </td>
                      <td className="py-2 pr-3">{emp.fullName}</td>
                      <td className="py-2 pr-3 text-slate-500">{emp.designation ?? '—'}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{formatInr(emp.totalGrossArrears)}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{formatInr(emp.totalTransportArrear ?? 0)}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{formatInr(emp.totalEmployerJcpfArrear)}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{formatInr(emp.totalEmployerNpsArrear)}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{formatInr(emp.totalLeaveEncashmentArrear)}</td>
                      <td className="py-2 pl-3 text-right tabular-nums font-semibold text-emerald-700">{formatInr(employeeTotal(emp))}</td>
                    </tr>
                    {isOpen && <MonthlyAccordionRow employee={emp} />}
                  </Fragment>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}

