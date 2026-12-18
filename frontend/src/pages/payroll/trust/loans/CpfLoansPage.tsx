import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Download, Plus, RefreshCw } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { PageHeader, PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import { ApplyCpfLoanModal } from './ApplyCpfLoanModal'
import { CpfApplicationQueue } from './CpfApplicationQueue'
import { DisburseModal, RejectLoanModal, SanctionModal, SettleCashModal } from './CpfLoanActionModals'
import { CpfLoanDetailDrawer } from './CpfLoanDetailDrawer'
import type { CpfLoanDrawerTab } from './CpfLoanDetailDrawer'
import { CpfLoanFilters } from './CpfLoanFilters'
import { CpfLoanKpiCards } from './CpfLoanKpiCards'
import { CpfLoanRegister } from './CpfLoanRegister'
import type { CpfLoanSort } from './CpfLoanRegister'
import { CpfRecoveryRegister } from './CpfRecoveryRegister'
import { DEFAULT_LOAN_FILTERS } from './cpfLoanTypes'
import type { CpfLoanFilters as CpfLoanFiltersState } from './cpfLoanTypes'
import { activeRecoveryMonthLabel, applyLoanFilters, exportLoansCsv, filtersForLoanQuickFilter, quickFilterForLoanFilters } from './cpfLoanUtils'
import type { CpfLoanApplicationResponse, Page } from '../../../../types/api'

const PAGE_SIZE_DEFAULT = 10
const ALL_LOANS_SIZE = 1000

/** Route: /payroll/trust/loans - the CPF Loan & Recovery Desk (the ERP-style redesign of the former CpfLoansQueueTable). All filtering/sorting/pagination is local: the full loan set is loaded once (ALL_LOANS_SIZE caps it generously, matching this trust's realistic loan volume) and reused by the KPI cards, register and recovery register alike. */
export function CpfLoansPage() {
  const { hasPermission } = useAuth()
  const queryClient = useQueryClient()
  const [searchParams] = useSearchParams()

  // Seeds the search box from ?search= (CpfMemberDrawer's "Active Loans" shortcut deep-links here) - read
  // once at mount, not kept in sync afterwards, so the user's own typing isn't fought by the URL.
  const [filters, setFilters] = useState<CpfLoanFiltersState>({ ...DEFAULT_LOAN_FILTERS, search: searchParams.get('search') ?? '' })
  const [sort, setSort] = useState<CpfLoanSort>({ column: 'cpfAcNo', direction: 'asc' })
  const [page, setPage] = useState(0)
  const [pageSize, setPageSize] = useState(PAGE_SIZE_DEFAULT)
  const [exporting, setExporting] = useState(false)

  const [applying, setApplying] = useState(false)
  const [sanctioning, setSanctioning] = useState<CpfLoanApplicationResponse | null>(null)
  const [disbursing, setDisbursing] = useState<CpfLoanApplicationResponse | null>(null)
  const [rejecting, setRejecting] = useState<CpfLoanApplicationResponse | null>(null)
  const [settling, setSettling] = useState<CpfLoanApplicationResponse | null>(null)
  const [drawerLoan, setDrawerLoan] = useState<CpfLoanApplicationResponse | null>(null)
  const [drawerTab, setDrawerTab] = useState<CpfLoanDrawerTab>('overview')

  const canPrepare = hasPermission('CPF_PREPARE')

  const loansQuery = useQuery({
    queryKey: ['cpf-loan-applications-all'],
    queryFn: async () =>
      (await apiClient.get<Page<CpfLoanApplicationResponse>>('/v1/payroll/trust/loans/all', { params: { size: ALL_LOANS_SIZE } })).data
        .content,
  })

  const activeQuickFilter = quickFilterForLoanFilters(filters)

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

  function updateFilters(next: CpfLoanFiltersState) {
    setFilters(next)
    setPage(0)
  }

  function selectQuickFilter(filter: Parameters<typeof filtersForLoanQuickFilter>[0]) {
    updateFilters(filtersForLoanQuickFilter(filter))
  }

  function refreshAll() {
    queryClient.invalidateQueries({ queryKey: ['cpf-loan-applications-all'] })
    queryClient.invalidateQueries({ queryKey: ['cpf-application-queue'] })
  }

  function openDrawer(loan: CpfLoanApplicationResponse, tab: CpfLoanDrawerTab = 'overview') {
    setDrawerLoan(loan)
    setDrawerTab(tab)
  }

  function handleExport() {
    if (!sortedLoans) return
    setExporting(true)
    try {
      exportLoansCsv(sortedLoans)
    } finally {
      setExporting(false)
    }
  }

  return (
    <div>
      <PageHeader
        title="CPF Loan & Recovery Desk"
        description={`Loan lifecycle, recovery monitoring, arrears and settlement control · Active recovery month: ${activeRecoveryMonthLabel()}`}
        actions={
          <>
            {canPrepare && (
              <PrimaryButton onClick={() => setApplying(true)}>
                <Plus size={15} /> Apply for Loan
              </PrimaryButton>
            )}
            <SecondaryButton onClick={handleExport} disabled={exporting || !sortedLoans || sortedLoans.length === 0}>
              <Download size={14} /> {exporting ? 'Exporting...' : 'Export'}
            </SecondaryButton>
            <SecondaryButton onClick={refreshAll}>
              <RefreshCw size={14} /> Refresh
            </SecondaryButton>
          </>
        }
      />

      <CpfApplicationQueue />

      <CpfLoanKpiCards
        loans={loansQuery.data}
        isLoading={loansQuery.isLoading}
        active={activeQuickFilter}
        onSelect={selectQuickFilter}
      />

      <CpfLoanFilters filters={filters} onChange={updateFilters} />

      <CpfLoanRegister
        loans={sortedLoans}
        isLoading={loansQuery.isLoading}
        isError={loansQuery.isError}
        sort={sort}
        onSortChange={(next) => {
          setSort(next)
          setPage(0)
        }}
        onRowClick={(loan) => openDrawer(loan)}
        onSanction={setSanctioning}
        onDisburse={setDisbursing}
        onReject={setRejecting}
        onSettle={setSettling}
        page={page}
        pageSize={pageSize}
        onPageChange={setPage}
        onPageSizeChange={(size) => {
          setPageSize(size)
          setPage(0)
        }}
      />

      <CpfRecoveryRegister loans={loansQuery.data} onViewHistory={(loan) => openDrawer(loan, 'history')} />

      {applying && <ApplyCpfLoanModal onClose={() => setApplying(false)} />}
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
