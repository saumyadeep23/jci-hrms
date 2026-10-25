import type { PayrollHeadLineResponse } from '../../types/api'

const groups = [
  { category: 'EARNING', label: 'Earnings', panel: 'border-emerald-200 bg-emerald-50/50', heading: 'bg-emerald-100 text-emerald-900', amount: 'text-emerald-800' },
  { category: 'DEDUCTION', label: 'Deductions', panel: 'border-rose-200 bg-rose-50/50', heading: 'bg-rose-100 text-rose-900', amount: 'text-rose-800' },
  { category: 'STATUTORY', label: 'Statutory', panel: 'border-indigo-200 bg-indigo-50/50', heading: 'bg-indigo-100 text-indigo-900', amount: 'text-indigo-800' },
] as const

const currency = (amount: number) => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2 }).format(amount)

/** Shared employee payslip presentation for current, archived and TDS statement views. */
export function SalaryHeadBreakdown({ lines, formatAmount = currency }: { lines: PayrollHeadLineResponse[]; formatAmount?: (amount: number) => string }) {
  // Statutory head 14 duplicates employee NPS deduction head 62.
  const visible = lines.filter(line => Number(line.amount) !== 0
    && !(line.category === 'STATUTORY' && (line.headCount === 14 || line.shortName === 'E_NPS')))

  if (!visible.length) return <p className="mt-4 text-sm text-slate-500">No non-zero salary heads for this payslip.</p>

  return <div className="mt-5 grid gap-4 lg:grid-cols-3">
    {groups.map(group => {
      const heads = visible.filter(line => line.category === group.category)
      if (!heads.length) return null
      return <section key={group.category} aria-label={`${group.label} salary heads`} className={`overflow-hidden rounded-xl border ${group.panel}`}>
        <h4 className={`px-4 py-3 text-sm font-semibold ${group.heading}`}>{group.label}</h4>
        <ul className="divide-y divide-slate-200/60 px-4">
          {heads.map(line => <li key={`${line.category}-${line.headCount}`} className="flex items-start justify-between gap-4 py-3 text-sm">
            <span className="text-slate-700">{line.description}</span>
            <span className={`shrink-0 font-medium tabular-nums ${group.amount}`}>{formatAmount(line.amount)}</span>
          </li>)}
        </ul>
      </section>
    })}
  </div>
}
