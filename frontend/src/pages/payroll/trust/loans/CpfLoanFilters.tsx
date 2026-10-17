import { Search, X } from 'lucide-react'
import { Card } from '../../../../components/common/ui'
import {
  DEFAULT_LOAN_FILTERS,
  LOAN_PURPOSE_OPTIONS,
  LOAN_STATUS_OPTIONS,
  LOAN_TYPE_OPTIONS,
  RECOVERY_STATUS_OPTIONS,
} from './cpfLoanTypes'
import type { CpfLoanFilters } from './cpfLoanTypes'

/** Search + Status/Type/Purpose/Recovery-Status/Department filters for the Loan & Recovery Desk - all local (client-side), matching the register's own "keep filtering local where data is already loaded" approach, since /loans/all has no server-side text-search param. */
export function CpfLoanFilters({ filters, onChange }: { filters: CpfLoanFilters; onChange: (filters: CpfLoanFilters) => void }) {
  const hasActiveFilters =
    filters.search !== '' ||
    filters.status !== '' ||
    filters.loanType !== '' ||
    filters.purpose !== '' ||
    filters.recoveryStatus !== '' ||
    filters.department !== ''

  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-[260px] flex-1">
          <label className="mb-1 block text-xs font-medium text-slate-600">Search</label>
          <div className="relative">
            <Search size={14} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
            <input
              value={filters.search}
              onChange={(e) => onChange({ ...filters, search: e.target.value })}
              placeholder="Search CPF A/c No., employee name, employee code or loan reference"
              className="w-full rounded-md border border-slate-300 py-2 pl-8 pr-3 text-sm focus:border-brand-forest focus:outline-none"
              aria-label="Search CPF A/c No., employee name, employee code or loan reference"
            />
          </div>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Loan Status</label>
          <select
            value={filters.status}
            onChange={(e) => onChange({ ...filters, status: e.target.value as CpfLoanFilters['status'] })}
            className="w-40 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
          >
            {LOAN_STATUS_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>{opt.label}</option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Loan Type</label>
          <select
            value={filters.loanType}
            onChange={(e) => onChange({ ...filters, loanType: e.target.value as CpfLoanFilters['loanType'] })}
            className="w-44 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
          >
            {LOAN_TYPE_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>{opt.label}</option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Purpose</label>
          <select
            value={filters.purpose}
            onChange={(e) => onChange({ ...filters, purpose: e.target.value })}
            className="w-36 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
          >
            {LOAN_PURPOSE_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>{opt.label}</option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Recovery Status</label>
          <select
            value={filters.recoveryStatus}
            onChange={(e) => onChange({ ...filters, recoveryStatus: e.target.value as CpfLoanFilters['recoveryStatus'] })}
            className="w-40 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
          >
            {RECOVERY_STATUS_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>{opt.label}</option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Department</label>
          <input
            value={filters.department}
            onChange={(e) => onChange({ ...filters, department: e.target.value })}
            placeholder="e.g. Accounts"
            className="w-36 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
            aria-label="Filter by department"
          />
        </div>

        {hasActiveFilters && (
          <button
            type="button"
            onClick={() => onChange(DEFAULT_LOAN_FILTERS)}
            className="mb-0.5 inline-flex items-center gap-1 rounded-md px-2 py-2 text-xs font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-700"
          >
            <X size={13} /> Clear Filters
          </button>
        )}
      </div>
    </Card>
  )
}
