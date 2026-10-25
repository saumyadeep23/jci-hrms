import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { Card, EmptyState, LoadingState, PrimaryButton } from '../../components/common/ui'
import type {
  MedicalClaimBillSectionDashboardResponse,
  MedicalClaimDirectorFinanceDashboardResponse,
  MedicalClaimEmployeeDashboardResponse,
  MedicalClaimFinanceDashboardResponse,
  MedicalClaimManagingDirectorDashboardResponse,
} from '../../types/api'

const BASE = '/v1/medical-claims/dashboard'

/** A dashboard tile whose own query may legitimately fail (not configured / not the resolved authority) - renders that honestly instead of a generic error. */
function DashboardCard({ title, children, isLoading, error, emptyMessage }: {
  title: string
  children?: React.ReactNode
  isLoading: boolean
  error: unknown
  emptyMessage?: string
}) {
  return (
    <Card>
      <h3 className="mb-2 text-sm font-semibold text-slate-700">{title}</h3>
      {isLoading && <LoadingState label="Loading…" />}
      {!isLoading && Boolean(error) && (
        <p className="text-sm text-amber-700">{describeApiError(error, 'Could not load this - see below.')}</p>
      )}
      {!isLoading && !error && children}
      {!isLoading && !error && emptyMessage && <EmptyState message={emptyMessage} />}
    </Card>
  )
}

function StatRow({ label, value, onClick }: { label: string; value: number; onClick?: () => void }) {
  return (
    <div className="flex items-center justify-between py-1 text-sm">
      <span className="text-slate-500">{label}</span>
      {onClick ? (
        <button type="button" onClick={onClick} className="font-semibold text-brand-forest hover:underline">
          {value}
        </button>
      ) : (
        <span className="font-semibold text-slate-800">{value}</span>
      )}
    </div>
  )
}

/**
 * MED-10: role-specific dashboards (Employee always; Bill Section/Finance only when permission-gated;
 * Director Finance/Managing Director always attempted - the backend's own identity check decides
 * whether data comes back, and a refusal is rendered as an honest message, never a fabricated count).
 */
