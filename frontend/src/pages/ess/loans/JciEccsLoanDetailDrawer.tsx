import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { formatDate } from '../../../lib/date'
import { describeApiError } from '../../../lib/apiError'
import { Drawer } from '../../../components/common/Drawer'
import { Modal } from '../../../components/common/Modal'
import { Badge, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { inr } from '../../payroll/trust/loans/cpfEligibilityUi'
import type {
  JciEccsLoanInstallmentPreviewResponse,
  JciEccsLoanPreviewResponse,
  JciEccsLoanResponse,
  JciEccsLoanScheduleResponse,
} from '../../../types/api'

const PRODUCT_LABEL: Record<string, string> = { TERM: 'Term Loan', EMERGENCY: 'Emergency Loan' }
const STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  ACTIVE: 'success',
  PENDING: 'warning',
  RESTRUCTURED: 'neutral',
  CLOSED: 'neutral',
  DEFAULTED: 'danger',
  WRITTEN_OFF: 'danger',
}

/**
 * Employee self-service JCIECCS loan detail (merged Loans & Advances dashboard's My Loans tab) - overview
 * + full installment schedule (every row, not just unpaid ones, so projected vs posted is visible side by
 * side via each row's own status), plus the "Request Restructuring"/"Request Top-up" entry points into the
 * employee request queue (JciEccsLoanRequestController) for an ACTIVE loan. Submitting a request here never
 * changes this loan - see JciEccsLoanRequestModal's own javadoc.
 */
export function JciEccsLoanDetailDrawer({ loan, onClose }: { loan: JciEccsLoanResponse; onClose: () => void }) {
  const [tab, setTab] = useState<'overview' | 'schedule'>('overview')
  const [requestType, setRequestType] = useState<'RESTRUCTURE' | 'TOPUP' | null>(null)

  return (
    <Drawer title={loan.loanIssueId} subtitle={`${PRODUCT_LABEL[loan.productCode] ?? loan.productCode} · Sanctioned ${formatDate(loan.sanctionDate)}`} onClose={onClose}>
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Badge tone={STATUS_TONE[loan.status] ?? 'neutral'}>{loan.status}</Badge>
        {loan.restructuringCount > 0 && <Badge tone="neutral">Restructured x{loan.restructuringCount}</Badge>}
        {loan.topupCount > 0 && <Badge tone="neutral">Topped up x{loan.topupCount}</Badge>}
      </div>

      <div className="mb-4 flex gap-2 border-b border-slate-100 pb-3">
        {(['overview', 'schedule'] as const).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setTab(t)}
            className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
              tab === t ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {t === 'overview' ? 'Overview' : 'Repayment Schedule'}
          </button>
        ))}
      </div>

      {tab === 'overview' && <OverviewTab loan={loan} />}
      {tab === 'schedule' && <ScheduleTab loanId={loan.id} />}

      {loan.status === 'ACTIVE' && (
        <div className="mt-4 flex gap-2 border-t border-slate-100 pt-4">
          <SecondaryButton onClick={() => setRequestType('RESTRUCTURE')} className="flex-1 justify-center">
            Request Restructuring
          </SecondaryButton>
          <SecondaryButton onClick={() => setRequestType('TOPUP')} className="flex-1 justify-center">
            Request Top-up
          </SecondaryButton>
        </div>
      )}

      {requestType && <JciEccsLoanRequestModal loan={loan} requestType={requestType} onClose={() => setRequestType(null)} />}
    </Drawer>
  )
}

function Grid({ rows }: { rows: [string, string | number | null | undefined][] }) {
  return (
    <div className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm">
      {rows.map(([label, val]) => (
        <div key={label} className="flex justify-between gap-2 border-b border-slate-50 py-1">
          <span className="text-slate-400">{label}</span>
          <span className="text-right text-slate-700">{val ?? '-'}</span>
        </div>
      ))}
    </div>
  )
}

function StatTile({ label, value, emphasize = false }: { label: string; value: number; emphasize?: boolean }) {
  return (
    <div className={`rounded-md border p-3 ${emphasize ? 'border-brand-forest/40 bg-brand-forest/5' : 'border-slate-200'}`}>
      <p className="text-xs text-slate-500">{label}</p>
      <p className={`mt-1 text-lg font-semibold tabular-nums ${emphasize ? 'text-brand-forest' : 'text-slate-800'}`}>₹{inr(value)}</p>
    </div>
  )
}

