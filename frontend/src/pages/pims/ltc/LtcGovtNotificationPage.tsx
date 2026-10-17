import { useState } from 'react'
import { Loader2, Plus } from 'lucide-react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import axios from 'axios'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../../components/common/ui'

interface NotificationResponse {
  id: number
  notificationRef: string
  notificationNo: string
  notificationDate: string
  title: string
  issuingAuthority: string
  effectiveFrom: string
  effectiveTo: string | null
  applicability: string | null
  affectedBlockStartYear: number | null
  affectedBlockEndYear: number | null
  originalBlockEndDate: string | null
  extendedUntilDate: string | null
  natureOfRelaxation: string
  documentRef: string | null
  remarks: string | null
  status: string
  submittedBy: number | null
  submittedAt: string | null
  reviewedBy: number | null
  reviewedAt: string | null
  reviewRemarks: string | null
  revokedBy: number | null
  revokedAt: string | null
  revocationRemarks: string | null
  version: number
}

interface SubmitForm {
  notificationNo: string
  notificationDate: string
  title: string
  issuingAuthority: string
  effectiveFrom: string
  effectiveTo: string
  applicability: string
  affectedBlockStartYear: string
  affectedBlockEndYear: string
  originalBlockEndDate: string
  extendedUntilDate: string
  natureOfRelaxation: string
  documentRef: string
  justification: string
}

const STATUS_TONE: Record<string, 'success' | 'warning' | 'neutral' | 'danger'> = {
  DRAFT: 'neutral',
  SUBMITTED: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  SUPERSEDED: 'neutral',
  REVOKED: 'danger',
}

const EMPTY_FORM: SubmitForm = {
  notificationNo: '', notificationDate: '', title: '', issuingAuthority: '',
  effectiveFrom: '', effectiveTo: '', applicability: '', affectedBlockStartYear: '',
  affectedBlockEndYear: '', originalBlockEndDate: '', extendedUntilDate: '',
  natureOfRelaxation: '', documentRef: '', justification: '',
}