export function MedicalDashboardPage({ onNavigateToTab }: { onNavigateToTab: (tab: string) => void }) {
  const { me, hasPermission } = useAuth()
  const employeeCode = me?.employeeCode

  const employeeDashboard = useQuery({
    queryKey: ['medical-dashboard-employee', employeeCode],
    queryFn: async () => (await apiClient.get<MedicalClaimEmployeeDashboardResponse>(`${BASE}/employee/${employeeCode}`)).data,
    enabled: !!employeeCode,
  })

  const billSectionDashboard = useQuery({
    queryKey: ['medical-dashboard-bill-section'],
    queryFn: async () => (await apiClient.get<MedicalClaimBillSectionDashboardResponse>(`${BASE}/bill-section`)).data,
    enabled: hasPermission('MEDICAL_CLAIM_BILL_SECTION_VIEW'),
  })

  const financeDashboard = useQuery({
    queryKey: ['medical-dashboard-finance'],
    queryFn: async () => (await apiClient.get<MedicalClaimFinanceDashboardResponse>(`${BASE}/finance`)).data,
    enabled: hasPermission('MEDICAL_CLAIM_FINANCE_VIEW'),
  })

  const dfDashboard = useQuery({
    queryKey: ['medical-dashboard-director-finance'],
    queryFn: async () => (await apiClient.get<MedicalClaimDirectorFinanceDashboardResponse>(`${BASE}/director-finance`)).data,
    retry: false,
  })

  const mdDashboard = useQuery({
    queryKey: ['medical-dashboard-managing-director'],
    queryFn: async () => (await apiClient.get<MedicalClaimManagingDirectorDashboardResponse>(`${BASE}/managing-director`)).data,
    retry: false,
  })

  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
      <DashboardCard title="My Medical Claims" isLoading={employeeDashboard.isLoading} error={employeeDashboard.error}>
        {employeeDashboard.data && (
          <>
            <StatRow label="Draft" value={employeeDashboard.data.draftCount} onClick={() => onNavigateToTab('claims')} />
            <StatRow label="Submitted" value={employeeDashboard.data.submittedCount} onClick={() => onNavigateToTab('claims')} />
            <StatRow label="Verified by HR" value={employeeDashboard.data.verifiedByHrCount} onClick={() => onNavigateToTab('claims')} />
            <StatRow label="Approved by Finance" value={employeeDashboard.data.approvedByFinanceCount} onClick={() => onNavigateToTab('claims')} />
            <StatRow label="Rejected" value={employeeDashboard.data.rejectedCount} onClick={() => onNavigateToTab('claims')} />
            <StatRow label="Payment-ready (DF+MD approved)" value={employeeDashboard.data.paymentReadyCount} onClick={() => onNavigateToTab('claims')} />
          </>
        )}
        <PrimaryButton className="mt-3" onClick={() => onNavigateToTab('claims')}>Go to My Medical Claims</PrimaryButton>
      </DashboardCard>

      {hasPermission('MEDICAL_CLAIM_BILL_SECTION_VIEW') && (
        <DashboardCard title="Bill Section Queue" isLoading={billSectionDashboard.isLoading} error={billSectionDashboard.error}>
          {billSectionDashboard.data && (
            <>
              <StatRow label="Pending physical receipt" value={billSectionDashboard.data.pendingReceiptCount} onClick={() => onNavigateToTab('billSection')} />
              <StatRow label="Received, awaiting decision" value={billSectionDashboard.data.awaitingDecisionCount} onClick={() => onNavigateToTab('billSection')} />
              <StatRow label="Returned by Finance" value={billSectionDashboard.data.returnedByFinanceCount} onClick={() => onNavigateToTab('billSection')} />
            </>
          )}
          <PrimaryButton className="mt-3" onClick={() => onNavigateToTab('billSection')}>Open Bill Section</PrimaryButton>
        </DashboardCard>
      )}

      {hasPermission('MEDICAL_CLAIM_FINANCE_VIEW') && (
        <DashboardCard title="Finance Queue" isLoading={financeDashboard.isLoading} error={financeDashboard.error}>
          {financeDashboard.data && (
            <>
              <StatRow label="Pending examination" value={financeDashboard.data.pendingExaminationCount} onClick={() => onNavigateToTab('finance')} />
              <StatRow label="Under examination" value={financeDashboard.data.underExaminationCount} onClick={() => onNavigateToTab('finance')} />
              <StatRow label="Returned to Bill Section" value={financeDashboard.data.returnedToBillSectionCount} onClick={() => onNavigateToTab('finance')} />
            </>
          )}
          <PrimaryButton className="mt-3" onClick={() => onNavigateToTab('finance')}>Open Finance</PrimaryButton>
        </DashboardCard>
      )}

      <DashboardCard
        title="Director Finance Queue"
        isLoading={dfDashboard.isLoading}
        error={dfDashboard.error}
      >
        {dfDashboard.data && (
          <>
            <StatRow label="Awaiting concurrence" value={dfDashboard.data.awaitingConcurrenceCount} onClick={() => onNavigateToTab('authority')} />
            <PrimaryButton className="mt-3" onClick={() => onNavigateToTab('authority')}>Open Director Finance queue</PrimaryButton>
          </>
        )}
      </DashboardCard>

      <DashboardCard
        title="Managing Director Queue"
        isLoading={mdDashboard.isLoading}
        error={mdDashboard.error}
      >
        {mdDashboard.data && (
          <>
            <StatRow label="Awaiting approval" value={mdDashboard.data.awaitingApprovalCount} onClick={() => onNavigateToTab('authority')} />
            <p className="mt-2 text-xs text-slate-500">
              Current monthly cycle: {mdDashboard.data.currentCutoffCycleMonth}/{mdDashboard.data.currentCutoffCycleYear} ·
              {' '}{mdDashboard.data.approvedInCurrentCycleCount} claim(s) approved in this cycle so far
            </p>
            <PrimaryButton className="mt-3" onClick={() => onNavigateToTab('authority')}>Open Managing Director queue</PrimaryButton>
          </>
        )}
      </DashboardCard>
    </div>
  )
}