function OverviewTab({ loan }: { loan: JciEccsLoanResponse }) {
  const repaidPct = loan.sanctionedAmount > 0 ? Math.round(((loan.sanctionedAmount - loan.outstandingPrincipal) / loan.sanctionedAmount) * 100) : 0
  return (
    <div className="space-y-4">
      <Grid
        rows={[
          ['Product', PRODUCT_LABEL[loan.productCode] ?? loan.productCode],
          ['Sanction Date', formatDate(loan.sanctionDate)],
          ['Disbursement Date', formatDate(loan.disbursementDate)],
          ['Disbursement Cycle', loan.disbursementCycleCode],
          ['Tenure', `${loan.tenureMonths} months`],
          ['Annual Interest Rate', `${loan.annualInterestRate}%`],
        ]}
      />
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        <StatTile label="Sanctioned Amount" value={loan.sanctionedAmount} />
        <StatTile label="Outstanding Principal" value={loan.outstandingPrincipal} emphasize />
        <StatTile label="Monthly Principal Installment" value={loan.monthlyPrincipalInstallment} />
      </div>
      <div>
        <div className="mb-1 flex items-center justify-between text-xs text-slate-500">
          <span>Principal Repaid</span>
          <span className="tabular-nums">{repaidPct}%</span>
        </div>
        <div className="h-2 rounded-full bg-slate-100">
          <div className="h-2 rounded-full bg-brand-forest" style={{ width: `${repaidPct}%` }} />
        </div>
      </div>
    </div>
  )
}

const SCHEDULE_STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PAID: 'success',
  DUE: 'warning',
  OVERDUE: 'danger',
  PARTIAL: 'warning',
  FUTURE: 'neutral',
  RESTRUCTURED: 'neutral',
  WAIVED: 'neutral',
}

