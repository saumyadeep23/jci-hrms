import { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { Modal } from '../../components/common/Modal'
import { DatePicker } from '../../components/common/DatePicker'
import { MedicalDraftGenerationPanel } from './MedicalDraftGenerationPanel'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  PrimaryButton,
  SecondaryButton,
} from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate, formatInstantIST } from '../../lib/date'
import type {
  DependentResponse,
  MedicalClaimAdmissibilityLineResponse,
  MedicalClaimBillLineRequest,
  MedicalClaimBillLineResponse,
  MedicalClaimDocumentIdentifyRequest,
  MedicalClaimDocumentResponse,
  MedicalClaimDocumentType,
  MedicalClaimResponse,
  MedicalClaimSubmissionResponse,
  MedicalClaimTreatmentEpisodeRequest,
  MedicalRateCategory,
  MedicalReimbursementClaimStatus,
} from '../../types/api'

function portalBase(employeeCode: string): string {
  return `/v1/medical-claims/portal/employee/${employeeCode}`
}

const EDITABLE_STATUSES: MedicalReimbursementClaimStatus[] = ['DRAFT']

const CATEGORIES: MedicalRateCategory[] = ['CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES']
const DOCUMENT_TYPES: MedicalClaimDocumentType[] = [
  'PRESCRIPTION', 'CONSULTATION_RECEIPT', 'PHARMACY_INVOICE', 'DIAGNOSTIC_INVOICE', 'HOSPITAL_BILL',
  'DISCHARGE_SUMMARY', 'REFERRAL', 'ESTIMATE_COUNSELLING', 'DECLARATION', 'CERTIFICATE', 'OTHER',
]

const inputClass = 'mt-1 block w-full min-w-0 rounded-md border border-slate-300 bg-white px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30'

function statusTone(status: MedicalReimbursementClaimStatus): 'neutral' | 'success' | 'warning' | 'danger' | 'brand' {
  switch (status) {
    case 'APPROVED_BY_FINANCE': return 'success'
    case 'SUBMITTED':
    case 'VERIFIED_BY_HR': return 'brand'
    case 'REJECTED': return 'danger'
    default: return 'neutral'
  }
}

// ---- Treatment episode + beneficiary panel --------------------------------

interface EpisodeFormState {
  treatmentDescription: string
  illnessLocation: string
  treatmentStartDate: string
  treatmentCompletionDate: string
  continuingTreatment: boolean
}

function episodeFormFrom(claim: MedicalClaimResponse): EpisodeFormState {
  return {
    treatmentDescription: claim.treatmentDescription ?? '',
    illnessLocation: claim.illnessLocation ?? '',
    treatmentStartDate: claim.treatmentStartDate ?? '',
    treatmentCompletionDate: claim.treatmentCompletionDate ?? '',
    continuingTreatment: claim.continuingTreatment,
  }
}

function TreatmentEpisodePanel({ employeeCode, claim, editable, onSaved, onDirtyChange, saveTriggerRef }: {
  employeeCode: string
  claim: MedicalClaimResponse
  editable: boolean
  onSaved: () => void
  onDirtyChange?: (dirty: boolean) => void
  saveTriggerRef?: React.MutableRefObject<(() => Promise<unknown>) | null>
}) {
  const { show } = useToast()
  const base = portalBase(employeeCode)
  const [form, setForm] = useState<EpisodeFormState>(episodeFormFrom(claim))
  const [dirty, setDirty] = useState(false)

  function markDirty() {
    setDirty(true)
    onDirtyChange?.(true)
  }

  const saveMutation = useMutation({
    mutationFn: async () => (await apiClient.patch<MedicalClaimResponse>(`${base}/claims/${claim.id}/treatment-episode`, {
      treatmentDescription: form.treatmentDescription.trim() || null,
      illnessLocation: form.illnessLocation.trim() || null,
      treatmentStartDate: form.treatmentStartDate || null,
      treatmentCompletionDate: form.treatmentCompletionDate || null,
      continuingTreatment: form.continuingTreatment,
    } satisfies MedicalClaimTreatmentEpisodeRequest)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Treatment episode saved.' }); setDirty(false); onDirtyChange?.(false); onSaved() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not save the treatment episode.') }),
  })

  if (saveTriggerRef) {
    saveTriggerRef.current = dirty ? () => saveMutation.mutateAsync() : null
  }

  return (
    <section aria-label="Treatment Episode">
      <h2 className="text-lg font-semibold text-slate-800">Treatment Episode</h2>
      <p className="mt-1 text-sm text-slate-500">Describe the illness/treatment this claim covers. This is frozen into the claim's permanent record at submission.</p>
      <div className="mt-4 grid gap-4 sm:grid-cols-2">
        <label className="text-sm font-medium text-slate-700 sm:col-span-2">Treatment Description
          <textarea rows={2} disabled={!editable} className={inputClass} value={form.treatmentDescription}
            onChange={(e) => { setForm({ ...form, treatmentDescription: e.target.value }); markDirty() }} />
        </label>
        <label className="text-sm font-medium text-slate-700">Place of Treatment
          <input disabled={!editable} className={inputClass} value={form.illnessLocation}
            onChange={(e) => { setForm({ ...form, illnessLocation: e.target.value }); markDirty() }} />
        </label>
        <label className="text-sm font-medium text-slate-700">Treatment Start Date
          <DatePicker value={form.treatmentStartDate} onChange={(v) => { setForm({ ...form, treatmentStartDate: v }); markDirty() }} disabled={!editable} />
        </label>
        <label className="text-sm font-medium text-slate-700">Treatment Completion Date
          <DatePicker value={form.treatmentCompletionDate} onChange={(v) => { setForm({ ...form, treatmentCompletionDate: v }); markDirty() }} disabled={!editable || form.continuingTreatment} />
        </label>
        <label className="flex items-center gap-2 self-end pb-2 text-sm font-medium text-slate-700">
          <input type="checkbox" className="h-4 w-4 accent-brand-forest" disabled={!editable} checked={form.continuingTreatment}
            onChange={(e) => { setForm({ ...form, continuingTreatment: e.target.checked, treatmentCompletionDate: e.target.checked ? '' : form.treatmentCompletionDate }); markDirty() }} />
          Treatment is still continuing
        </label>
      </div>
      {editable && (
        <div className="mt-3">
          <PrimaryButton disabled={!dirty || saveMutation.isPending} onClick={() => saveMutation.mutate()}>Save Treatment Episode</PrimaryButton>
        </div>
      )}
    </section>
  )
}

