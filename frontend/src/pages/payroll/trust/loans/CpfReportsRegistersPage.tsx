import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Download, RefreshCw } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { Card, PageHeader, SecondaryButton } from '../../../../components/common/ui'
import { DisburseModal, RejectLoanModal, SanctionModal, SettleCashModal } from './CpfLoanActionModals'
import { CpfLoanDetailDrawer } from './CpfLoanDetailDrawer'
import type { CpfLoanDrawerTab } from './CpfLoanDetailDrawer'
import { CpfLoanFilters } from './CpfLoanFilters'
import { CpfLoanRegister } from './CpfLoanRegister'
import type { CpfLoanSort } from './CpfLoanRegister'
import { CpfOverdueArrearsRegister } from './CpfOverdueArrearsRegister'
import { CpfRecoveryRegister } from './CpfRecoveryRegister'
import { CpfSettlementRegister } from './CpfSettlementRegister'
import { DEFAULT_LOAN_FILTERS } from './cpfLoanTypes'
import type { CpfLoanFilters as CpfLoanFiltersState } from './cpfLoanTypes'
import { applyLoanFilters, exportLoansCsv } from './cpfLoanUtils'
import type { CpfLoanApplicationResponse, Page } from '../../../../types/api'

const ALL_LOANS_SIZE = 1000
const PAGE_SIZE_DEFAULT = 10

type RegisterTab = 'loan-register' | 'recovery-register' | 'overdue-register' | 'settlement-register'

const TABS: { key: RegisterTab; label: string }[] = [
  { key: 'loan-register', label: 'Loan Register' },
  { key: 'recovery-register', label: 'Monthly Recovery Register' },
  { key: 'overdue-register', label: 'Overdue / Arrears Register' },
  { key: 'settlement-register', label: 'Settlement Register' },
]

function isRegisterTab(value: string | null): value is RegisterTab {
  return TABS.some((t) => t.key === value)
}

/**
 * Route: /payroll/trust/reports - CPF Trust's "Reports & Registers" area. Four of the six registers named
 * in the navigation group live here as tabs (Loan Register, Monthly Recovery Register, Overdue/Arrears
 * Register, Settlement Register); the other two (Interest Posting Register, CPF Member Statement /
 * Passbook export) are the pre-existing CpfInterestManagementPage and CpfPassbookView - this page links to
 * those rather than rebuilding them, per "don't duplicate existing screens".
 */
