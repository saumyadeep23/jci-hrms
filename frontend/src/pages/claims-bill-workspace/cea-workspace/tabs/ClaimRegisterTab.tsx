import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Download, Printer } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../../../../components/common/ui'
import { describeApiError } from '../../../../lib/apiError'
import type { CeaClaimResponse, CeaClaimStatus, Page, RegionalOfficeResponse } from '../../../../types/api'
import { fetchCeaClaimHistory, fetchCeaRegister } from '../shared/ceaApi'
import { ActionHistoryList } from '../shared/ActionHistoryList'
import { CLAIM_TYPE_LABELS, formatInr, STATUS_TONE } from '../shared/ceaShared'
import { useCeaWorkspace } from '../CeaWorkspaceContext'

const STATUS_OPTIONS: Array<CeaClaimStatus | 'ALL'> = ['ALL', 'SUBMITTED', 'VERIFIED', 'BILL_PASSED', 'DISBURSED', 'REJECTED']

function csvCell(value: string | number | null): string {
  const text = value == null ? '' : String(value)
  return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

function exportRegisterToCsv(rows: CeaClaimResponse[]) {
  const header = [
    'Claim No', 'Employee Code', 'Employee Name', 'Dependent', 'Academic Year', 'Type', 'School', 'Period From', 'Period To',
    'Claimed Amount', 'HR Admissible Amount', 'Finance Sanctioned Amount', 'Bill No', 'Sanction Order No', 'Status',
  ]
  const lines = rows.map((r) =>
    [
      r.claimNo, r.employeeCode, r.fullName, r.dependentName, r.academicYear, CLAIM_TYPE_LABELS[r.claimType], r.schoolName,
      r.periodFrom, r.periodTo, r.claimedAmount, r.claimStatus === 'SUBMITTED' ? '' : r.admissibleAmount,
      r.passedAmount, r.billNo, r.sanctionOrderNo, r.claimStatus,
    ]
      .map(csvCell)
      .join(','),
  )
  const csv = [header.join(','), ...lines].join('\r\n')
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = 'cea-claim-register.csv'
  link.click()
  URL.revokeObjectURL(url)
}

function RegisterLogbookRow({ claim }: { claim: CeaClaimResponse }) {
  const [open, setOpen] = useState(false)
  const historyQuery = useQuery({
    queryKey: ['cea-claim-history', claim.id, 'register'],
    queryFn: () => fetchCeaClaimHistory(claim.id),
    enabled: open,
  })
  return (
    <details className="rounded-md border border-slate-200" onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary className="flex cursor-pointer items-center justify-between gap-3 px-3 py-2 text-xs">
        <span className="font-medium text-slate-700">
          #{claim.claimNo} &middot; {claim.fullName}
        </span>
        <span className="flex items-center gap-2 text-slate-400">
          <Badge tone={STATUS_TONE(claim.claimStatus)}>{claim.claimStatus}</Badge>
        </span>
      </summary>
      <div className="border-t border-slate-100 px-3 py-2">
        <ActionHistoryList entries={historyQuery.data} isLoading={historyQuery.isLoading} dense />
      </div>
    </details>
  )
}

/**
 * Claim Register - the shared official logbook for HR, Finance, and oversight roles: every claim in
 * scope (pending, rejected, sanctioned, payroll-processed), with totals and a print/export surface,
 * plus every claim's complete audit trail underneath as a "Claim-wise Audit Logbook" - all
 * timestamps are IST, labeled explicitly (see ActionHistoryList).
 */
export function ClaimRegisterTab() {
  const { academicYear, setAcademicYear } = useCeaWorkspace()
  const [regionalOfficeId, setRegionalOfficeId] = useState<number | null>(null)
  const [status, setStatus] = useState<CeaClaimStatus | 'ALL'>('ALL')
  const [search, setSearch] = useState('')

  const officesQuery = useQuery({
    queryKey: ['cea-register-offices'],
    queryFn: async () => (await apiClient.get<Page<RegionalOfficeResponse>>('/v1/offices', { params: { size: 200 } })).data.content,
  })

  const registerQuery = useQuery({
    queryKey: ['cea-register', academicYear, regionalOfficeId, status, search],
    queryFn: () =>
      fetchCeaRegister({
        academicYear: academicYear || null,
        regionalOfficeId,
        status: status === 'ALL' ? null : status,
        search: search || null,
      }),
  })

  const claims = registerQuery.data?.claims ?? []

  return (
    <div className="space-y-4">
      <Card>
        <div className="mb-3 flex flex-wrap items-center justify-between gap-3 print:hidden">
          <div>
            <h2 className="text-sm font-semibold text-slate-700">Claim Register</h2>
            <p className="mt-0.5 text-xs text-slate-500">Shared official logbook &middot; claim details and complete action history &middot; HR &amp; Finance.</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <SecondaryButton onClick={() => exportRegisterToCsv(claims)} disabled={claims.length === 0}>
              <Download size={14} /> Export
            </SecondaryButton>
            <SecondaryButton onClick={() => window.print()} disabled={claims.length === 0}>
              <Printer size={14} /> Print
            </SecondaryButton>
          </div>
        </div>

        <div className="mb-4 grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4 print:hidden">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Academic Year</label>
            <input value={academicYear} onChange={(e) => setAcademicYear(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Office</label>
            <select
              value={regionalOfficeId ?? ''}
              onChange={(e) => setRegionalOfficeId(e.target.value ? Number(e.target.value) : null)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">All offices</option>
              {(officesQuery.data ?? []).map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Status</label>
            <select value={status} onChange={(e) => setStatus(e.target.value as CeaClaimStatus | 'ALL')} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
              {STATUS_OPTIONS.map((s) => (
                <option key={s} value={s}>
                  {s === 'ALL' ? 'All statuses' : s}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Search</label>
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Claim, employee, or child..."
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>

        <h3 className="mb-2 text-center text-sm font-bold uppercase tracking-wide text-slate-700">
          Children Education Allowance / Hostel Subsidy Claim Register
        </h3>
        <p className="mb-3 text-center text-xs text-slate-400">Academic year {academicYear || 'All'} &middot; all timestamps shown in Indian Standard Time (IST)</p>

        {registerQuery.isLoading && <LoadingState label="Loading register..." />}
        {registerQuery.isError && <ErrorState message={describeApiError(registerQuery.error, 'Could not load the claim register.')} retry={registerQuery.refetch} />}
        {registerQuery.isSuccess && claims.length === 0 && <EmptyState message="No claims match this filter." />}

        {claims.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[1100px] border-collapse text-xs">
              <thead>
                <tr className="border-b border-slate-300 text-left text-slate-500">
                  <th className="py-2 pr-3">Sl.</th>
                  <th className="py-2 pr-3">Claim / Employee</th>
                  <th className="py-2 pr-3">Child / Type</th>
                  <th className="py-2 pr-3">Period</th>
                  <th className="py-2 pr-3 text-right">Claimed</th>
                  <th className="py-2 pr-3 text-right">HR Admissible</th>
                  <th className="py-2 pr-3 text-right">Finance Sanctioned</th>
                  <th className="py-2 pr-3">Bill / Sanction</th>
                  <th className="py-2 pl-3">Status</th>
                </tr>
              </thead>
              <tbody>
                {claims.map((c, i) => (
                  <tr key={c.id} className="border-b border-slate-100">
                    <td className="py-1.5 pr-3 tabular-nums">{i + 1}</td>
                    <td className="py-1.5 pr-3">
                      <span className="font-medium">#{c.claimNo}</span>
                      <span className="block text-slate-400">{c.employeeCode} · {c.fullName}</span>
                    </td>
                    <td className="py-1.5 pr-3">
                      {c.dependentName}
                      <span className="block text-slate-400">{CLAIM_TYPE_LABELS[c.claimType]}</span>
                    </td>
                    <td className="py-1.5 pr-3">{c.periodFrom} – {c.periodTo}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.claimedAmount)}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{c.claimStatus === 'SUBMITTED' ? 'Pending' : formatInr(c.admissibleAmount)}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{c.passedAmount != null ? formatInr(c.passedAmount) : '—'}</td>
                    <td className="py-1.5 pr-3">
                      {c.billNo ?? '—'}
                      {c.sanctionOrderNo && <span className="block text-slate-400">{c.sanctionOrderNo}</span>}
                    </td>
                    <td className="py-1.5 pl-3">
                      <Badge tone={STATUS_TONE(c.claimStatus)}>{c.claimStatus}</Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t-2 border-slate-400 font-semibold text-slate-700">
                  <td className="py-2 pr-3" colSpan={4}>
                    Total &middot; {registerQuery.data?.totalCount ?? 0} claims
                  </td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatInr(registerQuery.data?.totalClaimedAmount ?? 0)}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatInr(registerQuery.data?.totalAdmissibleAmount ?? 0)}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatInr(registerQuery.data?.totalSanctionedAmount ?? 0)}</td>
                  <td className="py-2 pl-3" colSpan={2}>
                    End of register
                  </td>
                </tr>
              </tfoot>
            </table>
          </div>
        )}
      </Card>

      {claims.length > 0 && (
        <Card>
          <h3 className="mb-1 text-sm font-semibold text-slate-700">Claim-wise Audit Logbook</h3>
          <p className="mb-3 text-xs text-slate-500">Every recorded action &middot; chronological order &middot; Indian Standard Time (UTC+05:30)</p>
          <div className="space-y-2">
            {claims.map((c) => (
              <RegisterLogbookRow key={c.id} claim={c} />
            ))}
          </div>
        </Card>
      )}
    </div>
  )
}