// ---- Bill lines panel -------------------------------------------------------

interface LineFormState {
  category: MedicalRateCategory
  itemCode: string
  itemName: string
  providerName: string
  serviceDate: string
  claimedAmount: string
  quantity: string
  unit: string
  remarks: string
}

function emptyLineForm(): LineFormState {
  return { category: 'CONSULTATION', itemCode: '', itemName: '', providerName: '', serviceDate: '', claimedAmount: '', quantity: '', unit: '', remarks: '' }
}

function lineFormFrom(line: MedicalClaimBillLineResponse): LineFormState {
  return {
    category: line.category, itemCode: line.itemCode ?? '', itemName: line.itemName, providerName: line.providerName ?? '',
    serviceDate: line.serviceDate ?? '', claimedAmount: String(line.claimedAmount), quantity: line.quantity != null ? String(line.quantity) : '',
    unit: line.unit ?? '', remarks: line.remarks ?? '',
  }
}

function linePayload(f: LineFormState): MedicalClaimBillLineRequest {
  return {
    category: f.category, itemCode: f.itemCode.trim() || null, itemName: f.itemName.trim(), providerName: f.providerName.trim() || null,
    serviceDate: f.serviceDate || null, claimedAmount: Number(f.claimedAmount), quantity: f.quantity.trim() ? Number(f.quantity) : null,
    unit: f.unit.trim() || null, remarks: f.remarks.trim() || null,
  }
}

