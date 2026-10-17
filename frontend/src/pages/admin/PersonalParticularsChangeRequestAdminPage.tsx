import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import type {
  Page,
  PersonalParticularType,
  PersonalParticularsChangeRequestResponse,
  PersonalParticularsChangeRequestStatus,
  PersonalParticularsSnapshot,
} from '../../types/api'

const STATUS_OPTIONS: PersonalParticularsChangeRequestStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN']
const PARTICULAR_TYPE_OPTIONS: PersonalParticularType[] = ['EWS', 'EX_SERVICEMEN', 'DISABILITY_PARTICULARS', 'RELIGION', 'MOTHER_LANGUAGE']
const PARTICULAR_LABELS: Record<PersonalParticularType, string> = {
  EWS: 'Economically Weaker Section (EWS)',
  EX_SERVICEMEN: 'Ex-Servicemen',
  DISABILITY_PARTICULARS: 'Disability Particulars',
  RELIGION: 'Religion',
  MOTHER_LANGUAGE: 'Mother Language',
}
const BAND_LABELS: Record<string, string> = {
  PCT_40_49: '40% - 49%',
  PCT_50_59: '50% - 59%',
  PCT_60_69: '60% - 69%',
  PCT_70_79: '70% - 79%',
  PCT_80_PLUS: '80% and above',
}

function statusTone(status: PersonalParticularsChangeRequestStatus): 'neutral' | 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'APPROVED':
      return 'success'
    case 'REJECTED':
      return 'danger'
    case 'WITHDRAWN':
      return 'neutral'
    default:
      return 'warning'
  }
}

function snapshotDisplay(particularType: PersonalParticularType, snapshot: PersonalParticularsSnapshot): string {
  switch (particularType) {
    case 'EWS':
      return snapshot.ews ? 'Yes' : 'No'
    case 'EX_SERVICEMEN':
      return snapshot.exServiceman ? 'Yes' : 'No'
    case 'DISABILITY_PARTICULARS':
      if (!snapshot.isPwbd) return 'No'
      return [
        snapshot.disabilityTypeLabel ?? 'Type not recorded',
        snapshot.disabilityPercentage != null ? `${snapshot.disabilityPercentage}%` : null,
        snapshot.disabilityPercentageBand ? `(${BAND_LABELS[snapshot.disabilityPercentageBand]})` : null,
      ]
        .filter(Boolean)
        .join(' - ')
    case 'RELIGION':
      return [snapshot.religionLabel ?? 'Not recorded', snapshot.nationalMinorityClassification ? `(${snapshot.nationalMinorityClassification.replaceAll('_', ' ')})` : null]
        .filter(Boolean)
        .join(' - ')
    case 'MOTHER_LANGUAGE':
      return snapshot.motherLanguageLabel ?? 'Not recorded'
  }
}

/**
 * HR review console for EWS / Ex-Servicemen / Disability
 * Particulars change requests (PIMS Personal Particulars Phase 2) - mirrors
 * CpfDisputeAdminPage's list-then-review-modal shape, simplified to this
 * domain's own PENDING -> APPROVED/REJECTED state machine (no assignment or
 * clarification round trip).
 */
