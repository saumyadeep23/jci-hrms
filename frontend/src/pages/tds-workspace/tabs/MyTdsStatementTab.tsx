import { useState } from 'react'
import { SalaryHeadBreakdown } from '../../../components/common/SalaryHeadBreakdown'
import { useQuery } from '@tanstack/react-query'
import { ArrowDownToLine, CalendarDays, ChartNoAxesCombined, Download, Eye, FileText, Info, SlidersHorizontal, Wallet, X } from 'lucide-react'
import { Bar, CartesianGrid, ComposedChart, Legend, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { apiClient } from '../../../api/client'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, ErrorState, LoadingState } from '../../../components/common/ui'
import type { EssSalarySlipDetailResponse, EssSalarySlipSummaryResponse } from '../../../types/api'
import { currentFinancialYear } from '../TdsWorkspaceContext'
import { buildStatement, inr, monthLabel } from '../statementModel'
import type { TdsYtdResponse } from '../types'

const button = 'inline-flex items-center justify-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-700 disabled:cursor-not-allowed disabled:opacity-40'
const primary = button.replace('border-slate-200 bg-white', 'border-transparent bg-brand-forest').replace('text-slate-700', 'text-white').replace('hover:bg-slate-50', 'hover:bg-emerald-900')

function saveBlob(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a'); a.href = url; a.download = name; a.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export function MyTdsStatementTab() {
  const [financialYear, setFinancialYear] = useState(currentFinancialYear())
  const [income, setIncome] = useState(0)
  const [rate, setRate] = useState(20)
  const [format, setFormat] = useState('pdf')
  const [busy, setBusy] = useState(false)
  const [downloadId, setDownloadId] = useState<number | null>(null)
  const [actionError, setActionError] = useState('')
  const [openSlip, setOpenSlip] = useState<number | null>(null)
  const statement = useQuery({ queryKey: ['tds-workspace-my-statement', financialYear], queryFn: async () => (await apiClient.get<TdsYtdResponse>('/v1/self-service/tds-statement', { params: { financialYear } })).data })
  const slips = useQuery({ queryKey: ['ess-salary-slips'], queryFn: async () => (await apiClient.get<EssSalarySlipSummaryResponse[]>('/v1/ess/salary-slips')).data })
  const detail = useQuery({ queryKey: ['ess-salary-slip-detail', openSlip], enabled: openSlip !== null, queryFn: async () => (await apiClient.get<EssSalarySlipDetailResponse>(`/v1/ess/salary-slips/${openSlip}`)).data })
  const model = statement.data ? buildStatement(statement.data, slips.data ?? []) : null
  const current = Number(currentFinancialYear().slice(0, 4))
  const years = [...new Set([current, current - 1, current - 2, current - 3, current - 4, ...(slips.data ?? []).map(s => s.month >= 4 ? s.year : s.year - 1)])].sort((a, b) => b - a)
  const impact = income * rate / 100

  async function downloadSlip(id: number, year: number, month: number) {
    setActionError(''); setDownloadId(id)
    try { const response = await apiClient.get(`/v1/ess/salary-slips/${id}/download`, { responseType: 'blob' }); saveBlob(response.data as Blob, `salary-slip-${year}-${month}.pdf`) }
    catch (error) { setActionError(describeApiError(error, 'Could not download payslip.')) }
    finally { setDownloadId(null) }
  }

  async function exportStatement() {
    if (!model || !statement.data) return
    setBusy(true); setActionError('')
    try {
      const headers = ['Month', 'Gross salary (INR)', 'Reimbursement (INR)', 'TDS deducted (INR)', 'Pending / projected TDS (INR)', 'Status']
      const values = model.rows.map(r => [r.label, r.gross ?? 'Unavailable', 'Unavailable', r.actual ?? '', r.status !== 'Deducted' ? r.posted ?? r.projected ?? '' : '', r.status])
      const notes = 'Future estimates use average disbursed monthly TDS. Pending entries are not deductions. Reimbursement data is unavailable. Hypothetical calculator is excluded.'
      if (format === 'xlsx') {
        const { Workbook } = await import('exceljs')
        const book = new Workbook(); const sheet = book.addWorksheet('My TDS Statement')
        sheet.addRow(['My TDS Statement', financialYear]); sheet.addRow([statement.data.employeeName, statement.data.employeeCode])
        sheet.addRow(['YTD deducted (INR)', model.ytd]); sheet.addRow(['Estimated FY TDS (INR)', model.projectedTotal]); sheet.addRow([]); sheet.addRow(headers)
        values.forEach(row => sheet.addRow(row)); sheet.addRow([]); sheet.addRow([notes])
        sheet.columns.forEach(col => { col.width = 28 }); sheet.getRow(6).font = { bold: true }
        saveBlob(new Blob([await book.xlsx.writeBuffer()], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }), `tds-statement-${financialYear}.xlsx`)
      } else {
        const { jsPDF } = await import('jspdf')
        const doc = new jsPDF({ orientation: 'landscape' })
        doc.setFontSize(18); doc.text(`My TDS Statement | FY ${financialYear}`, 14, 18)
        doc.setFontSize(10); doc.text(`${statement.data.employeeName} | ${statement.data.employeeCode}`, 14, 27)
        doc.text(`YTD deducted: INR ${model.ytd.toFixed(2)} | Estimated FY TDS: INR ${model.projectedTotal.toFixed(2)}`, 14, 35)
        const x = [14, 54, 100, 151, 198, 255]
        doc.setFontSize(9)
        const pdfHeaders = ['Month', 'Gross (INR)', 'Reimbursement', 'Deducted (INR)', 'Pending/projected', 'Status']
        pdfHeaders.forEach((h, i) => doc.text(h, x[i], 48))
        values.forEach((row, i) => row.forEach((v, j) => doc.text(String(typeof v === 'number' ? v.toFixed(2) : v), x[j], 59 + i * 9)))
        doc.setFontSize(8); doc.text(doc.splitTextToSize(notes, 265), 14, 177)
        doc.save(`tds-statement-${financialYear}.pdf`)
      }
    } catch (error) { setActionError(describeApiError(error, 'Could not export the statement.')) }
    finally { setBusy(false) }
  }

  return <div className="space-y-6">
    <div className="flex flex-wrap items-end justify-between gap-4">
      <div><h2 className="text-xl font-semibold text-slate-800">My TDS Statement</h2><p className="mt-1 text-sm text-slate-500">Your deductions, month by month. A clearer view of the year ahead.</p></div>
      <div className="flex flex-wrap items-end gap-2">
        <label className="text-xs font-medium text-slate-500">Financial year<select aria-label="Financial year" value={financialYear} onChange={e => { setFinancialYear(e.target.value); setOpenSlip(null); setActionError(''); setIncome(0) }} className="mt-1 block rounded-lg border border-slate-200 bg-white px-3 py-2.5 text-sm text-slate-800">{years.map(y => <option key={y} value={`${y}-${y + 1}`}>{y}–{y + 1}</option>)}</select></label>
        <label className="text-xs font-medium text-slate-500">Export format<select aria-label="Export format" value={format} onChange={e => setFormat(e.target.value)} className="mt-1 block rounded-lg border border-slate-200 bg-white px-3 py-2.5 text-sm text-slate-800"><option value="pdf">PDF</option><option value="xlsx">Excel</option></select></label>
        <button className={primary} disabled={!model || slips.isPending || slips.isError || busy} onClick={() => void exportStatement()}><Download size={16} aria-hidden="true" />{busy ? 'Preparing…' : 'Download Statement'}</button>
      </div>
    </div>
    {actionError && <div role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-700">{actionError}</div>}
    {statement.isLoading && <LoadingState label="Loading your TDS statement..." />}
    {statement.isError && <ErrorState message={describeApiError(statement.error, 'Could not load your TDS statement.')} retry={statement.refetch} />}
    {model && <>
      <div className="grid gap-4 sm:grid-cols-3">
        {[{ label: 'YTD TDS', value: inr(model.ytd), note: `${model.actualCount} disbursed months`, icon: Wallet }, { label: 'Projected TDS', value: model.hasAmounts ? inr(model.projectedTotal) : '—', note: 'Estimated FY total · includes pending', icon: ChartNoAxesCombined }, { label: 'Total Deductions Tracked', value: '12 months', note: `${model.actualCount} deducted · ${12 - model.actualCount} pending / projected`, icon: CalendarDays }].map(({ label, value, note, icon: Icon }) => <Card key={label}><div className="flex items-center justify-between"><p className="text-sm text-slate-500">{label}</p><span className="rounded-lg bg-emerald-50 p-2 text-emerald-700"><Icon size={19} aria-hidden="true" /></span></div><p className="mt-3 text-2xl font-semibold tabular-nums text-slate-800">{value}</p><p className="mt-2 text-xs text-slate-500">{note}</p></Card>)}
      </div>
      <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_300px]">
        <Card className="min-w-0"><div className="mb-5 flex flex-wrap items-start justify-between gap-2"><div><h3 className="font-semibold text-slate-800">Monthly TDS trend</h3><p className="mt-1 text-xs text-slate-500">April–March · FY {financialYear}</p></div><Badge tone="success">Actual vs projected</Badge></div>
          <div className="h-72 min-w-0" role="img" aria-label={`Monthly TDS trend for ${financialYear}. Exact amounts are in the monthly breakdown table.`}>
            <ResponsiveContainer width="100%" height="100%"><ComposedChart data={model.rows} margin={{ top: 12, right: 12, left: 0, bottom: 0 }} accessibilityLayer><CartesianGrid strokeDasharray="3 3" vertical={false} stroke="#e2e8f0" /><XAxis dataKey="shortLabel" tickLine={false} axisLine={false} tick={{ fontSize: 12, fill: '#64748b' }} /><YAxis tickFormatter={v => `₹${Number(v) / 1000}k`} tickLine={false} axisLine={false} width={65} tick={{ fontSize: 11, fill: '#64748b' }} /><Tooltip formatter={value => inr(Number(value))} labelFormatter={(_, payload) => payload?.[0]?.payload?.label ?? ''} contentStyle={{ borderRadius: 12, border: '1px solid #e2e8f0' }} /><Legend wrapperStyle={{ fontSize: 12, paddingTop: 16 }} /><Bar name="Deducted" dataKey="actual" fill="#047857" radius={[5, 5, 0, 0]} maxBarSize={28} /><Bar name="Projected estimate" dataKey="projected" fill="#cbd5e1" radius={[5, 5, 0, 0]} maxBarSize={28} /><Line name="Pending payroll TDS" dataKey="pending" stroke="#64748b" strokeDasharray="4 4" strokeWidth={2} connectNulls={false} /></ComposedChart></ResponsiveContainer>
          </div><p className="mt-5 flex gap-2 text-xs text-slate-500"><Info size={15} className="shrink-0" aria-hidden="true" />Future months use average disbursed TDS. Pending payroll amounts are not counted as deducted.</p>
        </Card>
        <Card className="border-emerald-100"><div className="flex items-center gap-2"><SlidersHorizontal size={18} className="text-emerald-700" aria-hidden="true" /><h3 className="font-semibold text-slate-800">Explore your projection</h3></div><p className="mt-2 text-xs text-slate-500">Explore additional annual income at an assumed effective tax rate.</p><label htmlFor="tds-income" className="mt-6 block text-sm font-medium text-slate-700">Hypothetical Income <span className="mt-1 block text-xl tabular-nums text-emerald-800">+{inr(income)}</span></label><input id="tds-income" type="range" min={0} max={1000000} step={10000} value={income} onChange={e => setIncome(Number(e.target.value))} className="mt-4 w-full accent-emerald-700" /><div className="flex justify-between text-xs text-slate-400"><span>₹0</span><span>₹10,00,000</span></div><label htmlFor="tds-rate" className="mt-5 block text-xs font-medium text-slate-600">Assumed effective tax rate (%)</label><input id="tds-rate" type="number" min={0} max={100} step={1} value={rate} onChange={e => setRate(Math.min(100, Math.max(0, Number(e.target.value) || 0)))} className="mt-2 w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" /><div className="mt-5 rounded-lg bg-emerald-50 p-4" aria-live="polite"><p className="text-xs text-emerald-800">Estimated additional tax impact</p><p className="mt-1 text-2xl font-semibold tabular-nums text-emerald-900">+{inr(impact)}</p><p className="mt-2 text-xs text-emerald-800">Illustrative FY total: {model.hasAmounts ? inr(model.projectedTotal + impact) : 'Unavailable'}</p></div><p className="mt-4 text-xs text-slate-500">Income × assumed rate. Excludes slab rules, rebates and exemptions. Does not update payroll or your downloaded statement.</p></Card>
      </div>
      <Card><div className="mb-5"><h3 className="font-semibold text-slate-800">Monthly breakdown</h3><p className="mt-1 text-xs text-slate-500">Gross salary comes from available disbursed payslips.</p></div>
        {slips.isPending && <p className="mb-3 text-sm text-slate-500">Loading payslip details…</p>}
        {slips.isError && <ErrorState message="Could not load payslips. Gross salary and payslip actions are unavailable." retry={slips.refetch} />}
        <div className="overflow-x-auto"><table className="w-full min-w-[850px] text-left text-sm"><thead className="border-b border-slate-200 bg-slate-50 text-xs text-slate-500"><tr>{['Month', 'Gross Salary', 'Reimbursement Received (other than salary)', 'TDS Deducted', 'Status', 'Actions'].map(h => <th key={h} scope="col" className="px-3 py-3 font-medium">{h}</th>)}</tr></thead><tbody>{model.rows.map(r => <tr key={r.label} className="border-b border-slate-100 last:border-0 hover:bg-slate-50/70"><th scope="row" className="whitespace-nowrap px-3 py-4 font-medium text-slate-700">{r.label}</th><td className="px-3 py-4 tabular-nums text-slate-600">{r.gross !== null ? inr(r.gross) : 'Unavailable'}</td><td className="px-3 py-4 text-xs text-slate-500">Not available</td><td className="px-3 py-4 tabular-nums"><span className="font-medium text-slate-700">{r.actual !== null ? inr(r.actual) : '—'}</span>{r.actual === null && (r.posted ?? r.projected) !== null && <span className="mt-1 block text-xs text-slate-500">{inr((r.posted ?? r.projected)!)} {r.status === 'Projected' ? 'estimate' : 'pending'}</span>}</td><td className="px-3 py-4"><Badge tone={r.status === 'Deducted' ? 'success' : 'neutral'}>{r.status}</Badge></td><td className="px-3 py-4"><div className="flex gap-2"><button className={button} disabled={!r.slip} aria-label={`View payslip for ${r.label}`} onClick={() => setOpenSlip(r.slip!.tranId)}><Eye size={14} aria-hidden="true" /><span className="sr-only lg:not-sr-only">View Payslip</span></button><button className={button} disabled={!r.slip || downloadId !== null} aria-label={`Download payslip for ${r.label}`} onClick={() => void downloadSlip(r.slip!.tranId, r.year, r.month)}><ArrowDownToLine size={14} aria-hidden="true" /><span className="sr-only lg:not-sr-only">Download</span></button></div></td></tr>)}</tbody></table></div><p className="mt-4 text-xs text-slate-500">Reimbursement figures are unavailable and are not treated as zero. Payslip actions require an available disbursed payslip.</p>
      </Card>
    </>}
    {openSlip !== null && <section className="rounded-xl border border-emerald-200 bg-white p-6" aria-label="Payslip details"><div className="mb-4 flex items-center justify-between"><h3 className="flex items-center gap-2 font-semibold text-slate-800"><FileText size={18} />Payslip details</h3><button className={button} aria-label="Close payslip" onClick={() => setOpenSlip(null)}><X size={16} /></button></div>{detail.isPending && <LoadingState />}{detail.isError && <ErrorState message="Could not load payslip details." retry={detail.refetch} />}{detail.data && <><p className="text-sm text-slate-600">{detail.data.employeeName} · {monthLabel(detail.data.month, detail.data.year)}</p><div className="mt-4 grid gap-3 sm:grid-cols-3">{[['Gross salary', detail.data.grossAmount], ['Total deductions', detail.data.totalDeductions], ['Net pay', detail.data.netAmount]].map(([label, value]) => <div key={label}><p className="text-xs text-slate-500">{label}</p><p className="font-semibold">{inr(Number(value))}</p></div>)}</div><SalaryHeadBreakdown lines={detail.data.headLines} formatAmount={inr} /></>}</section>}
  </div>
}