export function CpfReportsRegistersPage() {
  const [searchParams] = useSearchParams()
  const queryClient = useQueryClient()
  const initialTab = searchParams.get('tab')
  const [tab, setTab] = useState<RegisterTab>(isRegisterTab(initialTab) ? initialTab : 'loan-register')

  const [filters, setFilters] = useState<CpfLoanFiltersState>(DEFAULT_LOAN_FILTERS)
  const [sort, setSort] = useState<CpfLoanSort>({ column: 'cpfAcNo', direction: 'asc' })
  const [page, setPage] = useState(0)
  const [pageSize, setPageSize] = useState(PAGE_SIZE_DEFAULT)
  const [exporting, setExporting] = useState(false)

  const [sanctioning, setSanctioning] = useState<CpfLoanApplicationResponse | null>(null)
  const [disbursing, setDisbursing] = useState<CpfLoanApplicationResponse | null>(null)
  const [rejecting, setRejecting] = useState<CpfLoanApplicationResponse | null>(null)
  const [settling, setSettling] = useState<CpfLoanApplicationResponse | null>(null)
  const [drawerLoan, setDrawerLoan] = useState<CpfLoanApplicationResponse | null>(null)
  const [drawerTab, setDrawerTab] = useState<CpfLoanDrawerTab>('overview')

  // Same queryKey as CpfLoansPage's own bulk fetch - if the user already opened the Loan & Recovery Desk
  // this session, this tab reuses that cached data instantly instead of refetching.
  const loansQuery = useQuery({
    queryKey: ['cpf-loan-applications-all'],
    queryFn: async () =>
      (await apiClient.get<Page<CpfLoanApplicationResponse>>('/v1/payroll/trust/loans/all', { params: { size: ALL_LOANS_SIZE } })).data
        .content,
  })

  const filteredLoans = useMemo(() => (loansQuery.data ? applyLoanFilters(loansQuery.data, filters) : undefined), [loansQuery.data, filters])

  const sortedLoans = useMemo(() => {
    if (!filteredLoans) return undefined
    const sorted = [...filteredLoans]
    sorted.sort((a, b) => {
      const dir = sort.direction === 'asc' ? 1 : -1
      switch (sort.column) {
        case 'cpfAcNo':
          return dir * (a.employeeCpfAcNo ?? '').localeCompare(b.employeeCpfAcNo ?? '')
        case 'employeeName':
          return dir * a.employeeName.localeCompare(b.employeeName)
        case 'sanctionedAmount':
          return dir * ((a.sanctionedAmount || a.appliedAmount) - (b.sanctionedAmount || b.appliedAmount))
        case 'outstandingBalance':
          return dir * (a.outstandingBalance - b.outstandingBalance)
        case 'currentCycleDue':
          return dir * (a.currentCycleDue - b.currentCycleDue)
        case 'recoveryStatus':
          return dir * a.recoveryStatus.localeCompare(b.recoveryStatus)
        default:
          return 0
      }
    })
    return sorted
  }, [filteredLoans, sort])

  function openDrawer(loan: CpfLoanApplicationResponse, drawTab: CpfLoanDrawerTab = 'overview') {
    setDrawerLoan(loan)
    setDrawerTab(drawTab)
  }

  function handleExport() {
    if (!sortedLoans) return
    setExporting(true)
    try {
      exportLoansCsv(sortedLoans, 'cpf-loan-register.csv')
    } finally {
      setExporting(false)
    }
  }

  return (
    <div>
      <PageHeader
        title="CPF Trust Reports & Registers"
        description="Loan, recovery, arrears and settlement registers across the CPF Trust"
        actions={
          <SecondaryButton onClick={() => queryClient.invalidateQueries({ queryKey: ['cpf-loan-applications-all'] })}>
            <RefreshCw size={14} /> Refresh
          </SecondaryButton>
        }
      />

      <div className="mb-4 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => setTab(t.key)}
            className={`rounded-full px-3 py-1.5 text-sm font-medium transition-colors ${
              tab === t.key ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'loan-register' && (
        <>
          <div className="mb-3 flex justify-end">
            <SecondaryButton onClick={handleExport} disabled={exporting || !sortedLoans || sortedLoans.length === 0}>
              <Download size={14} /> {exporting ? 'Exporting...' : 'Export'}
            </SecondaryButton>
          </div>
          <CpfLoanFilters filters={filters} onChange={(next) => { setFilters(next); setPage(0) }} />
          <CpfLoanRegister
            loans={sortedLoans}
            isLoading={loansQuery.isLoading}
            isError={loansQuery.isError}
            sort={sort}
            onSortChange={(next) => { setSort(next); setPage(0) }}
            onRowClick={(loan) => openDrawer(loan)}
            onSanction={setSanctioning}
            onDisburse={setDisbursing}
            onReject={setRejecting}
            onSettle={setSettling}
            page={page}
            pageSize={pageSize}
            onPageChange={setPage}
            onPageSizeChange={(size) => { setPageSize(size); setPage(0) }}
          />
        </>
      )}

      {tab === 'recovery-register' && <CpfRecoveryRegister loans={loansQuery.data} onViewHistory={(loan) => openDrawer(loan, 'history')} />}

      {tab === 'overdue-register' && (
        <Card>
          <CpfOverdueArrearsRegister loans={loansQuery.data} onRowClick={(loan) => openDrawer(loan)} />
        </Card>
      )}

      {tab === 'settlement-register' && (
        <Card>
          <CpfSettlementRegister />
        </Card>
      )}

      {sanctioning && <SanctionModal loan={sanctioning} onClose={() => setSanctioning(null)} />}
      {disbursing && <DisburseModal loan={disbursing} onClose={() => setDisbursing(null)} />}
      {rejecting && <RejectLoanModal loan={rejecting} onClose={() => setRejecting(null)} />}
      {settling && <SettleCashModal loan={settling} onClose={() => setSettling(null)} />}
      {drawerLoan && (
        <CpfLoanDetailDrawer
          loan={drawerLoan}
          initialTab={drawerTab}
          onClose={() => setDrawerLoan(null)}
          onSettle={() => setSettling(drawerLoan)}
        />
      )}
    </div>
  )
}
