import { useState } from 'react'
import { Search } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader } from '../../../components/common/ui'
import { formatInstantIST } from '../../../lib/date'

interface LtcAuditEntry {
  eventAt: string
  source: string
  eventType: string
  actorEmployeeCode: string | null
  description: string
  details: string | null
  sourceId: number
}

const SOURCE_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  APPLICATION_ACTION: 'neutral',
  SANCTION: 'success',
  WITHDRAWAL: 'danger',
  SERVICE_BOOK_HANDOFF: 'warning',
  TADA_HANDOFF: 'warning',
}

export function LtcAuditPage() {
  const [applicationIdInput, setApplicationIdInput] = useState('')
  const [applicationId, setApplicationId] = useState<number | null>(null)

  const auditQuery = useQuery({
    queryKey: ['ltc-audit', applicationId],
    queryFn: async () =>
      (await apiClient.get<LtcAuditEntry[]>(`/v1/ltc/audit/${applicationId}`)).data,
    enabled: applicationId !== null,
  })

  function handleSearch() {
    const id = parseInt(applicationIdInput.trim(), 10)
    if (!isNaN(id) && id > 0) {
      setApplicationId(id)
    }
  }

  return (
    <LtcLayout>
      <PageHeader
        title="LTC Audit Trail"
        description="Read-only end-to-end chronological audit trail for an LTC application. Enter the application ID to load its history."
      />

      <Card className="mb-6">
        <div className="flex items-end gap-3">
          <div className="flex flex-col gap-1">
            <label className="text-xs font-medium text-slate-600">Application ID</label>
            <input
              type="number"
              min="1"
              value={applicationIdInput}
              onChange={(e) => setApplicationIdInput(e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && handleSearch()}
              placeholder="Enter numeric application ID"
              className="w-56 rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
            />
          </div>
          <button
            onClick={handleSearch}
            disabled={!applicationIdInput.trim()}
            className="flex items-center gap-1.5 rounded bg-brand-forest px-4 py-1.5 text-sm font-medium text-white hover:bg-brand-forest/90 disabled:opacity-50"
          >
            <Search size={14} />
            Load Trail
          </button>
        </div>
      </Card>

      {auditQuery.isLoading && <LoadingState label="Loading audit trail…" />}
      {auditQuery.isError && (
        <ErrorState
          message="Could not load audit trail. Verify the application ID is correct and you have LTC_AUDIT_VIEW permission."
          retry={() => auditQuery.refetch()}
        />
      )}

      {auditQuery.data && auditQuery.data.length === 0 && (
        <EmptyState message="No audit events found for this application." />
      )}

      {auditQuery.data && auditQuery.data.length > 0 && (
        <Card>
          <h3 className="mb-4 text-sm font-semibold text-slate-700">
            Audit Trail — Application #{applicationId} ({auditQuery.data.length} events)
          </h3>
          <div className="relative space-y-0">
            {auditQuery.data.map((entry, idx) => (
              <div key={idx} className="flex gap-4 border-l-2 border-slate-200 pb-4 pl-4 last:pb-0">
                <div className="flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge tone={SOURCE_TONE[entry.source] ?? 'neutral'}>{entry.eventType}</Badge>
                    <span className="text-xs text-slate-500">{entry.source}</span>
                    {entry.actorEmployeeCode && (
                      <span className="text-xs font-medium text-slate-700">{entry.actorEmployeeCode}</span>
                    )}
                    <span className="ml-auto text-xs text-slate-400">{formatInstantIST(entry.eventAt)}</span>
                  </div>
                  <p className="mt-1 text-sm text-slate-700">{entry.description}</p>
                  {entry.details && (
                    <p className="mt-0.5 text-xs text-slate-500">{entry.details}</p>
                  )}
                </div>
              </div>
            ))}
          </div>
        </Card>
      )}
    </LtcLayout>
  )
}
