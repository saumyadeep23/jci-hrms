import { useRef, useState } from 'react'
import { FileText, Trash2, Upload } from 'lucide-react'
import { FieldError, SecondaryButton } from '../../../../components/common/ui'
import type { CeaClaimDocumentType } from '../../../../types/api'
import { ALLOWED_DOCUMENT_MIME_TYPES, DOCUMENT_TYPE_LABELS, DOCUMENT_TYPE_OPTIONS, MAX_DOCUMENT_SIZE_BYTES } from './ceaShared'
import type { StagedCeaDocument } from './ceaApi'

function humanSize(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
  return `${Math.ceil(bytes / 1024)} KB`
}

/**
 * "Upload Supporting Documents" - the Employee Claim Form's document checklist. Nothing is sent to
 * the server here: files are held in memory (documentType + File) and only uploaded, atomically with
 * the claim, when the form is submitted (see submitCeaClaim) - so "removal before submission" is just
 * removing an in-memory entry, no API call needed. Mirrors the required-evidence/type/size
 * validation UploadCategoryPolicy enforces server-side for CEA_CLAIM_DOCUMENT (PDF/JPG/PNG, 10 MB).
 */
export function DocumentStagingPanel({
  documents,
  onChange,
}: {
  documents: StagedCeaDocument[]
  onChange: (next: StagedCeaDocument[]) => void
}) {
  const [error, setError] = useState<string | null>(null)
  const [pendingType, setPendingType] = useState<CeaClaimDocumentType>('SCHOOL_CERTIFICATE')
  const inputRef = useRef<HTMLInputElement>(null)

  function addFiles(files: FileList | null) {
    if (!files || files.length === 0) return
    const next: StagedCeaDocument[] = [...documents]
    for (const file of Array.from(files)) {
      if (!ALLOWED_DOCUMENT_MIME_TYPES.includes(file.type)) {
        setError(`${file.name}: only PDF, JPG, or PNG files are accepted.`)
        continue
      }
      if (file.size > MAX_DOCUMENT_SIZE_BYTES) {
        setError(`${file.name}: exceeds the 10 MB maximum file size.`)
        continue
      }
      setError(null)
      next.push({ key: `${file.name}-${file.lastModified}-${next.length}`, file, documentType: pendingType })
    }
    onChange(next)
    if (inputRef.current) inputRef.current.value = ''
  }

  function remove(key: string) {
    onChange(documents.filter((d) => d.key !== key))
  }

  return (
    <div>
      <h3 className="mb-1 text-sm font-semibold text-slate-700">Upload Supporting Documents</h3>
      <p className="mb-3 text-xs text-slate-500">
        School / bonafide certificate, fee receipts, and hostel certificate where applicable. PDF, JPG, or PNG &middot; maximum 10 MB per file.
      </p>

      <div className="mb-3 flex flex-wrap items-end gap-2">
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Document type</label>
          <select
            value={pendingType}
            onChange={(e) => setPendingType(e.target.value as CeaClaimDocumentType)}
            className="rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            {DOCUMENT_TYPE_OPTIONS.map((t) => (
              <option key={t} value={t}>
                {DOCUMENT_TYPE_LABELS[t]}
              </option>
            ))}
          </select>
        </div>
        <SecondaryButton type="button" onClick={() => inputRef.current?.click()}>
          <Upload size={14} /> Choose file(s)
        </SecondaryButton>
        <input
          ref={inputRef}
          type="file"
          multiple
          accept="application/pdf,image/jpeg,image/png"
          className="hidden"
          onChange={(e) => addFiles(e.target.files)}
        />
      </div>

      <FieldError message={error} />

      {documents.length === 0 ? (
        <p className="text-xs text-slate-400">No files attached yet - at least one supporting document is required.</p>
      ) : (
        <ul className="space-y-1.5">
          {documents.map((doc) => (
            <li key={doc.key} className="flex items-center justify-between gap-3 rounded-md border border-slate-200 px-3 py-2 text-xs">
              <span className="flex items-center gap-2 text-slate-700">
                <FileText size={14} className="shrink-0 text-slate-400" />
                {doc.file.name} <span className="text-slate-400">({humanSize(doc.file.size)})</span>
                <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-medium text-slate-600">{DOCUMENT_TYPE_LABELS[doc.documentType as CeaClaimDocumentType]}</span>
              </span>
              <button type="button" onClick={() => remove(doc.key)} className="shrink-0 text-slate-400 hover:text-rose-600" title="Remove">
                <Trash2 size={14} />
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