export function PersonalParticularsChangeRequestAdminPage() {
  const [filters, setFilters] = useState<{ requestNumber: string; particularType: PersonalParticularType | ''; status: PersonalParticularsChangeRequestStatus | '' }>({
    requestNumber: '',
    particularType: '',
    status: 'PENDING',
  })
  const [page, setPage] = useState(0)
  const [selectedId, setSelectedId] = useState<number | null>(null)

  const listQuery = useQuery({
    queryKey: ['personal-particulars-change-requests-admin', filters, page],
    queryFn: async () =>
      (
        await apiClient.get<Page<PersonalParticularsChangeRequestResponse>>('/v1/hr/personal-particulars/change-requests', {
          params: {
            requestNumber: filters.requestNumber || undefined,
            particularType: filters.particularType || undefined,
            status: filters.status || undefined,
            page,
            size: 20,
          },
        })
      ).data,
    placeholderData: (previous) => previous,
  })

  function updateFilters(next: typeof filters) {
    setFilters(next)
    setPage(0)
  }

  return (
    <div>
      <PageHeader
        title="Personal Particulars Change Requests"
        description="Review EWS, Ex-Servicemen, and Disability Particulars correction requests raised by employees."
      />

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Request Number</label>
            <input
              value={filters.requestNumber}
              onChange={(e) => updateFilters({ ...filters, requestNumber: e.target.value })}
              placeholder="PPCR-..."
              className="w-44 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Type</label>
            <select
              value={filters.particularType}
              onChange={(e) => updateFilters({ ...filters, particularType: e.target.value as PersonalParticularType | '' })}
              className="w-52 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
            >
              <option value="">All types</option>
              {PARTICULAR_TYPE_OPTIONS.map((t) => (
                <option key={t} value={t}>
                  {PARTICULAR_LABELS[t]}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Status</label>
            <select
              value={filters.status}
              onChange={(e) => updateFilters({ ...filters, status: e.target.value as PersonalParticularsChangeRequestStatus | '' })}
              className="w-44 rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
            >
              <option value="">All statuses</option>
              {STATUS_OPTIONS.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </div>
        </div>
      </Card>

      <Card>
        {listQuery.isLoading && <LoadingState label="Loading requests..." />}
        {listQuery.isError && <ErrorState message="Could not load the change request queue." />}
        {listQuery.data && listQuery.data.content.length === 0 && <EmptyState message="No requests match these filters." />}
        {listQuery.data && listQuery.data.content.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[760px] border-collapse text-sm">
              <thead>
                <tr className="border-b border-slate-200 text-left text-[11px] uppercase tracking-wide text-slate-400">
                  <th className="py-2 pr-3">Request #</th>
                  <th className="py-2 pr-3">Employee</th>
                  <th className="py-2 pr-3">Type</th>
                  <th className="py-2 pr-3">Raised</th>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2 pr-3" />
                </tr>
              </thead>
              <tbody>
                {listQuery.data.content.map((r) => (
                  <tr key={r.id} className="border-b border-slate-100">
                    <td className="py-2 pr-3 font-medium">{r.requestNumber}</td>
                    <td className="py-2 pr-3">{r.employeeName}</td>
                    <td className="py-2 pr-3">{PARTICULAR_LABELS[r.particularType]}</td>
                    <td className="py-2 pr-3 whitespace-nowrap">{formatDate(r.raisedAt, 'dd-MM-yyyy hh:mm a')}</td>
                    <td className="py-2 pr-3">
                      <Badge tone={statusTone(r.status)}>{r.status}</Badge>
                    </td>
                    <td className="py-2 pr-3 text-right">
                      <button type="button" onClick={() => setSelectedId(r.id)} className="text-xs font-medium text-brand-forest hover:underline">
                        Review
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>

            <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {listQuery.data.number + 1} of {Math.max(1, listQuery.data.totalPages)} · {listQuery.data.totalElements} request
                {listQuery.data.totalElements === 1 ? '' : 's'}
              </span>
              <div className="flex items-center gap-2">
                <SecondaryButton onClick={() => setPage((p) => Math.max(0, p - 1))} disabled={listQuery.data.first}>
                  Previous
                </SecondaryButton>
                <SecondaryButton onClick={() => setPage((p) => p + 1)} disabled={listQuery.data.last}>
                  Next
                </SecondaryButton>
              </div>
            </div>
          </div>
        )}
      </Card>

      {selectedId !== null && <ChangeRequestReviewModal requestId={selectedId} onClose={() => setSelectedId(null)} />}
    </div>
  )
}

function ChangeRequestReviewModal({ requestId, onClose }: { requestId: number; onClose: () => void }) {
  const queryClient = useQueryClient()
  const [remarks, setRemarks] = useState('')
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  const detailQuery = useQuery({
    queryKey: ['personal-particulars-change-request-admin-detail', requestId],
    queryFn: async () => (await apiClient.get<PersonalParticularsChangeRequestResponse>(`/v1/hr/personal-particulars/change-requests/${requestId}`)).data,
  })

  function invalidateAfterAction() {
    queryClient.invalidateQueries({ queryKey: ['personal-particulars-change-request-admin-detail', requestId] })
    queryClient.invalidateQueries({ queryKey: ['personal-particulars-change-requests-admin'] })
  }

  const actionMutation = useMutation({
    mutationFn: async ({ path, body }: { path: string; body: Record<string, unknown> }) =>
      (await apiClient.post(`/v1/hr/personal-particulars/change-requests/${requestId}/${path}`, body)).data,
    onSuccess: () => {
      setRemarks('')
      invalidateAfterAction()
    },
    onError: (error) =>
      setErrorMessage(describeApiError(error, 'Could not complete this action - the employee\'s record may have changed since this request was raised.')),
  })

  const request = detailQuery.data

  return (
    <Modal title={request ? `Request ${request.requestNumber}` : 'Loading request...'} onClose={onClose} maxWidthClassName="max-w-2xl">
      {detailQuery.isLoading && <LoadingState label="Loading request..." />}
      {detailQuery.isError && <ErrorState message="Could not load this request." />}

      {request && (
        <div className="space-y-4">
          <div className="grid grid-cols-2 gap-3 text-sm">
            <div>
              <span className="text-xs text-slate-400">Employee</span>
              <div>{request.employeeName}</div>
            </div>
            <div>
              <span className="text-xs text-slate-400">Type</span>
              <div>{PARTICULAR_LABELS[request.particularType]}</div>
            </div>
            <div>
              <span className="text-xs text-slate-400">Status</span>
              <div>
                <Badge tone={statusTone(request.status)}>{request.status}</Badge>
              </div>
            </div>
            <div>
              <span className="text-xs text-slate-400">Raised</span>
              <div>{formatDate(request.raisedAt, 'dd-MM-yyyy hh:mm a')}</div>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div className="rounded-md bg-slate-50 p-3 text-sm">
              <div className="text-xs text-slate-400">Current (authoritative)</div>
              <p className="mt-1">{snapshotDisplay(request.particularType, request.currentSnapshot)}</p>
            </div>
            <div className="rounded-md border border-amber-100 bg-amber-50 p-3 text-sm">
              <div className="text-xs text-amber-600">Requested</div>
              <p className="mt-1">{snapshotDisplay(request.particularType, request.requestedValues)}</p>
            </div>
          </div>

          <div className="rounded-md bg-slate-50 p-3 text-sm">
            <div className="text-xs text-slate-400">Employee's reason</div>
            <p className="mt-1 whitespace-pre-wrap">{request.reason}</p>
            {request.attachmentOriginalFilename && (
              <div className="mt-2 text-xs text-slate-500">Attachment: {request.attachmentOriginalFilename}</div>
            )}
          </div>

          {request.reviewRemarks && (
            <div className="rounded-md border border-slate-100 p-3 text-sm">
              <div className="text-xs text-slate-400">HR remarks</div>
              <p className="mt-1 whitespace-pre-wrap">{request.reviewRemarks}</p>
            </div>
          )}

          {request.status === 'PENDING' && (
            <div className="space-y-2 border-t border-slate-100 pt-3">
              <label className="mb-1 block text-xs font-medium text-slate-600">Remarks</label>
              <textarea
                value={remarks}
                onChange={(e) => setRemarks(e.target.value)}
                rows={3}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none"
                placeholder="Optional for approval, recommended for rejection..."
              />
              {errorMessage && <p className="text-xs text-red-600">{errorMessage}</p>}
              <div className="flex flex-wrap gap-2">
                <PrimaryButton
                  onClick={() => actionMutation.mutate({ path: 'approve', body: { remarks, expectedVersion: request.version } })}
                  disabled={actionMutation.isPending}
                >
                  Approve
                </PrimaryButton>
                <SecondaryButton
                  onClick={() => actionMutation.mutate({ path: 'reject', body: { remarks, expectedVersion: request.version } })}
                  disabled={actionMutation.isPending}
                  className="border-rose-200 text-rose-700 hover:bg-rose-50"
                >
                  Reject
                </SecondaryButton>
              </div>
            </div>
          )}
        </div>
      )}
    </Modal>
  )
}