function BillLinesPanel({ employeeCode, claimId, documents, editable, onChanged }: {
  employeeCode: string
  claimId: number
  documents: MedicalClaimDocumentResponse[]
  editable: boolean
  onChanged: () => void
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)
  const linesKey = ['medical-claim-lines', employeeCode, claimId]

  const linesQuery = useQuery({
    queryKey: linesKey,
    queryFn: async () => (await apiClient.get<MedicalClaimBillLineResponse[]>(`${base}/claims/${claimId}/bill-lines`)).data,
  })
  const lines = linesQuery.data ?? []

  const [form, setForm] = useState<LineFormState>(emptyLineForm())
  const [editingLineId, setEditingLineId] = useState<number | null>(null)
  const [linkDocId, setLinkDocId] = useState<Record<number, string>>({})

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: linesKey })
    onChanged()
  }

  const addMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimBillLineResponse>(`${base}/claims/${claimId}/bill-lines`, linePayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Expense line added.' }); setForm(emptyLineForm()); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not add the expense line.') }),
  })
  const updateMutation = useMutation({
    mutationFn: async (lineId: number) => (await apiClient.put<MedicalClaimBillLineResponse>(`${base}/claims/${claimId}/bill-lines/${lineId}`, linePayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Expense line updated.' }); setForm(emptyLineForm()); setEditingLineId(null); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not update the expense line.') }),
  })
  const removeMutation = useMutation({
    mutationFn: async (lineId: number) => apiClient.delete(`${base}/claims/${claimId}/bill-lines/${lineId}`),
    onSuccess: () => { show({ tone: 'success', message: 'Expense line removed.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the expense line.') }),
  })
  const linkMutation = useMutation({
    mutationFn: async (lineId: number) => (await apiClient.post<MedicalClaimBillLineResponse>(
      `${base}/claims/${claimId}/bill-lines/${lineId}/documents`, { claimDocumentId: Number(linkDocId[lineId]), pageStart: null, pageEnd: null },
    )).data,
    onSuccess: () => { show({ tone: 'success', message: 'Document linked to this expense line.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not link the document - it may already be claimed on another line.') }),
  })
  const unlinkMutation = useMutation({
    mutationFn: async ({ lineId, linkId }: { lineId: number; linkId: number }) =>
      (await apiClient.delete<MedicalClaimBillLineResponse>(`${base}/claims/${claimId}/bill-lines/${lineId}/documents/${linkId}`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Document unlinked.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not unlink the document.') }),
  })

  const busy = addMutation.isPending || updateMutation.isPending || removeMutation.isPending

  function startEdit(line: MedicalClaimBillLineResponse) {
    setEditingLineId(line.id)
    setForm(lineFormFrom(line))
  }
  function cancelEdit() {
    setEditingLineId(null)
    setForm(emptyLineForm())
  }

  const requiredFilled = Boolean(form.itemName.trim() && form.claimedAmount.trim() && Number(form.claimedAmount) > 0)
  const total = lines.reduce((sum, l) => sum + l.claimedAmount, 0)
  const identifiedDocs = documents.filter((d) => d.identificationStatus === 'IDENTIFIED')

  return (
    <section aria-label="Itemized Expenses">
      <h2 className="text-lg font-semibold text-slate-800">Itemized Expenses</h2>
      <p className="mt-1 text-sm text-slate-500">Add every expense (consultation, investigation, medicine, accommodation, etc.) as its own line, then link the supporting document(s) you identified below.</p>

      {linesQuery.isLoading && <LoadingState label="Loading expense lines…" />}
      {linesQuery.isError && <ErrorState message="Could not load expense lines for this claim." />}
      {!linesQuery.isLoading && lines.length === 0 && <EmptyState message="No expense lines added yet." />}

      <div className="mt-4 space-y-3">
        {lines.map((line) => (
          <article key={line.id} className="rounded-lg bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-medium">{line.itemName} <span className="text-xs text-slate-500">({line.category})</span></h3>
              {editable && (
                <div className="flex flex-wrap gap-1">
                  <SecondaryButton disabled={busy} onClick={() => startEdit(line)}>Edit</SecondaryButton>
                  <SecondaryButton disabled={busy} onClick={() => removeMutation.mutate(line.id)}>Remove</SecondaryButton>
                </div>
              )}
            </div>
            <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
              <div><dt className="text-xs text-slate-500">Service Date</dt><dd>{line.serviceDate ? formatDate(line.serviceDate) : 'Not set'}</dd></div>
              <div><dt className="text-xs text-slate-500">Provider</dt><dd>{line.providerName ?? '-'}</dd></div>
              <div><dt className="text-xs text-slate-500">Claimed Amount</dt><dd className="font-semibold">₹{line.claimedAmount.toFixed(2)}</dd></div>
              <div><dt className="text-xs text-slate-500">Quantity / Unit</dt><dd>{line.quantity ?? '-'} {line.unit ?? ''}</dd></div>
            </dl>
            <div className="mt-3">
              <p className="text-xs font-medium text-slate-500">Linked documents</p>
              {line.linkedDocuments.length === 0 && <p className="text-xs text-slate-400">None linked yet.</p>}
              <ul className="mt-1 space-y-1">
                {line.linkedDocuments.map((ld) => {
                  const doc = documents.find((d) => d.id === ld.claimDocumentId)
                  return (
                    <li key={ld.id} className="flex items-center justify-between gap-2 text-xs">
                      <span>{doc?.originalFilename ?? `Document ${ld.claimDocumentId}`} ({ld.documentType})</span>
                      {editable && <SecondaryButton onClick={() => unlinkMutation.mutate({ lineId: line.id, linkId: ld.id })}>Unlink</SecondaryButton>}
                    </li>
                  )
                })}
              </ul>
              {editable && (
                <div className="mt-2 flex flex-wrap items-center gap-2">
                  <select className="rounded-md border border-slate-300 px-2 py-1 text-xs" value={linkDocId[line.id] ?? ''}
                    onChange={(e) => setLinkDocId({ ...linkDocId, [line.id]: e.target.value })}>
                    <option value="">Select an identified document to link</option>
                    {identifiedDocs.map((d) => <option key={d.id} value={d.id}>{d.originalFilename ?? `Document ${d.id}`} ({d.documentType})</option>)}
                  </select>
                  <SecondaryButton disabled={!linkDocId[line.id] || linkMutation.isPending} onClick={() => linkMutation.mutate(line.id)}>Link</SecondaryButton>
                </div>
              )}
            </div>
          </article>
        ))}
      </div>

      {lines.length > 0 && <p className="mt-3 text-sm font-semibold text-slate-700">Total claimed: ₹{total.toFixed(2)}</p>}

      {editable && (
        <div className="mt-6 rounded-lg border border-slate-200 p-4">
          <h3 className="font-medium text-slate-700">{editingLineId ? 'Edit Expense Line' : 'Add Expense Line'}</h3>
          <div className="mt-3 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <label className="text-sm font-medium text-slate-700">Category
              <select className={inputClass} value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value as MedicalRateCategory })}>
                {CATEGORIES.map((c) => <option key={c} value={c}>{c}</option>)}
              </select>
            </label>
            <label className="text-sm font-medium text-slate-700">Item / Test / Procedure Name *
              <input className={inputClass} value={form.itemName} onChange={(e) => setForm({ ...form, itemName: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Item Code (if known)
              <input className={inputClass} value={form.itemCode} onChange={(e) => setForm({ ...form, itemCode: e.target.value })}
                placeholder="Leave blank if you don't know the rate-master code" />
            </label>
            <label className="text-sm font-medium text-slate-700">Provider / Hospital / Lab
              <input className={inputClass} value={form.providerName} onChange={(e) => setForm({ ...form, providerName: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Service Date
              <DatePicker value={form.serviceDate} onChange={(v) => setForm({ ...form, serviceDate: v })} />
              <span className="mt-1 block text-xs font-normal text-slate-500">Required to match an admissible rate - leaving it blank will mark this line unresolved.</span>
            </label>
            <label className="text-sm font-medium text-slate-700">Claimed Amount *
              <input type="number" min={0} step={0.01} className={inputClass} value={form.claimedAmount} onChange={(e) => setForm({ ...form, claimedAmount: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Quantity
              <input type="number" min={0} step={1} className={inputClass} value={form.quantity} onChange={(e) => setForm({ ...form, quantity: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Unit
              <input className={inputClass} value={form.unit} onChange={(e) => setForm({ ...form, unit: e.target.value })} placeholder="e.g. per day, per test" />
            </label>
            <label className="text-sm font-medium text-slate-700 sm:col-span-2 lg:col-span-3">Remarks
              <textarea rows={2} className={inputClass} value={form.remarks} onChange={(e) => setForm({ ...form, remarks: e.target.value })} />
            </label>
          </div>
          <div className="mt-4 flex gap-2">
            <PrimaryButton disabled={!requiredFilled || busy} onClick={() => (editingLineId ? updateMutation.mutate(editingLineId) : addMutation.mutate())}>
              {editingLineId ? 'Save Changes' : '+ Add Expense Line'}
            </PrimaryButton>
            {editingLineId && <SecondaryButton disabled={busy} onClick={cancelEdit}>Cancel edit</SecondaryButton>}
          </div>
        </div>
      )}
    </section>
  )
}

// ---- Documents & identification panel --------------------------------------

interface IdentifyFormState {
  documentType: MedicalClaimDocumentType
  pageStart: string
  pageEnd: string
  providerName: string
  documentDate: string
  invoiceNumber: string
  amount: string
}

function emptyIdentifyForm(): IdentifyFormState {
  return { documentType: 'PHARMACY_INVOICE', pageStart: '', pageEnd: '', providerName: '', documentDate: '', invoiceNumber: '', amount: '' }
}

function DocumentsPanel({ employeeCode, claimId, editable, onChanged }: {
  employeeCode: string
  claimId: number
  editable: boolean
  onChanged: (docs: MedicalClaimDocumentResponse[]) => void
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)
  const docsKey = ['medical-claim-documents', employeeCode, claimId]

  const docsQuery = useQuery({
    queryKey: docsKey,
    queryFn: async () => {
      const data = (await apiClient.get<MedicalClaimDocumentResponse[]>(`${base}/claims/${claimId}/documents`)).data
      onChanged(data)
      return data
    },
  })
  const documents = docsQuery.data ?? []

  const [uploadForm, setUploadForm] = useState<{ documentType: MedicalClaimDocumentType; pageStart: string; pageEnd: string }>({
    documentType: 'PHARMACY_INVOICE', pageStart: '', pageEnd: '',
  })
  const [identifyingDocId, setIdentifyingDocId] = useState<number | null>(null)
  const [identifyForm, setIdentifyForm] = useState<IdentifyFormState>(emptyIdentifyForm())

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: docsKey })
  }

  const uploadMutation = useMutation({
    mutationFn: async (file: File) => {
      const formData = new FormData()
      formData.append('file', file)
      formData.append('documentType', uploadForm.documentType)
      if (uploadForm.pageStart.trim()) formData.append('pageStart', uploadForm.pageStart.trim())
      if (uploadForm.pageEnd.trim()) formData.append('pageEnd', uploadForm.pageEnd.trim())
      return (await apiClient.post<MedicalClaimDocumentResponse>(`${base}/claims/${claimId}/documents`, formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
      })).data
    },
    onSuccess: () => { show({ tone: 'success', message: 'Document uploaded. Identify it below so it can be linked to an expense line.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not upload the document.') }),
  })

  const identifyMutation = useMutation({
    mutationFn: async (documentId: number) => (await apiClient.post<MedicalClaimDocumentResponse>(
      `${base}/claims/${claimId}/documents/${documentId}/identify`,
      {
        documentType: identifyForm.documentType,
        pageStart: identifyForm.pageStart.trim() ? Number(identifyForm.pageStart) : null,
        pageEnd: identifyForm.pageEnd.trim() ? Number(identifyForm.pageEnd) : null,
        providerName: identifyForm.providerName.trim() || null,
        documentDate: identifyForm.documentDate || null,
        invoiceNumber: identifyForm.invoiceNumber.trim() || null,
        amount: identifyForm.amount.trim() ? Number(identifyForm.amount) : null,
      } satisfies MedicalClaimDocumentIdentifyRequest,
    )).data,
    onSuccess: () => { show({ tone: 'success', message: 'Document identified.' }); setIdentifyingDocId(null); setIdentifyForm(emptyIdentifyForm()); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not identify the document - it may be a duplicate of one already on file.') }),
  })

  const removeMutation = useMutation({
    mutationFn: async (documentId: number) => apiClient.delete(`${base}/claims/${claimId}/documents/${documentId}`),
    onSuccess: () => { show({ tone: 'success', message: 'Document removed.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the document.') }),
  })

  async function downloadDocument(documentId: number, filename: string | null) {
    try {
      const response = await apiClient.get<Blob>(`${base}/claims/${claimId}/documents/${documentId}/download`, { responseType: 'blob' })
      const url = URL.createObjectURL(response.data)
      const link = document.createElement('a')
      link.href = url
      link.download = filename ?? 'document'
      link.click()
      URL.revokeObjectURL(url)
    } catch (err) {
      show({ tone: 'error', message: describeApiError(err, 'Could not download the document.') })
    }
  }

  function startIdentify(doc: MedicalClaimDocumentResponse) {
    setIdentifyingDocId(doc.id)
    setIdentifyForm({
      documentType: doc.documentType,
      pageStart: doc.pageStart != null ? String(doc.pageStart) : '',
      pageEnd: doc.pageEnd != null ? String(doc.pageEnd) : '',
      providerName: doc.extractedProviderName ?? doc.providerName ?? '',
      documentDate: doc.extractedDocumentDate ?? doc.documentDate ?? '',
      invoiceNumber: doc.extractedInvoiceNumber ?? doc.invoiceNumber ?? '',
      amount: doc.extractedAmount != null ? String(doc.extractedAmount) : doc.amount != null ? String(doc.amount) : '',
    })
  }

  return (
    <section aria-label="Upload and Identify Evidence">
      <h2 className="text-lg font-semibold text-slate-800">Upload and Identify Evidence</h2>
      <p className="mt-1 text-sm text-slate-500">
        Upload each prescription, invoice, or bill. For a combined multi-page packet, upload it once and set the page range that
        covers one invoice/document - a multi-page invoice stays as a single document, even across pages. Then identify each
        document (provider, date, invoice number, amount) so it can be linked to the matching expense line below.
      </p>

      {docsQuery.isLoading && <LoadingState label="Loading documents…" />}
      {docsQuery.isError && <ErrorState message="Could not load documents for this claim." />}
      {!docsQuery.isLoading && documents.length === 0 && <EmptyState message="No documents uploaded yet." />}

      <div className="mt-4 space-y-3">
        {documents.map((doc) => (
          <article key={doc.id} className="rounded-lg bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h3 className="font-medium">{doc.originalFilename ?? `Document ${doc.id}`}</h3>
                <p className="text-xs text-slate-500">
                  {doc.documentType} {doc.pageStart != null ? `· pages ${doc.pageStart}-${doc.pageEnd ?? doc.pageStart}` : ''}
                  {' · uploaded '}{formatInstantIST(doc.uploadedAt)}
                </p>
              </div>
              <Badge tone={doc.identificationStatus === 'IDENTIFIED' ? 'success' : 'warning'}>
                {doc.identificationStatus === 'IDENTIFIED' ? 'Identified' : 'Pending identification'}
              </Badge>
            </div>
            {doc.extractionStatus !== 'NOT_ATTEMPTED' && (
              <p className="mt-2 text-xs text-slate-500">
                Automatic extraction: {doc.extractionStatus === 'UNAVAILABLE' ? 'not available for this document type - please enter the details manually below.'
                  : doc.extractionStatus === 'LOW_CONFIDENCE' ? 'low confidence - please verify every field below before identifying.'
                  : 'extracted - please verify before identifying.'}
              </p>
            )}
            {doc.identificationStatus === 'IDENTIFIED' && (
              <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
                <div><dt className="text-xs text-slate-500">Provider</dt><dd>{doc.providerName ?? '-'}</dd></div>
                <div><dt className="text-xs text-slate-500">Document Date</dt><dd>{doc.documentDate ? formatDate(doc.documentDate) : '-'}</dd></div>
                <div><dt className="text-xs text-slate-500">Invoice No.</dt><dd>{doc.invoiceNumber ?? '-'}</dd></div>
                <div><dt className="text-xs text-slate-500">Amount</dt><dd>{doc.amount != null ? `₹${doc.amount.toFixed(2)}` : '-'}</dd></div>
              </dl>
            )}
            <div className="mt-3 flex flex-wrap gap-2">
              <SecondaryButton onClick={() => downloadDocument(doc.id, doc.originalFilename)}>Download</SecondaryButton>
              {editable && <SecondaryButton onClick={() => startIdentify(doc)}>{doc.identificationStatus === 'IDENTIFIED' ? 'Re-identify' : 'Identify'}</SecondaryButton>}
              {editable && <SecondaryButton onClick={() => removeMutation.mutate(doc.id)}>Remove</SecondaryButton>}
            </div>
            {editable && identifyingDocId === doc.id && (
              <div className="mt-3 rounded-md border border-slate-200 bg-white p-3">
                <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                  <label className="text-xs font-medium text-slate-600">Document Type
                    <select className={inputClass} value={identifyForm.documentType}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, documentType: e.target.value as MedicalClaimDocumentType })}>
                      {DOCUMENT_TYPES.map((t) => <option key={t} value={t}>{t.replace(/_/g, ' ')}</option>)}
                    </select>
                  </label>
                  <label className="text-xs font-medium text-slate-600">Page Start
                    <input type="number" min={1} className={inputClass} value={identifyForm.pageStart}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, pageStart: e.target.value })} />
                  </label>
                  <label className="text-xs font-medium text-slate-600">Page End
                    <input type="number" min={1} className={inputClass} value={identifyForm.pageEnd}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, pageEnd: e.target.value })} />
                  </label>
                  <label className="text-xs font-medium text-slate-600">Provider / Issuer
                    <input className={inputClass} value={identifyForm.providerName}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, providerName: e.target.value })} />
                  </label>
                  <label className="text-xs font-medium text-slate-600">Document / Invoice Date
                    <DatePicker value={identifyForm.documentDate} onChange={(v) => setIdentifyForm({ ...identifyForm, documentDate: v })} />
                  </label>
                  <label className="text-xs font-medium text-slate-600">Invoice Number
                    <input className={inputClass} value={identifyForm.invoiceNumber}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, invoiceNumber: e.target.value })} />
                  </label>
                  <label className="text-xs font-medium text-slate-600">Amount
                    <input type="number" min={0} step={0.01} className={inputClass} value={identifyForm.amount}
                      onChange={(e) => setIdentifyForm({ ...identifyForm, amount: e.target.value })} />
                  </label>
                </div>
                <div className="mt-3 flex gap-2">
                  <PrimaryButton disabled={identifyMutation.isPending} onClick={() => identifyMutation.mutate(doc.id)}>Save Identification</PrimaryButton>
                  <SecondaryButton onClick={() => { setIdentifyingDocId(null); setIdentifyForm(emptyIdentifyForm()) }}>Cancel</SecondaryButton>
                </div>
              </div>
            )}
          </article>
        ))}
      </div>

      {editable && (
        <div className="mt-6 rounded-lg border border-slate-200 p-4">
          <h3 className="font-medium text-slate-700">Upload a Document</h3>
          <div className="mt-3 grid gap-3 sm:grid-cols-3">
            <label className="text-sm font-medium text-slate-700">Document Type
              <select className={inputClass} value={uploadForm.documentType} onChange={(e) => setUploadForm({ ...uploadForm, documentType: e.target.value as MedicalClaimDocumentType })}>
                {DOCUMENT_TYPES.map((t) => <option key={t} value={t}>{t.replace(/_/g, ' ')}</option>)}
              </select>
            </label>
            <label className="text-sm font-medium text-slate-700">Page Start (for a combined packet)
              <input type="number" min={1} className={inputClass} value={uploadForm.pageStart} onChange={(e) => setUploadForm({ ...uploadForm, pageStart: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Page End
              <input type="number" min={1} className={inputClass} value={uploadForm.pageEnd} onChange={(e) => setUploadForm({ ...uploadForm, pageEnd: e.target.value })} />
            </label>
          </div>
          <label className="mt-3 block">
            <input type="file" disabled={uploadMutation.isPending}
              onChange={(e) => { const file = e.target.files?.[0]; if (file) uploadMutation.mutate(file); e.target.value = '' }} />
          </label>
        </div>
      )}
    </section>
  )
}

// ---- Admissibility + submission history panel ------------------------------

function admissibilityLabel(status: MedicalClaimAdmissibilityLineResponse['status']): string {
  switch (status) {
    case 'MATCHED': return 'Matched to an active rate'
    case 'NO_RATE_MASTER_MATCH': return 'No matching rate found - unresolved'
    case 'UNRESOLVED_NO_ITEM_CODE': return 'No item code - unresolved'
    case 'UNRESOLVED_NO_SERVICE_DATE': return 'No service date - unresolved'
    default: return status
  }
}

function SubmissionHistoryPanel({ employeeCode, claimId }: { employeeCode: string; claimId: number }) {
  const base = portalBase(employeeCode)
  const [viewingVersion, setViewingVersion] = useState<number | null>(null)

  const historyQuery = useQuery({
    queryKey: ['medical-claim-submissions', employeeCode, claimId],
    queryFn: async () => (await apiClient.get<MedicalClaimSubmissionResponse[]>(`${base}/claims/${claimId}/submissions`)).data,
  })
  const submissions = historyQuery.data ?? []

  const admissibilityQuery = useQuery({
    queryKey: ['medical-claim-admissibility', employeeCode, claimId, viewingVersion],
    queryFn: async () => (await apiClient.get<MedicalClaimAdmissibilityLineResponse[]>(
      viewingVersion != null ? `${base}/claims/${claimId}/submissions/${viewingVersion}/admissibility` : `${base}/claims/${claimId}/admissibility`,
    )).data,
    enabled: submissions.length > 0,
  })

  async function downloadPrint(version?: number) {
    const url = version != null ? `${base}/claims/${claimId}/submissions/${version}/print` : `${base}/claims/${claimId}/print`
    const response = await apiClient.get<Blob>(url, { responseType: 'blob' })
    const blobUrl = URL.createObjectURL(response.data)
    const link = document.createElement('a')
    link.href = blobUrl
    link.download = `medical-claim-${claimId}${version != null ? `-v${version}` : ''}.pdf`
    link.click()
    URL.revokeObjectURL(blobUrl)
  }

  if (submissions.length === 0) return null

  return (
    <section aria-label="Submission History and Admissibility">
      <h2 className="text-lg font-semibold text-slate-800">Submitted Versions &amp; Admissibility</h2>
      <p className="mt-1 text-sm text-slate-500">
        Each submission freezes the claim as it stood at that moment - editing and resubmitting creates a new version without
        altering the earlier one. Admissibility ceiling/allowed figures below are a reference calculation only; Bill Section and
        Finance may apply a reasoned override for good cause.
      </p>
      <div className="mt-3 space-y-2">
        {submissions.map((s) => (
          <div key={s.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md bg-slate-50 p-3 text-sm">
            <span>Version {s.version} · submitted {formatInstantIST(s.submittedAt)} by {s.submittedByEmployeeCode} · ₹{s.totalClaimedAmount.toFixed(2)}</span>
            <div className="flex gap-2">
              <SecondaryButton onClick={() => setViewingVersion(s.version)}>View Admissibility</SecondaryButton>
              <SecondaryButton onClick={() => downloadPrint(s.version)}>Print This Version</SecondaryButton>
            </div>
          </div>
        ))}
      </div>

      {viewingVersion != null && (
        <div className="mt-4">
          <h3 className="font-medium text-slate-700">Admissibility — Version {viewingVersion}</h3>
          {admissibilityQuery.isLoading && <LoadingState label="Loading…" />}
          {admissibilityQuery.isError && <ErrorState message="Could not load the admissibility breakdown." />}
          <div className="mt-2 space-y-2">
            {(admissibilityQuery.data ?? []).map((line) => (
              <div key={line.id} className="rounded-md border border-slate-200 p-3 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-medium">{line.itemName}</span>
                  <Badge tone={line.status === 'MATCHED' ? 'success' : 'warning'}>{admissibilityLabel(line.status)}</Badge>
                </div>
                <dl className="mt-2 grid gap-2 text-xs sm:grid-cols-4">
                  <div><dt className="text-slate-500">Claimed</dt><dd>₹{line.claimedAmount.toFixed(2)}</dd></div>
                  <div><dt className="text-slate-500">Reference Ceiling</dt><dd>{line.ceilingAmount != null ? `₹${line.ceilingAmount.toFixed(2)}` : 'Unresolved'}</dd></div>
                  <div><dt className="text-slate-500">Reference Allowed</dt><dd>{line.allowedAmount != null ? `₹${line.allowedAmount.toFixed(2)}` : 'Unresolved'}</dd></div>
                  <div><dt className="text-slate-500">HR-Decided Amount</dt><dd>{line.hrAllowedAmount != null ? `₹${line.hrAllowedAmount.toFixed(2)}` : 'Not yet decided'}</dd></div>
                </dl>
                {line.hrDecisionReason && <p className="mt-1 text-xs text-slate-500">HR reason: {line.hrDecisionReason} ({line.hrDecidedByEmployeeCode})</p>}
              </div>
            ))}
          </div>
        </div>
      )}
    </section>
  )
}

// ---- Confirm submit modal ---------------------------------------------------

function ConfirmSubmitModal({ claim, onClose, onConfirm, isPending }: {
  claim: MedicalClaimResponse
  onClose: () => void
  onConfirm: () => void
  isPending: boolean
}) {
  return (
    <Modal title={`Submit Claim ${claim.claimNumber}`} onClose={onClose} maxWidthClassName="max-w-md">
      <p className="text-sm text-slate-600">
        Once submitted, this exact version of the treatment episode, beneficiary, and expense lines is frozen for Bill Section's
        review. You can keep editing the live claim and resubmit later, which creates a new version, but the version you submit
        now stays available in Submitted Versions above regardless of later edits.
      </p>
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Back</SecondaryButton>
        <PrimaryButton disabled={isPending} onClick={onConfirm}>Confirm Submission</PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Main page ---------------------------------------------------------------

/**
 * MED-11: employee self-service Medical Bill Workspace - create a draft claim, record the
 * treatment episode and beneficiary, upload/identify evidence, add itemized expenses, submit, and
 * review submitted versions and their admissibility/print artifacts.
 */
export function MyMedicalClaimsPage() {
  const { me, hasPermission } = useAuth()
  const employeeCode = me?.employeeCode ?? ''
  const employeeId = me?.employeeId ?? null
  const allowed = Boolean(employeeCode) && hasPermission('MEDICAL_CLAIM_SUBMIT')
  const base = portalBase(employeeCode)
  const { show } = useToast()
  const queryClient = useQueryClient()

  const claimsKey = ['medical-claims', employeeCode]
  const claimsQuery = useQuery({
    queryKey: claimsKey,
    queryFn: async () => (await apiClient.get<MedicalClaimResponse[]>(`${base}/claims`)).data,
    enabled: allowed,
  })
  const claims = claimsQuery.data ?? []

  const dependentsQuery = useQuery({
    queryKey: ['medical-claim-dependents', employeeId],
    queryFn: async () => (await apiClient.get<DependentResponse[]>(`/employees/${employeeId}/dependents`)).data,
    enabled: allowed && employeeId != null,
  })
  const coveredDependents = (dependentsQuery.data ?? []).filter((d) => d.isCoveredMedical)

  const [activeClaimId, setActiveClaimId] = useState<number | null>(null)
  const [newDependentId, setNewDependentId] = useState<string>('')
  const [confirmSubmitClaim, setConfirmSubmitClaim] = useState<MedicalClaimResponse | null>(null)
  const [confirmDeleteClaim, setConfirmDeleteClaim] = useState<MedicalClaimResponse | null>(null)
  const [lastDocuments, setLastDocuments] = useState<MedicalClaimDocumentResponse[]>([])
  const [treatmentDirty, setTreatmentDirty] = useState(false)
  const [confirmExit, setConfirmExit] = useState(false)
  const treatmentSaveRef = useRef<(() => Promise<unknown>) | null>(null)

  const detailQuery = useQuery({
    queryKey: ['medical-claim-detail', employeeCode, activeClaimId],
    queryFn: async () => (await apiClient.get<MedicalClaimResponse>(`${base}/claims/${activeClaimId}`)).data,
    enabled: activeClaimId != null,
  })

  const createMutation = useMutation({
    mutationFn: async () => (await apiClient.post<MedicalClaimResponse>(`${base}/claims`, {
      dependentId: newDependentId ? Number(newDependentId) : null,
    })).data,
    onSuccess: (created) => {
      show({ tone: 'success', message: `Draft claim ${created.claimNumber} created.` })
      setNewDependentId('')
      queryClient.invalidateQueries({ queryKey: claimsKey })
      setActiveClaimId(created.id)
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not create the draft claim.') }),
  })

  const deleteMutation = useMutation({
    mutationFn: async (claimId: number) => apiClient.delete(`${base}/claims/${claimId}`),
    onSuccess: (_, claimId) => {
      setConfirmDeleteClaim(null)
      setActiveClaimId(null)
      setLastDocuments([])
      queryClient.removeQueries({ queryKey: ['medical-claim-detail', employeeCode, claimId] })
      queryClient.invalidateQueries({ queryKey: claimsKey })
      queryClient.invalidateQueries({ queryKey: ['medical-dashboard-employee', employeeCode] })
      show({ tone: 'success', message: 'Draft deleted. Supporting documents removed; stored-file cleanup requested.' })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not delete the draft.') }),
  })

  const submitMutation = useMutation({
    mutationFn: async (claimId: number) => (await apiClient.post<MedicalClaimSubmissionResponse>(`${base}/claims/${claimId}/submit`)).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Claim submitted.' })
      setConfirmSubmitClaim(null)
      queryClient.invalidateQueries({ queryKey: claimsKey })
      queryClient.invalidateQueries({ queryKey: ['medical-claim-detail', employeeCode, activeClaimId] })
      queryClient.invalidateQueries({ queryKey: ['medical-claim-submissions', employeeCode, activeClaimId] })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not submit the claim - see below.') }),
  })

  if (!allowed) {
    return (
      <Card>
        <p className="text-sm text-slate-600">You do not have permission to use the Medical Bill Workspace.</p>
      </Card>
    )
  }

  const claim = detailQuery.data
  const editable = claim != null && EDITABLE_STATUSES.includes(claim.status)

  function exitClaim() {
    setActiveClaimId(null)
    setTreatmentDirty(false)
    setLastDocuments([])
  }

  function handleSaveAndExitClick() {
    if (treatmentDirty) {
      setConfirmExit(true)
    } else {
      exitClaim()
    }
  }

  async function saveChangesAndExit() {
    await treatmentSaveRef.current?.()
    setConfirmExit(false)
    exitClaim()
  }

  function discardChangesAndExit() {
    setConfirmExit(false)
    exitClaim()
  }

  return (
    <div>
      <PageHeader title="My Medical Claims" description="Create and track your medical reimbursement claims, from draft through Bill Section, Finance, and final authority approval." />

      <Card className="mb-6">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <label className="text-sm font-medium text-slate-700">New claim for
            <select className={inputClass} value={newDependentId} onChange={(e) => setNewDependentId(e.target.value)}>
              <option value="">Self</option>
              {coveredDependents.map((d) => <option key={d.id} value={d.id}>{d.name} ({d.relationship})</option>)}
            </select>
          </label>
          <PrimaryButton disabled={createMutation.isPending} onClick={() => createMutation.mutate()}>+ New Draft Claim</PrimaryButton>
        </div>
      </Card>

      {claimsQuery.isLoading && <LoadingState label="Loading your claims…" />}
      {claimsQuery.isError && <ErrorState message="Could not load your medical claims." retry={() => claimsQuery.refetch()} />}
      {!claimsQuery.isLoading && !claimsQuery.isError && claims.length === 0 && <EmptyState message="No medical claims yet. Use the form above to create one." />}

      <div className="grid gap-6 lg:grid-cols-[320px_1fr]">
        <div className="space-y-2">
          {claims.map((c) => (
            <button key={c.id} type="button" onClick={() => setActiveClaimId(c.id)}
              className={`block w-full rounded-lg border p-3 text-left text-sm ${activeClaimId === c.id ? 'border-brand-forest bg-brand-forest/5' : 'border-slate-200 hover:bg-slate-50'}`}>
              <div className="flex items-center justify-between gap-2">
                <span className="font-medium">{c.claimNumber}</span>
                <Badge tone={statusTone(c.status)}>{c.status.replace(/_/g, ' ')}</Badge>
              </div>
              <p className="mt-1 text-xs text-slate-500">
                {c.dependentName ? `For ${c.dependentName}` : 'For self'} · ₹{c.totalClaimedAmount.toFixed(2)}
              </p>
            </button>
          ))}
        </div>

        <div>
          {activeClaimId == null && <EmptyState message="Select a claim on the left, or create a new draft above." />}
          {detailQuery.isLoading && <LoadingState label="Loading claim…" />}
          {detailQuery.isError && <ErrorState message="Could not load this claim." />}
          {claim && (
            <div className="space-y-8">
              <Card>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <h2 className="text-lg font-semibold text-slate-800">{claim.claimNumber}</h2>
                    <p className="text-sm text-slate-500">{claim.dependentName ? `Beneficiary: ${claim.dependentName}` : 'Beneficiary: Self'}</p>
                  </div>
                  <Badge tone={statusTone(claim.status)}>{claim.status.replace(/_/g, ' ')}</Badge>
                </div>
                {!editable && claim.status !== 'DRAFT' && (
                  <p className="mt-2 text-xs text-slate-500">
                    This claim has been submitted and can no longer be edited directly. If Bill Section returns it for correction, editing will reopen.
                  </p>
                )}
                {editable && (
                  <div className="mt-4 flex flex-wrap gap-2">
                    <PrimaryButton disabled={deleteMutation.isPending} onClick={() => setConfirmSubmitClaim(claim)}>Submit Claim</PrimaryButton>
                    <SecondaryButton disabled={deleteMutation.isPending} onClick={handleSaveAndExitClick}>Save &amp; Exit</SecondaryButton>
                    {claim.currentVersion === 0 && (
                      <SecondaryButton disabled={deleteMutation.isPending} onClick={() => setConfirmDeleteClaim(claim)}>Cancel / Discard Application</SecondaryButton>
                    )}
                  </div>
                )}
              </Card>

              <Card><TreatmentEpisodePanel employeeCode={employeeCode} claim={claim} editable={editable}
                onDirtyChange={setTreatmentDirty} saveTriggerRef={treatmentSaveRef}
                onSaved={() => queryClient.invalidateQueries({ queryKey: ['medical-claim-detail', employeeCode, activeClaimId] })} /></Card>

              <Card><DocumentsPanel employeeCode={employeeCode} claimId={claim.id} editable={editable} onChanged={setLastDocuments} /></Card>

              {editable && claim.currentVersion === 0 && (
                <Card><MedicalDraftGenerationPanel employeeCode={employeeCode} claim={claim} documentCount={lastDocuments.length}
                  onChanged={() => queryClient.invalidateQueries({ queryKey: ['medical-claim-detail', employeeCode, activeClaimId] })} /></Card>
              )}

              <Card><BillLinesPanel employeeCode={employeeCode} claimId={claim.id} documents={lastDocuments} editable={editable}
                onChanged={() => queryClient.invalidateQueries({ queryKey: ['medical-claim-detail', employeeCode, activeClaimId] })} /></Card>

              <Card><SubmissionHistoryPanel employeeCode={employeeCode} claimId={claim.id} /></Card>
            </div>
          )}
        </div>
      </div>

      {confirmDeleteClaim && (
        <Modal title={`Cancel / Discard Application ${confirmDeleteClaim.claimNumber}`} onClose={() => { if (!deleteMutation.isPending) setConfirmDeleteClaim(null) }} maxWidthClassName="max-w-md">
          <p className="text-sm text-slate-600">Discard this unsubmitted application and all its supporting documents? Uploaded prescriptions, invoices, and other attachments will be removed. This cannot be undone.</p>
          <div className="mt-4 flex justify-end gap-2">
            <SecondaryButton disabled={deleteMutation.isPending} onClick={() => setConfirmDeleteClaim(null)}>Keep Draft</SecondaryButton>
            <PrimaryButton disabled={deleteMutation.isPending} onClick={() => deleteMutation.mutate(confirmDeleteClaim.id)}>Confirm Deletion</PrimaryButton>
          </div>
        </Modal>
      )}
      {confirmSubmitClaim && (
        <ConfirmSubmitModal claim={confirmSubmitClaim} onClose={() => setConfirmSubmitClaim(null)}
          isPending={submitMutation.isPending} onConfirm={() => submitMutation.mutate(confirmSubmitClaim.id)} />
      )}
      {confirmExit && (
        <Modal title="You have unsaved changes" onClose={() => setConfirmExit(false)} maxWidthClassName="max-w-md">
          <p className="text-sm text-slate-600">Your treatment episode has unsaved changes. Save them before leaving, discard them, or keep editing.</p>
          <div className="mt-4 flex flex-wrap justify-end gap-2">
            <SecondaryButton onClick={() => setConfirmExit(false)}>Keep Editing</SecondaryButton>
            <SecondaryButton onClick={discardChangesAndExit}>Discard Changes and Exit</SecondaryButton>
            <PrimaryButton onClick={saveChangesAndExit}>Save and Exit</PrimaryButton>
          </div>
        </Modal>
      )}
    </div>
  )
}
