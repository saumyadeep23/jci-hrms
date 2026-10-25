import { FileText } from 'lucide-react'
import { SecondaryButton } from '../../../../components/common/ui'
import type { CeaClaimDocumentResponse } from '../../../../types/api'
import { adminCeaDocumentDownloadUrl, downloadCeaDocument } from './ceaApi'
import { DOCUMENT_TYPE_LABELS } from './ceaShared'

/** Supporting Documents section - every uploaded file for a claim, with preview/download. Used by both the HR Verification and Finance Sanction review panels. */
export function ClaimDocumentsList({ claimId, documents }: { claimId: number; documents: CeaClaimDocumentResponse[] }) {
  if (documents.length === 0) {
    return <p className="text-xs text-slate-400">No supporting documents were attached to this claim.</p>
  }
  return (
    <ul className="space-y-1.5">
      {documents.map((doc) => (
        <li key={doc.id} className="flex items-center justify-between gap-3 rounded-md border border-slate-200 px-3 py-2 text-xs">
          <span className="flex items-center gap-2 text-slate-700">
            <FileText size={14} className="shrink-0 text-slate-400" />
            {doc.originalFilename ?? 'Document'}
            <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-medium text-slate-600">{DOCUMENT_TYPE_LABELS[doc.documentType]}</span>
            <span className="text-slate-400">by {doc.uploadedByEmployeeCode} on {doc.uploadedAt} IST</span>
          </span>
          <SecondaryButton
            onClick={() => downloadCeaDocument(adminCeaDocumentDownloadUrl(claimId, doc.id), doc.originalFilename ?? `document-${doc.id}`)}
          >
            View / Download
          </SecondaryButton>
        </li>
      ))}
    </ul>
  )
}
