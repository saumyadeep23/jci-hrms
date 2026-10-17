import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { LIFECYCLE_LABEL, type PersonalFileDocument, type PersonalFileVersion } from '../../types/personalFile'

/**
 * e-Personal File documents of one employee with the P2 version lifecycle. Every button is driven by the server-computed `capabilities`; the backend re-authorises each call,
 * so a stale or forged capability can never grant anything. A pending replacement is shown next to - never instead of - the still-current version.
 */
export function PersonalFileDocumentsPanel({ employeeId }: { employeeId: number }) {
  const base = `/v1/employees/${employeeId}/personal-file`
  const qc = useQueryClient()
  const [error, setError] = useState<string | null>(null)
  const [historyOf, setHistoryOf] = useState<PersonalFileDocument | null>(null)
  const [uploadFor, setUploadFor] = useState<PersonalFileDocument | null>(null)
  const [rejecting, setRejecting] = useState<PersonalFileDocument | null>(null)
  const docs = useQuery({ queryKey: ['epf', employeeId], queryFn: async () => (await apiClient.get<PersonalFileDocument[]>(base)).data })

  const refresh = () => { qc.invalidateQueries({ queryKey: ['epf', employeeId] }); qc.invalidateQueries({ queryKey: ['epf-history'] }) }
  const fail = (e: unknown) => { setError(describeApiError(e, 'The request could not be completed.')); refresh() }   // a conflict means the server state moved on: reload it
  const verify = useMutation({ mutationFn: async (d: PersonalFileDocument) => apiClient.post(`${base}/${d.id}/verify`, { expectedVersion: d.entityVersion }), onSuccess: () => { setError(null); refresh() }, onError: fail })
  const reject = useMutation({
    mutationFn: async (v: { doc: PersonalFileDocument; reason: string }) => apiClient.post(`${base}/${v.doc.id}/reject`, { expectedVersion: v.doc.entityVersion, reason: v.reason }),
    onSuccess: () => { setError(null); setRejecting(null); refresh() }, onError: fail,
  })
  const replace = useMutation({
    mutationFn: async (v: { doc: PersonalFileDocument; file: File; documentDate: string; effectiveDate: string }) => {
      const form = new FormData()
      form.append('file', v.file); form.append('expectedVersion', String(v.doc.entityVersion))
      const acknowledgement = await apiClient.post<{ acknowledgementId: string }>(`${base}/privacy-notice/acknowledgements`, null, { params: { source: 'REPLACEMENT' } })
      form.append('privacyAcknowledgementId', acknowledgement.data.acknowledgementId)
      if (v.documentDate) form.append('documentDate', v.documentDate)
      if (v.effectiveDate) form.append('effectiveDate', v.effectiveDate)
      return apiClient.post(`${base}/${v.doc.id}/replacements`, form)
    },
    onSuccess: () => { setError(null); setUploadFor(null); refresh() }, onError: fail,
  })
  const fetchContent = async (d: PersonalFileDocument, action: 'preview' | 'download') => {
    try {
      const res = await apiClient.get<Blob>(`${base}/${d.id}/${action}`, { responseType: 'blob' })
      const url = URL.createObjectURL(res.data)
      if (action === 'preview') window.open(url, '_blank', 'noopener')
      else { const a = document.createElement('a'); a.href = url; a.download = d.originalFilename ?? 'document'; a.click() }
      setTimeout(() => URL.revokeObjectURL(url), 60_000)
    } catch (e) { setError(describeApiError(e, 'The document content is not available to you.')) }
  }

  if (docs.isLoading) return <LoadingState />
  if (docs.isError || !docs.data) return <ErrorState message="Could not load the e-Personal File documents." />
  const chains = groupByChain(docs.data)
  if (chains.length === 0) return <EmptyState message="No documents are visible to you in this e-Personal File." />

  return (
    <div className="space-y-4">
      {error && <p role="alert" className="rounded bg-red-50 p-2 text-sm text-red-700">{error}</p>}
      {chains.map((versions) => {
        const head = versions[0]
        return (
          <Card key={head.logicalDocumentId ?? head.id}>
            <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-base font-semibold text-slate-800">{head.title ?? head.documentTypeName}</h3>
              <span className="text-xs text-slate-500">{head.documentTypeName}</span>
            </div>
            {head.replacementPending && <p className="mb-2 rounded bg-amber-50 p-2 text-sm text-amber-800">A replacement is awaiting verification. The previous verified version remains the current document until it is verified.</p>}
            <ul className="divide-y divide-slate-100">
              {versions.map((d) => {
                const state = LIFECYCLE_LABEL[d.lifecycleState]
                const c = d.capabilities
                return (
                  <li key={d.id} className="flex flex-wrap items-center gap-2 py-2" data-testid={`epf-version-${d.id}`}>
                    <span className="text-sm font-medium text-slate-700">Version {d.versionNumber ?? '—'}</span>
                    <Badge tone={state.tone}>{state.label}</Badge>
                    <span className="text-xs text-slate-500">{d.originalFilename ?? 'file'} · uploaded {d.uploadedAt.slice(0, 10)}</span>
                    <span className="ml-auto flex flex-wrap gap-2">
                      {c.canPreview && <SecondaryButton onClick={() => fetchContent(d, 'preview')}>Preview</SecondaryButton>}
                      {c.canDownload && <SecondaryButton onClick={() => fetchContent(d, 'download')}>Download</SecondaryButton>}
                      {c.canVerify && <PrimaryButton disabled={verify.isPending} onClick={() => verify.mutate(d)}>Verify</PrimaryButton>}
                      {c.canReject && <SecondaryButton disabled={reject.isPending} onClick={() => setRejecting(d)}>Reject</SecondaryButton>}
                      {c.canUploadReplacement && <SecondaryButton onClick={() => setUploadFor(d)}>Upload New Version</SecondaryButton>}
                      {c.canViewVersionHistory && <SecondaryButton onClick={() => setHistoryOf(d)}>Version History</SecondaryButton>}
                    </span>
                  </li>
                )
              })}
            </ul>
            {rejecting && versions.some((v) => v.id === rejecting.id) && <RejectForm busy={reject.isPending} onCancel={() => setRejecting(null)} onSubmit={(reason) => reject.mutate({ doc: rejecting, reason })} />}
            {uploadFor && versions.some((v) => v.id === uploadFor.id) && <ReplacementForm base={base} busy={replace.isPending} onCancel={() => setUploadFor(null)} onSubmit={(file, documentDate, effectiveDate) => replace.mutate({ doc: uploadFor, file, documentDate, effectiveDate })} />}
            {historyOf && versions.some((v) => v.id === historyOf.id) && <VersionHistory base={base} doc={historyOf} onClose={() => setHistoryOf(null)} />}
          </Card>
        )
      })}
    </div>
  )
}

