import { ArrowDown, ArrowUp, ArrowUpDown, Eye } from 'lucide-react'
import { useAuth } from '../../../../auth/AuthContext'
import { Badge, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../../../../components/common/ui'
import type { CpfLoanApplicationResponse } from '../../../../types/api'
import { CpfPagination } from '../members/CpfPagination'
import { CpfRecoveryStatusBadge } from './CpfRecoveryStatusBadge'
import { formatInr, loanStatusLabel, loanStatusTone, nextRecoveryLabel } from './cpfLoanUtils'

export type CpfLoanSortColumn = 'cpfAcNo' | 'employeeName' | 'sanctionedAmount' | 'outstandingBalance' | 'currentCycleDue' | 'recoveryStatus'
export interface CpfLoanSort {
  column: CpfLoanSortColumn
  direction: 'asc' | 'desc'
}

const COLUMNS: { key: CpfLoanSortColumn; label: string; sortable: boolean }[] = [
  { key: 'cpfAcNo', label: 'CPF A/c No. & Member', sortable: true },
  { key: 'cpfAcNo', label: 'Type / Purpose', sortable: false },
  { key: 'sanctionedAmount', label: 'Sanctioned', sortable: true },
  { key: 'cpfAcNo', label: 'EMI', sortable: false },
  { key: 'cpfAcNo', label: 'Installments', sortable: false },
  { key: 'outstandingBalance', label: 'Principal Outstanding', sortable: true },
  { key: 'cpfAcNo', label: 'Interest Outstanding', sortable: false },
  { key: 'currentCycleDue', label: 'Current-Month Due', sortable: true },
  { key: 'cpfAcNo', label: 'Next Recovery', sortable: false },
  { key: 'recoveryStatus', label: 'Recovery Status', sortable: true },
]

/** Section "Loan register" - replaces the former CpfLoansQueueTable's stacked-card rows with a readable, sortable table (desktop) / card list (mobile), matching CpfMembersTable's own dual layout. CPF A/c No. is always the first and visually strongest column. Row click (or "View details") opens the Loan Detail Drawer. */
export function CpfLoanRegister({
  loans,
  isLoading,
  isError,
  sort,
  onSortChange,
  onRowClick,
  onSanction,
  onDisburse,
  onReject,
  onSettle,
  page,
  pageSize,
  onPageChange,
  onPageSizeChange,
}: {
  loans: CpfLoanApplicationResponse[] | undefined
  isLoading: boolean
  isError: boolean
  sort: CpfLoanSort
  onSortChange: (sort: CpfLoanSort) => void
  onRowClick: (loan: CpfLoanApplicationResponse) => void
  onSanction: (loan: CpfLoanApplicationResponse) => void
  onDisburse: (loan: CpfLoanApplicationResponse) => void
  onReject: (loan: CpfLoanApplicationResponse) => void
  onSettle: (loan: CpfLoanApplicationResponse) => void
  page: number
  pageSize: number
  onPageChange: (page: number) => void
  onPageSizeChange: (size: number) => void
}) {
  const { hasPermission } = useAuth()
  const canSanction = hasPermission('CPF_SANCTION')
  const canDisburse = hasPermission('CPF_DISBURSE')
  const canReject = hasPermission('CPF_REJECT')
  const canSettle = hasPermission('CPF_SETTLEMENT_APPROVE')

  function toggleSort(column: CpfLoanSortColumn) {
    if (sort.column === column) {
      onSortChange({ column, direction: sort.direction === 'asc' ? 'desc' : 'asc' })
    } else {
      onSortChange({ column, direction: 'asc' })
    }
  }

  if (isLoading) return <LoadingState label="Loading CPF loan register..." />
  if (isError) return <ErrorState message="Could not load the CPF loan register." />
  if (!loans || loans.length === 0) return <EmptyState message="No loans match these filters." />

  const totalElements = loans.length
  const totalPages = Math.max(1, Math.ceil(totalElements / pageSize))
  const pageRows = loans.slice(page * pageSize, page * pageSize + pageSize)

  function actionButtons(loan: CpfLoanApplicationResponse) {
    return (
      <>
        {loan.status === 'APPLIED' && canReject && (
          <SecondaryButton onClick={() => onReject(loan)} className="border-red-300 text-xs text-red-600 hover:bg-red-50">
            Reject
          </SecondaryButton>
        )}
        {loan.status === 'APPLIED' && canSanction && (
          <SecondaryButton onClick={() => onSanction(loan)} className="text-xs">
            Sanction
          </SecondaryButton>
        )}
        {loan.status === 'SANCTIONED' && canDisburse && (
          <SecondaryButton onClick={() => onDisburse(loan)} className="text-xs">
            Disburse
          </SecondaryButton>
        )}
        {loan.status === 'DISBURSED' && canSettle && (
          <SecondaryButton onClick={() => onSettle(loan)} className="text-xs">
            Settle
          </SecondaryButton>
        )}
      </>
    )
  }

  return (
    <div>
      {/* Desktop / tablet table */}
      <div className="hidden overflow-x-auto sm:block">
        <table aria-label="CPF loan register" className="w-full min-w-[1200px] border-collapse text-sm">
          <thead className="sticky top-0 z-[1] bg-white">
            <tr className="border-b border-slate-300 text-left text-slate-500">
              {COLUMNS.map((col, i) => (
                <SortableHeader key={col.label + i} label={col.label} column={col.sortable ? col.key : undefined} sort={sort} onToggle={toggleSort} />
              ))}
              <th className="py-2 pl-3 text-right">Action</th>
            </tr>
          </thead>
          <tbody>
            {pageRows.map((loan) => (
              <tr
                key={loan.id}
                tabIndex={0}
                role="button"
                aria-label={`View loan details for ${loan.employeeCpfAcNo ?? loan.employeeCode}`}
                onClick={() => onRowClick(loan)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') onRowClick(loan)
                }}
                className="cursor-pointer border-b border-slate-100 hover:bg-slate-50 focus:bg-slate-50 focus:outline-none"
              >
                <td className="py-2.5 pr-3">
                  <p className="text-base font-semibold text-slate-800">{loan.employeeCpfAcNo ?? 'CPF A/c Pending'}</p>
                  <p className="text-xs text-slate-500">{loan.employeeName}</p>
                  <p className="text-[11px] text-slate-400">{loan.employeeCode} · {loan.loanApplicationNo} · {loan.employeeDepartmentName}</p>
                </td>
                <td className="py-2.5 pr-3 text-xs text-slate-600">
                  {loan.loanType.replaceAll('_', ' ')}
                  <br />
                  <span className="text-slate-400">{loan.purpose}</span>
                </td>
                <td className="py-2.5 pr-3 tabular-nums text-slate-700">{formatInr(loan.sanctionedAmount || loan.appliedAmount)}</td>
                <td className="py-2.5 pr-3 text-xs tabular-nums text-slate-600">
                  {formatInr(loan.monthlyRecoveryPrincipal)}
                  {loan.monthlyRecoveryInterest > 0 && <><br /><span className="text-slate-400">+{formatInr(loan.monthlyRecoveryInterest)} int.</span></>}
                </td>
                <td className="py-2.5 pr-3 text-xs">
                  <InstallmentProgress loan={loan} />
                </td>
                <td className="py-2.5 pr-3 tabular-nums font-medium text-slate-800">{formatInr(loan.outstandingBalance)}</td>
                <td className="py-2.5 pr-3 tabular-nums text-slate-600">
                  {loan.status === 'DISBURSED' ? formatInr(loan.outstandingInterest) : <span className="text-slate-300">—</span>}
                </td>
                <td className="py-2.5 pr-3 tabular-nums font-semibold text-brand-forest">
                  {loan.currentCycleDue > 0 ? formatInr(loan.currentCycleDue) : <span className="text-slate-300">—</span>}
                </td>
                <td className="py-2.5 pr-3 text-xs text-slate-500">{nextRecoveryLabel(loan)}</td>
                <td className="py-2.5 pr-3">
                  <CpfRecoveryStatusBadge status={loan.recoveryStatus} />
                  {loan.status !== 'DISBURSED' && (
                    <div className="mt-1">
                      <Badge tone={loanStatusTone(loan.status)}>{loanStatusLabel(loan)}</Badge>
                    </div>
                  )}
                </td>
                <td className="py-2.5 pl-3 text-right" onClick={(e) => e.stopPropagation()}>
                  <div className="flex flex-wrap justify-end gap-1.5">
                    {actionButtons(loan)}
                    <SecondaryButton onClick={() => onRowClick(loan)} className="text-xs">
                      <Eye size={13} /> View
                    </SecondaryButton>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* Mobile card list */}
      <div className="space-y-2 sm:hidden">
        {pageRows.map((loan) => (
          <div
            key={loan.id}
            role="button"
            tabIndex={0}
            onClick={() => onRowClick(loan)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') onRowClick(loan)
            }}
            className="rounded-lg border border-slate-200 bg-white p-3"
          >
            <div className="flex items-start justify-between gap-2">
              <div>
                <p className="text-base font-semibold text-slate-800">{loan.employeeCpfAcNo ?? 'CPF A/c Pending'}</p>
                <p className="text-sm text-slate-600">{loan.employeeName}</p>
                <p className="text-xs text-slate-400">{loan.employeeCode} · {loan.loanApplicationNo}</p>
              </div>
              <CpfRecoveryStatusBadge status={loan.recoveryStatus} />
            </div>
            <div className="mt-2 flex items-center justify-between text-sm">
              <span className="text-slate-500">Outstanding Principal</span>
              <span className="font-semibold tabular-nums text-slate-800">{formatInr(loan.outstandingBalance)}</span>
            </div>
            <div className="mt-1 flex items-center justify-between text-xs">
              <span className="text-slate-400">Current-Month Due</span>
              <span className="font-medium tabular-nums text-brand-forest">
                {loan.currentCycleDue > 0 ? formatInr(loan.currentCycleDue) : '—'}
              </span>
            </div>
            <div className="mt-2 flex flex-wrap justify-end gap-1.5" onClick={(e) => e.stopPropagation()}>
              {actionButtons(loan)}
              <SecondaryButton onClick={() => onRowClick(loan)} className="text-xs">
                <Eye size={13} /> View
              </SecondaryButton>
            </div>
          </div>
        ))}
      </div>

      <CpfPagination
        page={page}
        pageSize={pageSize}
        totalElements={totalElements}
        totalPages={totalPages}
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
      />
    </div>
  )
}

function InstallmentProgress({ loan }: { loan: CpfLoanApplicationResponse }) {
  if (loan.totalInstallments <= 0) return <span className="text-slate-300">—</span>
  const phase = loan.recoveryPhase
  const paid = phase === 'INTEREST' || phase === 'CLOSED' ? loan.recoveredInterestInstallments : loan.recoveredInstallments
  const total = phase === 'INTEREST' || phase === 'CLOSED' ? loan.totalInterestInstallments : loan.totalInstallments
  const pct = total > 0 ? Math.min(100, Math.round((paid / total) * 100)) : 0
  return (
    <div className="w-28">
      <p className="tabular-nums text-slate-600">
        {paid}/{total} <span className="text-slate-400">({phase === 'INTEREST' ? 'Int.' : 'Prin.'})</span>
      </p>
      <div className="mt-1 h-1.5 rounded-full bg-slate-100">
        <div className="h-1.5 rounded-full bg-brand-forest" style={{ width: `${pct}%` }} />
      </div>
    </div>
  )
}

function SortableHeader({
  label,
  column,
  sort,
  onToggle,
}: {
  label: string
  column?: CpfLoanSortColumn
  sort: CpfLoanSort
  onToggle: (column: CpfLoanSortColumn) => void
}) {
  if (!column) {
    return <th className="py-2 pr-3">{label}</th>
  }
  const isActive = sort.column === column
  const Icon = isActive ? (sort.direction === 'asc' ? ArrowUp : ArrowDown) : ArrowUpDown
  return (
    <th className="py-2 pr-3">
      <button
        type="button"
        onClick={() => onToggle(column)}
        className={`inline-flex items-center gap-1 hover:text-slate-700 ${isActive ? 'font-semibold text-slate-700' : ''}`}
      >
        {label}
        <Icon size={12} className={isActive ? 'text-brand-forest' : 'text-slate-300'} />
      </button>
    </th>
  )
}
