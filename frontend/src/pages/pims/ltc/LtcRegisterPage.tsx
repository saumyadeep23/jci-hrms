import { useState } from 'react'
import { Download, Loader2 } from 'lucide-react'
import axios from 'axios'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useToast } from '../../../components/common/ToastProvider'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../../components/common/ui'
import type { Page } from '../../../types/api'

interface LtcRegisterEntry {
  applicationId: number
  applicationRef: string
  employeeCode: string
  employeeName: string
  ltcType: string
  regime: string
  blockStartYear: number
  blockEndYear: number
  carryForward: boolean
  applicationStatus: string
  journeyStartDate: string | null
  journeyEndDate: string | null
  journeyFrom: string | null
  journeyTo: string | null
  submittedAt: string | null
  sanctionRef: string | null
  sanctionedAt: string | null
  withdrawalStatus: string | null
  serviceBookHandoffStatus: string | null
  tadaHandoffStatus: string | null
}

const STATUS_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  UNDER_SCRUTINY: 'warning',
  SANCTIONED: 'success',
  WITHDRAWN: 'danger',
  REJECTED: 'danger',
  CLOSED: 'neutral',
}

export function LtcRegisterPage() {
  const { show: showToast } = useToast()
  const [page, setPage] = useState(0)
  const [employeeCode, setEmployeeCode] = useState('')
  const [status, setStatus] = useState('')
  const [ltcType, setLtcType] = useState('')
  const [exporting, setExporting] = useState(false)

  const registerQuery = useQuery({
    queryKey: ['ltc-register', page, employeeCode, status, ltcType],
    queryFn: async () =>
      (
        await apiClient.get<Page<LtcRegisterEntry>>('/v1/ltc/register', {
          params: {
            page,
            size: 20,
            employeeCode: employeeCode || undefined,
            status: status || undefined,
            ltcType: ltcType || undefined,
          },
        })
      ).data,
  })

  async function handleExport() {
    if (exporting) return
    setExporting(true)
    try {
      const response = await apiClient.get('/v1/ltc/register/export', {
        responseType: 'blob',
        params: {
          employeeCode: employeeCode || undefined,
          status: status || undefined,
          ltcType: ltcType || undefined,
        },
      })
      const url = window.URL.createObjectURL(new Blob([response.data as BlobPart]))
      const a = document.createElement('a')
      a.href = url
      a.download = `ltc-register-${new Date().toISOString().slice(0, 10)}.csv`
      document.body.appendChild(a)
      a.click()
      window.URL.revokeObjectURL(url)
      document.body.removeChild(a)
    } catch (err) {
      const msg = axios.isAxiosError(err) ? (err.response?.data?.message ?? err.message) : 'Export failed.'
      showToast({ message: msg, tone: 'error' })
    } finally {
      setExporting(false)
    }
  }

  const data = registerQuery.data
  const totalPages = data ? Math.ceil(data.totalElements / 20) : 0

  return (
    <LtcLayout>
      <PageHeader
        title="LTC Register"
        description="Searchable register of all LTC applications, sanctions, withdrawals and handoff status."
      />

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div className="flex flex-col gap-1">
            <label className="text-xs font-medium text-slate-600">Employee Code</label>
            <input
              type="text"
              value={employeeCode}
              onChange={(e) => { setEmployeeCode(e.target.value); setPage(0) }}
              placeholder="e.g. EMP-001"
              className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
            />
          </div>
          <div className="flex flex-col gap-1">
            <label className="text-xs font-medium text-slate-600">Status</label>
            <select
              value={status}
              onChange={(e) => { setStatus(e.target.value); setPage(0) }}
              className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
            >
              <option value="">All statuses</option>
              <option value="DRAFT">Draft</option>
              <option value="SUBMITTED">Submitted</option>
              <option value="UNDER_SCRUTINY">Under Scrutiny</option>
              <option value="SANCTIONED">Sanctioned</option>
              <option value="WITHDRAWN">Withdrawn</option>
              <option value="REJECTED">Rejected</option>
              <option value="CLOSED">Closed</option>
            </select>
          </div>
          <div className="flex flex-col gap-1">
            <label className="text-xs font-medium text-slate-600">LTC Type</label>
            <select
              value={ltcType}
              onChange={(e) => { setLtcType(e.target.value); setPage(0) }}
              className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
            >
              <option value="">All types</option>
              <option value="HOME_TOWN">Home Town</option>
              <option value="ALL_INDIA">All India</option>
              <option value="FRESH_RECRUIT">Fresh Recruit</option>
            </select>
          </div>
          <SecondaryButton onClick={handleExport} disabled={exporting} className="ml-auto flex items-center gap-1.5">
            {exporting ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />}
            Export CSV
          </SecondaryButton>
        </div>
      </Card>

      {registerQuery.isLoading && <LoadingState label="Loading register…" />}
      {registerQuery.isError && <ErrorState message="Failed to load LTC register." retry={() => registerQuery.refetch()} />}

      {data && (
        <>
          {data.content.length === 0 ? (
            <EmptyState message="No LTC applications match the current filters." />
          ) : (
            <Card>
              <div className="overflow-x-auto">
                <table className="w-full min-w-[900px] text-sm">
                  <thead>
                    <tr className="border-b border-slate-200 text-left text-xs font-semibold uppercase text-slate-500">
                      <th className="py-2 pr-4">Application Ref</th>
                      <th className="py-2 pr-4">Employee Code</th>
                      <th className="py-2 pr-4">Name</th>
                      <th className="py-2 pr-4">Type</th>
                      <th className="py-2 pr-4">Block</th>
                      <th className="py-2 pr-4">Journey</th>
                      <th className="py-2 pr-4">Status</th>
                      <th className="py-2 pr-4">Sanction Ref</th>
                      <th className="py-2">SB / TA&DA</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.content.map((row) => (
                      <tr key={row.applicationId} className="border-b border-slate-100 hover:bg-slate-50">
                        <td className="py-2 pr-4 font-mono text-xs">{row.applicationRef}</td>
                        <td className="py-2 pr-4">{row.employeeCode}</td>
                        <td className="py-2 pr-4">{row.employeeName}</td>
                        <td className="py-2 pr-4">
                          <span className="text-xs">{row.ltcType?.replace('_', ' ')}</span>
                          {row.carryForward && <span className="ml-1 text-xs text-amber-600">(CF)</span>}
                        </td>
                        <td className="py-2 pr-4 text-xs">{row.blockStartYear}–{row.blockEndYear}</td>
                        <td className="py-2 pr-4 text-xs">
                          {row.journeyFrom && row.journeyTo ? `${row.journeyFrom} → ${row.journeyTo}` : '—'}
                        </td>
                        <td className="py-2 pr-4">
                          <Badge tone={STATUS_TONE[row.applicationStatus] ?? 'neutral'}>{row.applicationStatus}</Badge>
                        </td>
                        <td className="py-2 pr-4 font-mono text-xs">{row.sanctionRef ?? '—'}</td>
                        <td className="py-2 text-xs">
                          <span className={row.serviceBookHandoffStatus === 'COMPLETED' ? 'text-green-600' : 'text-slate-400'}>SB</span>
                          {' / '}
                          <span className={row.tadaHandoffStatus === 'COMPLETED' ? 'text-green-600' : 'text-slate-400'}>TA&DA</span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {totalPages > 1 && (
                <div className="mt-4 flex items-center justify-between text-sm text-slate-600">
                  <span>Page {page + 1} of {totalPages} ({data.totalElements} records)</span>
                  <div className="flex gap-2">
                    <SecondaryButton onClick={() => setPage((p) => Math.max(0, p - 1))} disabled={page === 0}>Previous</SecondaryButton>
                    <SecondaryButton onClick={() => setPage((p) => p + 1)} disabled={page >= totalPages - 1}>Next</SecondaryButton>
                  </div>
                </div>
              )}
            </Card>
          )}
        </>
      )}
    </LtcLayout>
  )
}