/** Newest version first inside each logical document; the chain order itself follows the server's (uploadedAt DESC) order. */
function groupByChain(docs: PersonalFileDocument[]): PersonalFileDocument[][] {
  const groups = new Map<string, PersonalFileDocument[]>()
  for (const d of docs) {
    const key = d.logicalDocumentId ?? `single-${d.id}`
    groups.set(key, [...(groups.get(key) ?? []), d])
  }
  return [...groups.values()].map((g) => [...g].sort((a, b) => (b.versionNumber ?? 0) - (a.versionNumber ?? 0)))
}

function RejectForm({ busy, onCancel, onSubmit }: { busy: boolean; onCancel: () => void; onSubmit: (reason: string) => void }) {
  const [reason, setReason] = useState('')
  return (
    <div className="mt-3 flex flex-col gap-2 sm:flex-row">
      <input aria-label="Rejection reason" className="flex-1 rounded border border-slate-300 p-2" maxLength={1000} placeholder="Reason for rejection (required)" value={reason} onChange={(e) => setReason(e.target.value)} />
      <SecondaryButton disabled={!reason.trim() || busy} onClick={() => onSubmit(reason.trim())}>Confirm rejection</SecondaryButton>
      <SecondaryButton onClick={onCancel}>Cancel</SecondaryButton>
    </div>
  )
}

