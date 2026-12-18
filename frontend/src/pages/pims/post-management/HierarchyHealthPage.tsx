import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle, ChevronDown, ChevronRight, RefreshCw, Shuffle } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  ErrorState,
  LoadingState,
  PageHeader,
  SecondaryButton,
} from '../../../components/common/ui'
import type {
  PostHierarchyDiagnosticsResponse,
  PostHierarchyIssue,
  PostHierarchyIssueCode,
  PostHierarchyPreviewResponse,
} from '../../../types/api'
import { formatInstantIST } from '../../../lib/date'

const ISSUE_TONE: Record<PostHierarchyIssueCode, 'danger' | 'warning' | 'neutral'> = {
  CYCLE_DETECTED: 'danger',
  HOO_HAS_PARENT: 'danger',
  SELF_REFERENCE_OP: 'danger',
  SELF_REFERENCE_ADMIN: 'danger',
  SELF_REFERENCE_ACCEPT: 'danger',
  MISSING_OP_REPORTING: 'warning',
  CURRENT_POSTING_NOT_RESOLVED: 'danger',
  ABOLISHED_TARGET: 'warning',
  INACTIVE_TARGET: 'neutral',
  VACANT_TARGET: 'neutral',
}

const ISSUE_LABEL: Record<PostHierarchyIssueCode, string> = {
  CYCLE_DETECTED: 'Cycle Detected',
  HOO_HAS_PARENT: 'HoO Has Parent',
  SELF_REFERENCE_OP: 'Self-Ref (Op)',
  SELF_REFERENCE_ADMIN: 'Self-Ref (Admin)',
  SELF_REFERENCE_ACCEPT: 'Self-Ref (Accept)',
  MISSING_OP_REPORTING: 'Missing Op. Reporting',
  CURRENT_POSTING_NOT_RESOLVED: 'Posting Not Resolved',
  ABOLISHED_TARGET: 'Abolished Target',
  INACTIVE_TARGET: 'Inactive Target',
  VACANT_TARGET: 'Vacant Target',
}

