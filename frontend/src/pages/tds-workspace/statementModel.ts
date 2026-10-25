import type { EssSalarySlipSummaryResponse } from '../../types/api'
import type { TdsYtdResponse } from './types'

export const inr = (v: number) => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 }).format(v)
export const monthLabel = (month: number, year: number) => new Date(year, month - 1, 1).toLocaleDateString('en-IN', { month: 'short', year: 'numeric' })

export function buildStatement(data: TdsYtdResponse, slips: EssSalarySlipSummaryResponse[], today = new Date()) {
  const parts = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Kolkata', year: 'numeric', month: 'numeric' }).formatToParts(today)
  const now = Number(parts.find(p => p.type === 'year')!.value) * 12 + Number(parts.find(p => p.type === 'month')!.value)
  const start = Number(data.financialYear.slice(0, 4))
  const months = Array.from({ length: 12 }, (_, i) => {
    const month = (i + 3) % 12 + 1, year = start + (month < 4 ? 1 : 0)
    const source = data.months.find(r => r.payrollMonth === month && r.payrollYear === year)
    const slip = slips.find(s => s.month === month && s.year === year)
    // Calculation and approval are not proof that a deduction was disbursed.
    const deducted = source?.batchStatus === 'DISBURSED' && !slip?.salaryHeld
    const future = year * 12 + month > now && !source?.batchExists
    return { month, year, label: monthLabel(month, year), shortLabel: monthLabel(month, year).split(' ')[0], slip,
      gross: slip?.grossAmount ?? null, actual: deducted ? source!.postedTdsAmount : null,
      posted: source?.batchExists ? source.postedTdsAmount : null,
      status: deducted ? 'Deducted' : future ? 'Projected' : 'Pending' }
  })
  const actualMonths = months.filter(m => m.actual !== null)
  const ytd = actualMonths.reduce((sum, m) => sum + m.actual!, 0)
  const average = actualMonths.length ? ytd / actualMonths.length : null
  const rows = months.map(m => ({ ...m, projected: m.status === 'Projected' ? average : null, pending: m.status === 'Pending' ? m.posted : null }))
  const projectedTotal = rows.reduce((sum, m) => sum + (m.actual ?? m.posted ?? m.projected ?? 0), 0)
  return { rows, ytd, projectedTotal, actualCount: actualMonths.length,
    hasAmounts: rows.some(m => m.actual !== null || m.posted !== null || m.projected !== null) }
}