function ReplacementForm({ base, busy, onCancel, onSubmit }: { base: string; busy: boolean; onCancel: () => void; onSubmit: (file: File, documentDate: string, effectiveDate: string) => void }) {
  const [file, setFile] = useState<File | null>(null)
  const [documentDate, setDocumentDate] = useState('')
  const [effectiveDate, setEffectiveDate] = useState('')
  const [accepted, setAccepted] = useState(false)
  const notice = useQuery({ queryKey: ['epf-privacy-notice', base], queryFn: async () => (await apiClient.get<{ version: string; noticeText: string; contactText: string }>(`${base}/privacy-notice`)).data })
  return (
    <div className="mt-3 space-y-2 rounded border border-slate-200 p-3">
      <p className="text-sm text-slate-600">The new version is stored separately and stays pending until it is verified; the current version is not replaced until then.</p>
      {notice.isLoading && <p className="text-sm text-slate-500">Loading privacy notice…</p>}
      {notice.isError && <p role="alert" className="text-sm text-red-700">The privacy notice is unavailable, so a new version cannot be submitted.</p>}
      {notice.data && <label className="block rounded bg-slate-50 p-2 text-sm text-slate-700"><span className="block font-medium">Privacy notice · {notice.data.version}</span><span className="block mt-1">{notice.data.noticeText}</span><span className="block mt-1 text-xs">{notice.data.contactText}</span><span className="mt-2 flex gap-2"><input aria-label="Accept privacy notice" type="checkbox" checked={accepted} onChange={(e) => setAccepted(e.target.checked)} /> I have read and acknowledge this notice.</span></label>}
      <label className="block text-sm">New version file<input aria-label="New version file" type="file" accept="application/pdf,image/jpeg,image/png" className="mt-1 block w-full" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></label>
      <div className="grid gap-2 sm:grid-cols-2">
        <label className="block text-sm">Document date<input aria-label="Document date" type="date" className="mt-1 w-full rounded border border-slate-300 p-2" value={documentDate} onChange={(e) => setDocumentDate(e.target.value)} /></label>
        <label className="block text-sm">Effective date<input aria-label="Effective date" type="date" className="mt-1 w-full rounded border border-slate-300 p-2" value={effectiveDate} onChange={(e) => setEffectiveDate(e.target.value)} /></label>
      </div>
      <div className="flex gap-2">
        <PrimaryButton disabled={!file || !accepted || !notice.data || busy} onClick={() => file && onSubmit(file, documentDate, effectiveDate)}>Submit new version</PrimaryButton>
        <SecondaryButton onClick={onCancel}>Cancel</SecondaryButton>
      </div>
    </div>
  )
}

function VersionHistory({ base, doc, onClose }: { base: string; doc: PersonalFileDocument; onClose: () => void }) {
  const history = useQuery({ queryKey: ['epf-history', doc.id], queryFn: async () => (await apiClient.get<PersonalFileVersion[]>(`${base}/${doc.id}/versions`)).data })
  return (
    <div className="mt-3 rounded border border-slate-200 bg-slate-50 p-3" aria-label="Version history">
      <div className="mb-2 flex items-center justify-between"><h4 className="text-sm font-semibold text-slate-800">Version history</h4><SecondaryButton onClick={onClose}>Close</SecondaryButton></div>
      {history.isLoading && <LoadingState />}
      {history.isError && <ErrorState message="Version history is not available to you." />}
      {history.data && (
        <ol className="space-y-2">
          {history.data.map((v) => {
            const state = LIFECYCLE_LABEL[v.lifecycleState]
            return (
              <li key={v.id} className="text-sm" data-testid={`epf-history-${v.versionNumber}`}>
                <span className="font-medium">Version {v.versionNumber}</span> <Badge tone={state.tone}>{state.label}</Badge>
                <span className="ml-2 text-xs text-slate-500">uploaded {v.uploadedAt.slice(0, 10)}{v.uploadedByEmployeeCode ? ` by ${v.uploadedByEmployeeCode}` : ''}</span>
                {v.decidedAt && <span className="ml-2 text-xs text-slate-500">decided {v.decidedAt.slice(0, 10)}{v.decidedByEmployeeCode ? ` by ${v.decidedByEmployeeCode}` : ''}</span>}
                {v.decisionRemarks && <p className="text-xs text-slate-600">Remarks: {v.decisionRemarks}</p>}
              </li>
            )
          })}
        </ol>
      )}
    </div>
  )
}