export function HierarchyHealthPage() {
  const [previewRequestId, setPreviewRequestId] = useState<number | null>(null)
  const [previewInput, setPreviewInput] = useState('')

  const diagQuery = useQuery({
    queryKey: ['hierarchy-diagnostics'],
    queryFn: async () =>
      (await apiClient.get<PostHierarchyDiagnosticsResponse>('/v1/post-management/hierarchy/diagnostics')).data,
  })

  const previewQuery = useQuery({
    queryKey: ['hierarchy-preview', previewRequestId],
    queryFn: async () =>
      (
        await apiClient.get<PostHierarchyPreviewResponse>(
          `/v1/post-management/hierarchy/preview/${previewRequestId}`,
        )
      ).data,
    enabled: previewRequestId !== null,
  })

  function loadPreview() {
    const id = parseInt(previewInput.trim(), 10)
    if (!isNaN(id) && id > 0) {
      setPreviewRequestId(id)
    }
  }

  const d = diagQuery.data

  return (
    <PostManagementLayout>
      <PageHeader
        title="Hierarchy Health"
        description="Read-only scan of active posts for hierarchy integrity issues. Re-runs on each page load."
      />

      {/* Diagnostics section */}
      <Card className="mb-6">
        <div className="mb-3 flex items-center justify-between">
          <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">
            Hierarchy Diagnostics Scan
          </p>
          <SecondaryButton
            onClick={() => diagQuery.refetch()}
            disabled={diagQuery.isFetching}
            className="flex items-center gap-1.5 py-1 text-xs"
          >
            <RefreshCw size={12} className={diagQuery.isFetching ? 'animate-spin' : ''} />
            Refresh
          </SecondaryButton>
        </div>

        {diagQuery.isLoading && <LoadingState label="Running diagnostics scan…" />}
        {diagQuery.isError && (
          <ErrorState message="Could not run diagnostics scan. Check POST_REQUEST_VIEW permission." />
        )}

        {d && (
          <>
            <div className="mb-4 flex flex-wrap gap-3 text-sm">
              <Metric label="Posts Scanned" value={d.totalActiveScanned} />
              <Metric
                label="Issues Found"
                value={d.issueCount}
                tone={d.issueCount === 0 ? 'success' : d.issueCount > 5 ? 'danger' : 'warning'}
              />
              <span className="self-end text-xs text-slate-400">
                Scanned {formatInstantIST(d.scannedAt)} IST
              </span>
            </div>

            {d.issueCount === 0 && (
              <div className="flex items-center gap-2 rounded-md border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-700">
                <CheckCircle size={16} />
                All {d.totalActiveScanned} active posts have a clean hierarchy.
              </div>
            )}

            {d.issueCount > 0 && (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[700px] border-collapse text-sm">
                  <thead>
                    <tr className="border-b border-slate-200 text-left text-xs text-slate-500">
                      <th className="py-1.5 pr-3">Severity</th>
                      <th className="py-1.5 pr-3">Post Code</th>
                      <th className="py-1.5 pr-3">Post Title</th>
                      <th className="py-1.5 pr-3">Issue</th>
                      <th className="py-1.5 pr-3">Detail</th>
                      <th className="py-1.5 pr-3">Related Post</th>
                    </tr>
                  </thead>
                  <tbody>
                    {d.issues.map((issue, idx) => (
                      <IssueRow key={idx} issue={issue} />
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </Card>

      {/* Hierarchy impact preview section */}
      <Card>
        <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
          Request Hierarchy Impact Preview
        </p>
        <p className="mb-3 text-xs text-slate-500">
          Enter a Post Creation / Identity Change request ID to preview the hierarchy impact of that
          request. This is an immutable snapshot — it reflects what was submitted, not any subsequent
          hierarchy changes.
        </p>
        <div className="mb-4 flex gap-2">
          <input
            value={previewInput}
            onChange={(e) => setPreviewInput(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && loadPreview()}
            placeholder="Request ID (numeric)"
            className="w-48 rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            type="number"
            min={1}
            aria-label="Request ID for preview"
          />
          <SecondaryButton
            onClick={loadPreview}
            disabled={previewQuery.isFetching || !previewInput.trim()}
          >
            Preview
          </SecondaryButton>
        </div>

        {previewQuery.isLoading && <LoadingState label="Loading preview…" />}
        {previewQuery.isError && (
          <ErrorState message="Could not load preview. Check that the request ID exists and you have POST_REQUEST_VIEW permission." />
        )}
        {previewQuery.data && <HierarchyPreviewPanel preview={previewQuery.data} />}
      </Card>
    </PostManagementLayout>
  )
}

function IssueRow({ issue }: { issue: PostHierarchyIssue }) {
  const tone = ISSUE_TONE[issue.issueCode]
  return (
    <tr className="border-b border-slate-100 hover:bg-slate-50">
      <td className="py-1.5 pr-3">
        <Badge tone={tone}>{ISSUE_LABEL[issue.issueCode]}</Badge>
      </td>
      <td className="py-1.5 pr-3 font-mono text-xs">{issue.postCode}</td>
      <td className="py-1.5 pr-3 text-slate-700">{issue.title}</td>
      <td className="py-1.5 pr-3">
        <Badge tone={tone}>{issue.issueCode}</Badge>
      </td>
      <td className="py-1.5 pr-3 text-xs text-slate-500">{issue.detail}</td>
      <td className="py-1.5 pr-3 font-mono text-xs text-slate-500">
        {issue.relatedPostTitle ?? '—'}
      </td>
    </tr>
  )
}

function HierarchyPreviewPanel({ preview }: { preview: PostHierarchyPreviewResponse }) {
  const [descendantsOpen, setDescendantsOpen] = useState(false)

  return (
    <div className="space-y-4">
      {/* Request info */}
      <div className="rounded-md border border-slate-200 bg-slate-50 p-3 text-sm">
        <div className="flex flex-wrap gap-4">
          <LabelValue label="Request" value={preview.requestNumber} mono />
          <LabelValue label="Type" value={preview.requestType} />
          <LabelValue label="Status" value={preview.requestStatus} />
          {preview.subjectPostCode && (
            <LabelValue label="Subject Post" value={preview.subjectPostCode} mono />
          )}
        </div>
      </div>

      {/* Immutability notice */}
      <div className="flex items-start gap-2 rounded-md border border-amber-200 bg-amber-50 p-3 text-xs text-amber-700">
        <AlertTriangle size={13} className="mt-0.5 shrink-0" />
        <span>
          This preview is an <strong>immutable snapshot</strong> of the proposed hierarchy links as
          submitted. It does not reflect hierarchy changes made after submission. Leave route
          snapshots and APAR records already initiated are not affected.
        </span>
      </div>

      {/* Hierarchy delta */}
      <div className="grid gap-4 sm:grid-cols-2">
        <HierarchyColumn
          label="Current Hierarchy"
          op={{ id: preview.currentOpReportingPostId, title: preview.currentOpReportingPostTitle }}
          admin={{ id: preview.currentAdminReportingPostId, title: preview.currentAdminReportingPostTitle }}
          accept={{ id: preview.currentAcceptingPostId, title: preview.currentAcceptingPostTitle }}
        />
        <HierarchyColumn
          label="Proposed Hierarchy"
          highlight
          op={{ id: preview.proposedOpReportingPostId, title: preview.proposedOpReportingPostTitle }}
          admin={{ id: preview.proposedAdminReportingPostId, title: preview.proposedAdminReportingPostTitle }}
          accept={{ id: preview.proposedAcceptingPostId, title: preview.proposedAcceptingPostTitle }}
        />
      </div>

      {/* Incumbent */}
      <div className="text-sm">
        <span className="font-medium text-slate-700">Incumbent: </span>
        {preview.hasActiveIncumbent ? (
          <span className="font-mono text-xs text-slate-600">{preview.incumbentEmployeeCode}</span>
        ) : (
          <span className="text-slate-400">Post is vacant (no active substantive incumbent)</span>
        )}
      </div>

      {/* Affected descendants */}
      {preview.affectedDescendantCount > 0 && (
        <div>
          <button
            type="button"
            onClick={() => setDescendantsOpen((v) => !v)}
            className="flex items-center gap-1 text-sm font-medium text-slate-700 hover:text-brand-forest"
          >
            {descendantsOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
            {preview.affectedDescendantCount} direct operational reporting{' '}
            {preview.affectedDescendantCount === 1 ? 'child' : 'children'} (future routing
            affected)
          </button>
          {descendantsOpen && (
            <ul className="mt-2 space-y-1 pl-4">
              {preview.affectedDescendants.map((p) => (
                <li key={p.postId} className="text-sm text-slate-600">
                  <span className="font-mono text-xs">{p.postCode}</span> — {p.title}
                </li>
              ))}
              {preview.affectedDescendantCount > preview.affectedDescendants.length && (
                <li className="text-xs text-slate-400">
                  … and {preview.affectedDescendantCount - preview.affectedDescendants.length} more
                </li>
              )}
            </ul>
          )}
        </div>
      )}

      {/* Routing warnings */}
      {preview.routingImpactWarnings.length > 0 && (
        <div className="space-y-2">
          {preview.routingImpactWarnings.map((w, i) => (
            <div
              key={i}
              className="flex items-start gap-2 rounded-md border border-blue-200 bg-blue-50 p-2.5 text-xs text-blue-700"
            >
              <Shuffle size={12} className="mt-0.5 shrink-0" />
              {w}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function HierarchyColumn({
  label,
  op,
  admin,
  accept,
  highlight,
}: {
  label: string
  op: { id: number | null; title: string | null }
  admin: { id: number | null; title: string | null }
  accept: { id: number | null; title: string | null }
  highlight?: boolean
}) {
  return (
    <div
      className={`rounded-md border p-3 text-sm ${
        highlight ? 'border-brand-forest/30 bg-brand-forest/5' : 'border-slate-200 bg-slate-50'
      }`}
    >
      <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">{label}</p>
      <LabelValue label="Op. Reporting" value={op.title ?? '—'} />
      <LabelValue label="Admin Reporting" value={admin.title ?? '—'} />
      <LabelValue label="Accepting Auth." value={accept.title ?? '—'} />
    </div>
  )
}

function Metric({
  label,
  value,
  tone,
}: {
  label: string
  value: number
  tone?: 'success' | 'warning' | 'danger'
}) {
  const colors: Record<string, string> = {
    success: 'text-emerald-700',
    warning: 'text-amber-700',
    danger: 'text-red-700',
  }
  return (
    <div className="flex flex-col">
      <span className="text-xs text-slate-500">{label}</span>
      <span className={`text-2xl font-semibold ${tone ? colors[tone] : 'text-slate-800'}`}>
        {value}
      </span>
    </div>
  )
}

function LabelValue({ label, value, mono }: { label: string; value: string; mono?: boolean }) {
  return (
    <div className="mb-1 flex items-baseline gap-1.5">
      <span className="text-xs text-slate-400 shrink-0">{label}:</span>
      <span className={`text-xs ${mono ? 'font-mono' : ''} text-slate-700`}>{value}</span>
    </div>
  )
}