export function LtcGovtNotificationPage() {
  const { me } = useAuth()
  const { show: showToast } = useToast()
  const qc = useQueryClient()
  const perms = me?.permissions ?? []

  const canSubmit = perms.includes('LTC_GOVT_NOTIFICATION_SUBMIT')
  const canApprove = perms.includes('LTC_GOVT_NOTIFICATION_APPROVE')

  const [showForm, setShowForm] = useState(false)
  const [form, setForm] = useState<SubmitForm>(EMPTY_FORM)
  const [saving, setSaving] = useState(false)
  const [actionLoading, setActionLoading] = useState<number | null>(null)
  const [reviewRemarks, setReviewRemarks] = useState<Record<number, string>>({})
  const [page, setPage] = useState(0)

  const listQuery = useQuery({
    queryKey: ['ltc-govt-notifications', page],
    queryFn: async () =>
      (await apiClient.get<{ content: NotificationResponse[]; totalElements: number; totalPages: number }>(
        '/v1/ltc/govt-notifications', { params: { page, size: 10 } }
      )).data,
  })

  function fieldChange(key: keyof SubmitForm) {
    return (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
      setForm((f) => ({ ...f, [key]: e.target.value }))
  }

  async function handleSubmit() {
    if (saving) return
    setSaving(true)
    try {
      await apiClient.post('/v1/ltc/govt-notifications', {
        ...form,
        notificationDate: form.notificationDate || undefined,
        effectiveFrom: form.effectiveFrom || undefined,
        effectiveTo: form.effectiveTo || undefined,
        affectedBlockStartYear: form.affectedBlockStartYear ? parseInt(form.affectedBlockStartYear, 10) : undefined,
        affectedBlockEndYear: form.affectedBlockEndYear ? parseInt(form.affectedBlockEndYear, 10) : undefined,
        originalBlockEndDate: form.originalBlockEndDate || undefined,
        extendedUntilDate: form.extendedUntilDate || undefined,
        applicability: form.applicability || undefined,
        documentRef: form.documentRef || undefined,
        remarks: undefined,
      })
      showToast({ message: 'Notification submitted for approval.', tone: 'success' })
      setForm(EMPTY_FORM)
      setShowForm(false)
      qc.invalidateQueries({ queryKey: ['ltc-govt-notifications'] })
    } catch (err) {
      const msg = axios.isAxiosError(err) ? (err.response?.data?.message ?? err.message) : 'Submit failed.'
      showToast({ message: msg, tone: 'error' })
    } finally {
      setSaving(false)
    }
  }

  async function handleAction(id: number, action: 'approve' | 'reject' | 'revoke') {
    if (actionLoading) return
    setActionLoading(id)
    try {
      await apiClient.post(`/v1/ltc/govt-notifications/${id}/${action}`, { remarks: reviewRemarks[id] ?? '' })
      showToast({ message: `Notification ${action}d.`, tone: 'success' })
      setReviewRemarks((r) => { const copy = { ...r }; delete copy[id]; return copy })
      qc.invalidateQueries({ queryKey: ['ltc-govt-notifications'] })
    } catch (err) {
      const msg = axios.isAxiosError(err) ? (err.response?.data?.message ?? err.message) : `${action} failed.`
      showToast({ message: msg, tone: 'error' })
    } finally {
      setActionLoading(null)
    }
  }

  const data = listQuery.data

  return (
    <LtcLayout>
      <PageHeader
        title="Government Rule Administration"
        description="Special government notifications for LTC relaxations and extensions. Normal 4-year block / 2-year sub-block rules are automatic — only capture here when a DoPT / Government order explicitly extends or relaxes those rules."
      />

      {canSubmit && (
        <div className="mb-4">
          <SecondaryButton onClick={() => setShowForm((s) => !s)} className="flex items-center gap-1.5">
            <Plus size={14} />
            {showForm ? 'Cancel' : 'Submit Notification'}
          </SecondaryButton>
        </div>
      )}

      {showForm && (
        <Card className="mb-6">
          <h3 className="mb-4 text-sm font-semibold text-slate-700">New Government Notification</h3>
          <div className="grid gap-4 sm:grid-cols-2">
            {([
              ['notificationNo', 'Notification / Order No.', 'text', true],
              ['notificationDate', 'Notification Date', 'date', true],
              ['title', 'Title / Subject', 'text', true],
              ['issuingAuthority', 'Issuing Authority', 'text', true],
              ['effectiveFrom', 'Effective From', 'date', true],
              ['effectiveTo', 'Effective To', 'date', false],
              ['applicability', 'Applicability', 'text', false],
              ['affectedBlockStartYear', 'Affected Block Start Year', 'number', false],
              ['affectedBlockEndYear', 'Affected Block End Year', 'number', false],
              ['originalBlockEndDate', 'Original Block End Date', 'date', false],
              ['extendedUntilDate', 'Extended Until Date', 'date', false],
              ['documentRef', 'Document Reference / URL', 'text', false],
            ] as [keyof SubmitForm, string, string, boolean][]).map(([key, label, type, required]) => (
              <div key={key} className="flex flex-col gap-1">
                <label className="text-xs font-medium text-slate-600">
                  {label}{required && <span className="ml-0.5 text-red-500">*</span>}
                </label>
                <input
                  type={type}
                  value={form[key]}
                  onChange={fieldChange(key)}
                  className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
                />
              </div>
            ))}
            <div className="flex flex-col gap-1 sm:col-span-2">
              <label className="text-xs font-medium text-slate-600">Nature of Relaxation<span className="ml-0.5 text-red-500">*</span></label>
              <textarea
                value={form.natureOfRelaxation}
                onChange={fieldChange('natureOfRelaxation')}
                rows={3}
                className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
              />
            </div>
            <div className="flex flex-col gap-1 sm:col-span-2">
              <label className="text-xs font-medium text-slate-600">Justification / Notes</label>
              <textarea
                value={form.justification}
                onChange={fieldChange('justification')}
                rows={2}
                className="rounded border border-slate-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30"
              />
            </div>
          </div>
          <div className="mt-4 flex gap-2">
            <button
              onClick={handleSubmit}
              disabled={saving || !form.notificationNo || !form.title || !form.issuingAuthority || !form.natureOfRelaxation || !form.notificationDate || !form.effectiveFrom}
              className="flex items-center gap-1.5 rounded bg-brand-forest px-4 py-2 text-sm font-medium text-white hover:bg-brand-forest/90 disabled:opacity-50"
            >
              {saving && <Loader2 size={14} className="animate-spin" />}
              Submit for Approval
            </button>
          </div>
        </Card>
      )}

      {listQuery.isLoading && <LoadingState label="Loading government notifications…" />}
      {listQuery.isError && <ErrorState message="Failed to load notifications." retry={() => listQuery.refetch()} />}

      {data && data.content.length === 0 && (
        <EmptyState message="No government notifications on record." />
      )}

      {data && data.content.length > 0 && (
        <div className="space-y-3">
          {data.content.map((n) => (
            <Card key={n.id}>
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-xs text-slate-500">{n.notificationRef}</span>
                    <Badge tone={STATUS_TONE[n.status] ?? 'neutral'}>{n.status}</Badge>
                  </div>
                  <p className="mt-1 text-sm font-medium text-slate-800">{n.title}</p>
                  <p className="text-xs text-slate-500">{n.notificationNo} · {n.issuingAuthority} · {n.notificationDate}</p>
                  <p className="mt-1 text-xs text-slate-600">
                    Effective: {n.effectiveFrom}{n.effectiveTo ? ` → ${n.effectiveTo}` : ''}
                  </p>
                  {n.natureOfRelaxation && (
                    <p className="mt-1 text-xs text-slate-600">{n.natureOfRelaxation}</p>
                  )}
                  {n.reviewRemarks && (
                    <p className="mt-1 text-xs text-amber-700">Review: {n.reviewRemarks}</p>
                  )}
                  {n.revocationRemarks && (
                    <p className="mt-1 text-xs text-red-700">Revocation: {n.revocationRemarks}</p>
                  )}
                </div>

                {canApprove && n.status === 'SUBMITTED' && (
                  <div className="flex flex-col gap-2 min-w-[200px]">
                    <input
                      type="text"
                      placeholder="Review remarks"
                      value={reviewRemarks[n.id] ?? ''}
                      onChange={(e) => setReviewRemarks((r) => ({ ...r, [n.id]: e.target.value }))}
                      className="rounded border border-slate-300 px-2 py-1 text-xs focus:outline-none focus:ring-1 focus:ring-brand-forest/30"
                    />
                    <div className="flex gap-2">
                      <button
                        onClick={() => handleAction(n.id, 'approve')}
                        disabled={actionLoading === n.id}
                        className="flex-1 rounded bg-green-600 px-3 py-1 text-xs font-medium text-white hover:bg-green-700 disabled:opacity-50"
                      >
                        {actionLoading === n.id ? <Loader2 size={12} className="animate-spin mx-auto" /> : 'Approve'}
                      </button>
                      <button
                        onClick={() => handleAction(n.id, 'reject')}
                        disabled={actionLoading === n.id}
                        className="flex-1 rounded bg-red-600 px-3 py-1 text-xs font-medium text-white hover:bg-red-700 disabled:opacity-50"
                      >
                        Reject
                      </button>
                    </div>
                  </div>
                )}

                {canApprove && n.status === 'APPROVED' && (
                  <div className="flex flex-col gap-2 min-w-[160px]">
                    <input
                      type="text"
                      placeholder="Revocation reason"
                      value={reviewRemarks[n.id] ?? ''}
                      onChange={(e) => setReviewRemarks((r) => ({ ...r, [n.id]: e.target.value }))}
                      className="rounded border border-slate-300 px-2 py-1 text-xs focus:outline-none focus:ring-1 focus:ring-brand-forest/30"
                    />
                    <button
                      onClick={() => handleAction(n.id, 'revoke')}
                      disabled={actionLoading === n.id}
                      className="rounded border border-red-300 px-3 py-1 text-xs font-medium text-red-700 hover:bg-red-50 disabled:opacity-50"
                    >
                      Revoke
                    </button>
                  </div>
                )}
              </div>
            </Card>
          ))}

          {data.totalPages > 1 && (
            <div className="flex items-center justify-between text-sm text-slate-600">
              <span>Page {page + 1} of {data.totalPages} ({data.totalElements} records)</span>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setPage((p) => Math.max(0, p - 1))} disabled={page === 0}>Previous</SecondaryButton>
                <SecondaryButton onClick={() => setPage((p) => p + 1)} disabled={page >= data.totalPages - 1}>Next</SecondaryButton>
              </div>
            </div>
          )}
        </div>
      )}
    </LtcLayout>
  )
}
