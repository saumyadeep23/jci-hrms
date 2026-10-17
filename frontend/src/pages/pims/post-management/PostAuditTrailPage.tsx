import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  SecondaryButton,
} from '../../../components/common/ui'
import type { Page } from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'

interface AuditLogEntry {
  id: number
  entityName: string
  entityId: number
  action: string
  changedBy: string
  changedAt: string
  snapshotJson: string | null
}

export function PostAuditTrailPage() {
  const [pageIndex, setPageIndex] = useState(0)
  const [entityFilter, setEntityFilter] = useState('PostMaster')

  const auditQuery = useQuery({
    queryKey: ['pm-audit', entityFilter, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<AuditLogEntry>>('/audit-logs', {
          params: {
            entityName: entityFilter || undefined,
            page: pageIndex,
            size: 30,
          },
        })
      ).data,
  })

  const ACTION_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
    CREATE: 'success',
    UPDATE: 'brand' as 'success',
    DELETE: 'danger',
    STATUS_CHANGE: 'warning',
  }

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Audit Trail"
        description="Read-only chronological audit and version history for all post master changes."
      />

      <Card className="mb-4">
        <div className="flex flex-wrap items-center gap-3">
          <label className="text-xs text-slate-500">Entity:</label>
          <select
            value={entityFilter}
            onChange={(e) => { setEntityFilter(e.target.value); setPageIndex(0) }}
            className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
          >
            <option value="PostMaster">Post Master</option>
            <option value="PostCreationRequest">Post Creation Requests</option>
            <option value="PostReconciliationRequest">Reconciliation Requests</option>
            <option value="">All Post Entities</option>
          </select>
        </div>
      </Card>

      <Card>
        {auditQuery.isLoading && <LoadingState label="Loading audit trail..." />}
        {auditQuery.isError && (
          <ErrorState message="Could not load audit trail. Check POST_MASTER_VIEW or POST_REPORT_VIEW permission." />
        )}
        {auditQuery.data?.content.length === 0 && (
          <EmptyState message="No audit records found for this filter." />
        )}

        {(auditQuery.data?.content.length ?? 0) > 0 && (
          <>
            <div className="space-y-2">
              {auditQuery.data!.content.map((entry) => (
                <div key={entry.id} className="rounded-md border border-slate-200 p-3 text-sm">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <Badge tone={ACTION_TONE[entry.action] ?? 'neutral'}>{entry.action}</Badge>
                      <span className="font-medium text-slate-700">{entry.entityName}</span>
                      <span className="text-xs text-slate-400">Internal ID {entry.entityId}</span>
                    </div>
                    <span className="text-xs text-slate-400">{formatInstantIST(entry.changedAt)} IST</span>
                  </div>
                  <p className="mt-0.5 text-xs text-slate-500">
                    Changed by <span className="font-medium">{entry.changedBy}</span>
                  </p>
                  {entry.snapshotJson && (
                    <details className="mt-1">
                      <summary className="cursor-pointer text-xs text-brand-forest hover:underline">
                        View snapshot
                      </summary>
                      <pre className="mt-1 max-h-48 overflow-auto rounded bg-slate-100 p-2 text-xs text-slate-600">
                        {entry.snapshotJson}
                      </pre>
                    </details>
                  )}
                </div>
              ))}
            </div>

            <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {auditQuery.data!.number + 1} of {Math.max(1, auditQuery.data!.totalPages)} ({auditQuery.data!.totalElements} total)
              </span>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setPageIndex((p) => Math.max(0, p - 1))} disabled={auditQuery.data!.first}>
                  Previous
                </SecondaryButton>
                <SecondaryButton onClick={() => setPageIndex((p) => p + 1)} disabled={auditQuery.data!.last}>
                  Next
                </SecondaryButton>
              </div>
            </div>
          </>
        )}
      </Card>
    </PostManagementLayout>
  )
}