function ScheduleTab({ loanId }: { loanId: number }) {
  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['jcieccs-loan-schedule', loanId],
    queryFn: async () => (await apiClient.get<JciEccsLoanScheduleResponse[]>(`/jcieccs/loans/${loanId}/schedule`)).data,
  })

  if (isLoading) return <LoadingState label="Loading repayment schedule..." />
  if (isError) return <ErrorState message={describeApiError(error, 'Could not load the repayment schedule.')} />
  if (!data || data.length === 0) return <EmptyState message="No schedule recorded for this loan yet." />

  return (
    <div className="max-h-[55vh] overflow-auto rounded-md border border-slate-200">
      <table aria-label="Repayment schedule" className="w-full min-w-[520px] border-collapse text-sm">
        <thead className="sticky top-0 bg-slate-50">
          <tr className="border-b border-slate-300 text-left text-slate-500">
            <th className="py-2 px-3">#</th>
            <th className="py-2 px-3">Cycle</th>
            <th className="py-2 px-3 text-right">Principal Due</th>
            <th className="py-2 px-3 text-right">Interest Due</th>
            <th className="py-2 px-3 text-right">Outstanding After</th>
            <th className="py-2 px-3">Status</th>
          </tr>
        </thead>
        <tbody>
          {data.map((row) => (
            <tr key={row.id} className="border-b border-slate-100">
              <td className="py-1.5 px-3 text-xs tabular-nums">{row.installmentNo}</td>
              <td className="py-1.5 px-3 text-xs">{row.cycleCode}</td>
              <td className="py-1.5 px-3 text-right tabular-nums">₹{inr(row.principalDue)}</td>
              <td className="py-1.5 px-3 text-right tabular-nums">₹{inr(row.interestDue)}</td>
              <td className="py-1.5 px-3 text-right tabular-nums">₹{inr(row.principalOutstanding)}</td>
              <td className="py-1.5 px-3">
                <Badge tone={SCHEDULE_STATUS_TONE[row.status] ?? 'neutral'}>{row.status}</Badge>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

/**
 * Submits a RESTRUCTURE/TOPUP request for an existing ACTIVE JCIECCS loan - persists a PENDING
 * JciEccsLoanRequest only (POST /api/jcieccs/loan-requests/restructure|topup). Never calls the admin-only
 * restructure/top-up endpoints directly, never changes loan/schedule/ledger rows itself; a reviewer with
 * JCIECCS_PREPARE (or the legacy COOP_ADMIN/FINANCE_ADMIN/SUPER_ADMIN roles) later approves it, which is
 * what actually executes the change through the existing JciEccsRestructureService.
 */
function JciEccsLoanRequestModal({
  loan,
  requestType,
  onClose,
}: {
  loan: JciEccsLoanResponse
  requestType: 'RESTRUCTURE' | 'TOPUP'
  onClose: () => void
}) {
  const queryClient = useQueryClient()
  const [tenureMonths, setTenureMonths] = useState(String(loan.tenureMonths))
  const [topUpAmount, setTopUpAmount] = useState('')
  const [reason, setReason] = useState('')

  const previewQuery = useQuery({
    queryKey: ['jcieccs-loan-request-preview', requestType, loan.id, tenureMonths, topUpAmount],
    queryFn: async () => {
      const path = requestType === 'RESTRUCTURE' ? '/jcieccs/loan-requests/preview/restructure' : '/jcieccs/loan-requests/preview/topup'
      const response = await apiClient.get<JciEccsLoanPreviewResponse>(path, {
        params: {
          loanId: loan.id,
          requestedTenureMonths: tenureMonths.trim() === '' ? undefined : Number(tenureMonths),
          topUpAmount: requestType === 'TOPUP' ? (topUpAmount.trim() === '' ? undefined : Number(topUpAmount)) : undefined,
        },
      })
      return response.data
    },
  })

  const submitMutation = useMutation({
    mutationFn: async () => {
      if (requestType === 'RESTRUCTURE') {
        return (
          await apiClient.post('/jcieccs/loan-requests/restructure', {
            loanId: loan.id,
            requestedTenureMonths: Number(tenureMonths),
            reason: reason.trim() === '' ? null : reason,
          })
        ).data
      }
      return (
        await apiClient.post('/jcieccs/loan-requests/topup', {
          loanId: loan.id,
          topUpAmount: Number(topUpAmount),
          requestedTenureMonths: Number(tenureMonths),
          reason: reason.trim() === '' ? null : reason,
        })
      ).data
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['jcieccs-loan-requests-mine'] })
      onClose()
    },
  })

  const preview = previewQuery.data
  const canSubmit = preview?.eligible && Number(tenureMonths) > 0 && (requestType === 'RESTRUCTURE' || Number(topUpAmount) > 0)

  return (
    <Modal title={requestType === 'RESTRUCTURE' ? `Request Restructuring - ${loan.loanIssueId}` : `Request Top-up - ${loan.loanIssueId}`} onClose={onClose} maxWidthClassName="max-w-xl">
      <div className="space-y-4">
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {requestType === 'TOPUP' && (
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Top-up Amount</label>
              <input
                type="number"
                min={0}
                step="0.01"
                value={topUpAmount}
                onChange={(e) => setTopUpAmount(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          )}
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Proposed Tenure (months)</label>
            <input
              type="number"
              min={1}
              value={tenureMonths}
              onChange={(e) => setTenureMonths(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason</label>
          <textarea
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            rows={2}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            placeholder="Why do you need this change?"
          />
        </div>

        {previewQuery.isLoading && <p className="text-xs text-slate-400">Loading preview...</p>}
        {previewQuery.isError && <ErrorState message={describeApiError(previewQuery.error, 'Could not load the preview.')} />}
        {preview && !preview.eligible && (
          <div className="rounded-md border border-red-200 bg-red-50 p-3 text-sm text-red-700">{preview.ineligibilityReason}</div>
        )}
        {preview && preview.eligible && <PreviewSummary preview={preview} />}

        {submitMutation.isError && <ErrorState message={describeApiError(submitMutation.error, 'Could not submit the request.')} />}

        <div className="flex gap-2 border-t border-slate-100 pt-3">
          <SecondaryButton onClick={onClose} className="flex-1 justify-center">
            Cancel
          </SecondaryButton>
          <PrimaryButton onClick={() => submitMutation.mutate()} disabled={!canSubmit || submitMutation.isPending} className="flex-1 justify-center">
            {submitMutation.isPending ? 'Submitting...' : 'Submit Request'}
          </PrimaryButton>
        </div>
        <p className="text-[11px] text-slate-400">
          This only submits a request for review - it does not change your active loan, schedule, or payroll deductions until approved.
        </p>
      </div>
    </Modal>
  )
}

export function PreviewSummary({ preview }: { preview: JciEccsLoanPreviewResponse }) {
  return (
    <div className="rounded-md border border-slate-200 bg-slate-50 p-3 text-sm">
      <div className="grid grid-cols-2 gap-x-4 gap-y-1 text-[12px] text-slate-600 sm:grid-cols-3">
        {preview.existingOutstanding != null && (
          <p>
            Existing Outstanding: <span className="font-medium text-slate-800">₹{inr(preview.existingOutstanding)}</span>
          </p>
        )}
        <p>
          Proposed Principal: <span className="font-medium text-slate-800">₹{inr(preview.principal ?? 0)}</span>
        </p>
        <p>
          Tenure: <span className="font-medium text-slate-800">{preview.tenureMonths} mo</span>
        </p>
        <p>
          Interest Rate: <span className="font-medium text-slate-800">{preview.annualInterestRate}%</span>
        </p>
        <p>
          Standard Installment: <span className="font-medium text-slate-800">₹{inr(preview.standardInstallment)}</span>
        </p>
        <p>
          Total Interest: <span className="font-medium text-slate-800">₹{inr(preview.totalInterest ?? 0)}</span>
        </p>
      </div>
      {preview.installments.length > 0 && <InstallmentPreviewTable installments={preview.installments} />}
    </div>
  )
}

function InstallmentPreviewTable({ installments }: { installments: JciEccsLoanInstallmentPreviewResponse[] }) {
  return (
    <div className="mt-3 max-h-48 overflow-auto">
      <table className="w-full text-left text-[11px]">
        <thead className="sticky top-0 bg-slate-50">
          <tr className="text-slate-400">
            <th className="pb-1 pr-2 font-medium">#</th>
            <th className="pb-1 pr-2 font-medium">Principal</th>
            <th className="pb-1 pr-2 font-medium">Interest</th>
            <th className="pb-1 font-medium">Closing Balance</th>
          </tr>
        </thead>
        <tbody>
          {installments.map((row) => (
            <tr key={row.installmentNo} className="border-t border-slate-200">
              <td className="py-1 pr-2 text-slate-700">{row.installmentNo}</td>
              <td className="py-1 pr-2 text-slate-700">₹{inr(row.principalDue)}</td>
              <td className="py-1 pr-2 text-slate-700">₹{inr(row.interestDue)}</td>
              <td className="py-1 text-slate-700">₹{inr(row.closingPrincipal)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
